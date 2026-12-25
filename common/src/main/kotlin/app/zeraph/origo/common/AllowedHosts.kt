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

package app.zeraph.origo.common

import java.net.IDN

/** The hostnames players may join with; an empty list accepts any. */
class AllowedHosts(names: List<String> = emptyList()) {
    private val hosts = names.map(::normalise).toSet()

    val isEmpty get() = hosts.isEmpty()

    /**
     * Checks the hostname field of a handshake, with the edge marker already removed. After a redirect the
     * client also sends the address the player typed, as `_o`. Both names have to be allowed.
     */
    fun accepts(field: String): Boolean {
        if (isEmpty) return true
        val host = field.takeWhile { it != '\u0000' && it != '?' }
        val typed = field.drop(host.length).split('\u0000', '?', '&')
            .filter { decode(it.substringBefore('=')) == TYPED_ADDRESS }
            .map { decode(it.substringAfter('=', "")) }
        return (typed + host).all { normalise(it) in hosts }
    }

    override fun toString() = hosts.joinToString()

    companion object {
        private const val TYPED_ADDRESS = "_o"
        private val PORT = Regex(""":\d*$""")
        private val ESCAPES = Regex("(%[0-9a-fA-F]{2})+")
        private val HOSTNAME = Regex("""[a-z0-9_-]+(\.[a-z0-9_-]+)*""")

        fun isHostname(name: String) = HOSTNAME.matches(normalise(name))

        /** Hostnames compare without case, port, trailing dot or the `zeraph.` record that points at the edge. */
        private fun normalise(name: String): String {
            val host = name.replace(PORT, "").removeSuffix(".")
            val ascii = runCatching { IDN.toASCII(host) }.getOrDefault(host).lowercase()
            val parent = ascii.removePrefix("zeraph.")
            return if ('.' in parent) parent else ascii
        }

        private fun decode(value: String) = value.replace(ESCAPES) { escapes ->
            escapes.value.split('%').drop(1).map { it.toInt(16).toByte() }.toByteArray().decodeToString()
        }
    }
}
