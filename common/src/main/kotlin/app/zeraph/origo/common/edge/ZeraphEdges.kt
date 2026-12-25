/*
 * Copyright (C) 2026 Zeraph
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the MIT License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * MIT License for more details.
 *
 * You should have received a copy of the MIT License
 * along with this program.  If not, see <https://opensource.org/license/mit>.
 */

package app.zeraph.origo.common.edge

import app.zeraph.origo.common.HourlyWarning
import app.zeraph.origo.common.Log
import app.zeraph.origo.common.address.Cidr
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Zeraph edge addresses, refreshed from zeraph.app. A failed download keeps the last good list, which is
 * also stored in [saved] for a start while zeraph.app can't be reached.
 */
class ZeraphEdges(
    private val saved: Path? = null,
    private val source: URI = SOURCE,
    private val refreshEvery: Duration = Duration.ofMinutes(15),
    private val retryEvery: Duration = Duration.ofSeconds(30),
    private val timeout: Duration = Duration.ofSeconds(10),
) {
    @Volatile
    private var ranges: List<Cidr> = emptyList()

    /** Whether the list has been downloaded since the start; until then, retries come sooner. */
    private var downloaded = false
    private val downloadWarning = HourlyWarning()
    private val saveWarning = HourlyWarning()

    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private val scheduler = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "origo-edge-list").apply { isDaemon = true }
    }

    val size get() = ranges.size

    operator fun contains(address: InetAddress): Boolean {
        val normalised = unmapped(address)
        return ranges.any { normalised in it }
    }

    /** Waits briefly for the first download. */
    fun start() {
        loadSaved()
        val first = scheduler.submit(Runnable(::keepFresh))
        runCatching { first.get(STARTUP_WAIT_SECONDS, TimeUnit.SECONDS) }
    }

    fun stop() {
        scheduler.shutdownNow()
        client.shutdownNow()
    }

    internal fun replace(next: List<Cidr>) {
        ranges = next
    }

    private fun keepFresh() {
        refresh()
        val next = if (downloaded) refreshEvery else retryEvery
        if (!scheduler.isShutdown) scheduler.schedule(::keepFresh, next.toMillis(), TimeUnit.MILLISECONDS)
    }

    private fun refresh() {
        val fetched = runCatching { download() }.getOrElse {
            val kept = if (ranges.isEmpty()) "" else ", so Origo keeps using the last one"
            if (!scheduler.isShutdown) downloadWarning.log("Could not download the Zeraph edge list$kept: $it")
            return
        }

        if (fetched.map(Cidr::toString).toSet() != ranges.map(Cidr::toString).toSet()) {
            Log.info("Zeraph edge list updated: ${fetched.size} address range(s)")
        }
        ranges = fetched
        downloaded = true
        save(fetched)
    }

    internal fun loadSaved() {
        val file = saved?.takeIf { it.exists() } ?: return
        runCatching {
            val age = Duration.between(file.getLastModifiedTime().toInstant(), Instant.now())
            check(age < MAX_SAVED_AGE) { "it is more than ${MAX_SAVED_AGE.toDays()} days old" }
            ranges = parse(file.readText()) ?: error("it is not an address list")
        }.onFailure { Log.warn("Ignoring the saved Zeraph edge list ($file): ${it.message}") }
    }

    private fun save(list: List<Cidr>) {
        val file = saved ?: return
        runCatching {
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            temporary.writeText(list.joinToString("\n", prefix = SAVED_HEADER, postfix = "\n"))
            Files.move(temporary, file, REPLACE_EXISTING, ATOMIC_MOVE)
        }.onFailure { saveWarning.log("Could not save the Zeraph edge list: $it") }
    }

    private fun download(): List<Cidr> {
        val request = HttpRequest.newBuilder(source)
            .timeout(timeout)
            .header("User-Agent", "Origo")
            .GET()
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        // The request's own timeout ends at the headers. Closing the body frees a reader that is still waiting.
        val bytes = response.body().use { body ->
            CompletableFuture.supplyAsync { body.readNBytes(MAX_BYTES + 1) }.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
        }
        check(response.statusCode() == 200) { "$source answered ${response.statusCode()}" }
        check(bytes.size <= MAX_BYTES) { "$source is larger than $MAX_BYTES bytes" }
        return parse(bytes.decodeToString()) ?: error("$source is not an address list")
    }

    companion object {
        private val SOURCE = URI.create("https://zeraph.app/edges-v4")
        private const val MAX_BYTES = 64 * 1024
        private const val STARTUP_WAIT_SECONDS = 5L

        /** Addresses can change hands, so an old copy is not trusted forever. */
        private val MAX_SAVED_AGE = Duration.ofDays(30)
        private const val SAVED_HEADER =
            "# Zeraph edge addresses, saved by Origo for when zeraph.app can't be reached at startup. Overwritten on every download.\n"

        /** One range per line; null if any line isn't. */
        fun parse(text: String): List<Cidr>? {
            val lines = text.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
            if (lines.isEmpty()) return null
            return lines.map { line -> runCatching { Cidr.parse(line) }.getOrNull() ?: return null }
        }

        /** Maps ::ffff:a.b.c.d back to IPv4. */
        fun unmapped(address: InetAddress): InetAddress {
            if (address !is Inet6Address) return address
            val bytes = address.address
            val mapped = (0 until 10).all { bytes[it] == 0.toByte() } && bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
            return if (mapped) Inet4Address.getByAddress(bytes.copyOfRange(12, 16)) else address
        }
    }
}
