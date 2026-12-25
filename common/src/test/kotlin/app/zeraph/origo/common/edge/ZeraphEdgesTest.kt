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

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZeraphEdgesTest {
    private val directory: Path = createTempDirectory("origo")
    private val saved = directory.resolve("edges.txt")
    private val requests = AtomicInteger()
    private var started: ZeraphEdges? = null

    /** What the list server answers; null sends headers and then stalls. */
    @Volatile
    private var answer: Pair<Int, String>? = 200 to "$OLD/32"

    private val threads = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = threads
        createContext("/edges") { exchange ->
            requests.incrementAndGet()
            val current = answer
            exchange.sendResponseHeaders(current?.first ?: 200, current?.second?.length?.toLong() ?: 100)
            if (current == null) {
                exchange.responseBody.apply { write('2'.code) }.flush()
                Thread.sleep(60_000)
            }
            exchange.responseBody.use { it.write(current!!.second.toByteArray()) }
        }
        start()
    }

    private fun start(timeout: Duration = Duration.ofSeconds(4)): ZeraphEdges {
        val source = URI("http://127.0.0.1:${server.address.port}/edges")
        val soon = Duration.ofMillis(50)
        return ZeraphEdges(saved, source, soon, soon, timeout).also {
            started = it
            it.start()
        }
    }

    private fun trusts(edges: ZeraphEdges, address: String) = InetAddress.getByName(address) in edges

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for: $what" }
            Thread.sleep(10)
        }
    }

    private fun waitForRequests(count: Int) {
        val seen = requests.get()
        waitFor("$count more downloads") { requests.get() >= seen + count }
    }

    @AfterTest
    fun cleanUp() {
        started?.stop()
        server.stop(0)
        threads.shutdownNow()
        directory.toFile().deleteRecursively()
    }

    @Test
    fun `keeps downloading the list after the first success`() {
        val edges = start()
        assertTrue(trusts(edges, OLD))

        answer = 200 to "$NEW/32"
        waitFor("the new address") { trusts(edges, NEW) }
        assertFalse(trusts(edges, OLD))
    }

    @Test
    fun `keeps the last good list when a download fails or is not a list`() {
        val edges = start()
        for (bad in listOf(500 to "$NEW/32", 200 to "<html></html>", 200 to "", 200 to "$NEW/32\n".repeat(10_000))) {
            answer = bad
            waitForRequests(3)
            assertTrue(trusts(edges, OLD))
            assertFalse(trusts(edges, NEW))
        }
        assertTrue(OLD in saved.readText())
    }

    @Test
    fun `starts from the saved list while the download fails, then replaces it`() {
        start().stop()
        assertTrue(saved.exists())

        answer = 503 to ""
        val edges = start()
        assertTrue(trusts(edges, OLD))

        answer = 200 to "$NEW/32"
        waitFor("the new address") { trusts(edges, NEW) }
        assertFalse(trusts(edges, OLD))
        waitFor("the saved list") { NEW in saved.readText() }
    }

    @Test
    fun `ignores a saved list that is damaged or too old`() {
        answer = 503 to ""
        for (damaged in listOf("", "203.0.113", "$OLD/32\n<html>")) {
            saved.writeText(damaged)
            val edges = start()
            assertEquals(0, edges.size, damaged)
            edges.stop()
        }

        saved.writeText("$OLD/32\n")
        assertEquals(1, start().also(ZeraphEdges::stop).size)
        saved.setLastModifiedTime(FileTime.from(Instant.now().minus(Duration.ofDays(31))))
        assertEquals(0, start().size)
    }

    @Test
    fun `a download that stalls halfway does not stop later ones`() {
        answer = null
        val edges = start(timeout = Duration.ofMillis(300))
        waitForRequests(1)
        assertEquals(0, edges.size)

        answer = 200 to "$NEW/32"
        waitFor("the new address") { trusts(edges, NEW) }
    }

    @Test
    fun `stops downloading when the plugin is disabled`() {
        val edges = start()
        edges.stop()
        Thread.sleep(100)
        val seen = requests.get()
        Thread.sleep(300)
        assertEquals(seen, requests.get())
        assertTrue(trusts(edges, OLD))
    }

    @Test
    fun `parses the published list and refuses anything else`() {
        assertEquals(2, ZeraphEdges.parse("153.56.229.9/32\n# comment\n\n2001:db8::/32\n")!!.size)
        assertNull(ZeraphEdges.parse("<!DOCTYPE html><html>Page not found</html>"))
        assertNull(ZeraphEdges.parse(""))
    }

    @Test
    fun `treats IPv4-mapped addresses as IPv4`() {
        assertEquals(InetAddress.getByName("1.2.3.4"), ZeraphEdges.unmapped(InetAddress.getByName("::ffff:1.2.3.4")))
        assertEquals(InetAddress.getByName("2001:db8::1"), ZeraphEdges.unmapped(InetAddress.getByName("2001:db8::1")))
    }

    private companion object {
        const val OLD = "203.0.113.1"
        const val NEW = "203.0.113.2"
    }
}
