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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AllowedHostsTest {
    private val hosts = AllowedHosts(listOf("example.com", "Play.Example.net.", "bücher.example"))

    @Test
    fun `accepts the listed hostnames as clients send them`() {
        val accepted = listOf(
            "example.com", "EXAMPLE.com.", "zeraph.example.com", "play.example.net", "xn--bcher-kva.example",
            "example.com\u0000FML3\u0000", "example.com\u0000FORGE",
            "zeraph.example.com?_o=example.com:25565", "play.example.net.?pad=1&_o=EXAMPLE.com.",
            "example.com?_o=b%C3%BCcher.example",
        )
        for (field in accepted) assertTrue(hosts.accepts(field), field)
    }

    @Test
    fun `refuses any other hostname`() {
        val refused = listOf(
            "", "example.org", "sub.example.com", "notexample.com", "example.com.example.org", "203.0.113.5",
            "zeraph.example.org", "example.org\u0000example.com", "example.org?example.com",
        )
        for (field in refused) assertFalse(hosts.accepts(field), field)
    }

    @Test
    fun `checks both the hostname and the address the player typed`() {
        val refused = listOf(
            "example.com?_o=example.org", "example.org?_o=example.com", "example.com?_o=", "example.com?_o",
            "example.com?a=b&%5Fo=example.org:25565", "example.com?%5f%6F=example%2Eorg", "example.com\u0000FML3\u0000?_o=example.org",
            "example.com?_o=example.com&_o=example.org", "example.com?_o=example.org%00example.com", "example.com?x?_o=example.org",
        )
        for (field in refused) assertFalse(hosts.accepts(field), field)
    }

    @Test
    fun `accepts everything when the list is empty`() {
        assertTrue(AllowedHosts().accepts("anything?_o=else"))
    }
}
