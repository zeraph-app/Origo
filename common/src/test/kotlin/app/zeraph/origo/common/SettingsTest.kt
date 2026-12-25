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

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsTest {
    private val directory: Path = createTempDirectory("origo")
    private val file = directory.resolve("config.yml")

    @AfterTest
    fun cleanUp() {
        directory.toFile().deleteRecursively()
    }

    private fun load(config: String): Settings {
        file.writeText(config)
        return Settings.load(directory)
    }

    @Test
    fun `writes a default config that changes nothing`() {
        val nested = directory.resolve("plugins/Origo")
        val settings = Settings.load(nested)
        assertFalse(settings.edgeOnly)
        assertTrue(settings.allowedHosts.isEmpty)
        assertTrue(settings.warnings.isEmpty())
        assertTrue("edge-only: false" in nested.resolve("config.yml").readText())
    }

    @Test
    fun `reads edge-only as YAML does`() {
        val on = listOf(
            "edge-only: true", "edge-only: yes", "edge-only: ON", "edge-only:   True   # only Zeraph", "edge-only : true",
            "edge-only:\ttrue", "'edge-only': true", "\"edge-only\": \"true\"", "edge-only: 'yes'", "edge-only:\n  true\n",
            "\uFEFFedge-only: true", "---\n# comment\nedge-only: true\n...\n", "  edge-only: true", "edge-only: false\nedge-only: true",
            "other: 1\nedge-only: true\nlist:\n  - a", "# edge-only: false\r\nedge-only: true\r\n",
        )
        for (config in on) {
            val settings = load(config)
            assertTrue(settings.edgeOnly, config)
            assertTrue(settings.warnings.isEmpty(), config)
        }
        val off = listOf(
            "", "# nothing here", "edge-only: false", "edge-only: No", "edge-only: off # for now", "edge-only: \"false\"",
            "# edge-only: true", "other: true", "edge-only: false\nother: true", "edge-only: true\nedge-only: false",
        )
        for (config in off) {
            val settings = load(config)
            assertFalse(settings.edgeOnly, config)
            assertTrue(settings.warnings.isEmpty(), config)
        }
    }

    @Test
    fun `never turns edge-only off without saying so`() {
        val unclear = listOf(
            "edge-only: ture", "edge-only: 1", "edge-only: \"true", "edge-only: true#comment", "edge-only: [true]", "edge-only=true",
            "{edge-only: true}", "edge-only: true false", "- edge-only: true",
        )
        for (config in unclear) {
            val settings = load(config)
            assertTrue(settings.edgeOnly, config)
            assertTrue(settings.warnings.single().contains("treated as on"), config)
        }
        for (config in listOf("edge-only:", "edge-only: ~", "edge-only: null # todo", "edge-only:\nother: 1")) {
            val settings = load(config)
            assertFalse(settings.edgeOnly, config)
            assertTrue(settings.warnings.single().contains("has no value"), config)
        }
    }

    @Test
    fun `reads a file saved as UTF-16`() {
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "edge-only: true\r\n".toByteArray(Charsets.UTF_16LE))
        assertTrue(Settings.load(directory).edgeOnly)
    }

    @Test
    fun `mentions a leftover trusted-edges list and still reads the rest`() {
        for (list in listOf("trusted-edges:\n  - 203.0.113.0/27\n  - \"2001:db8::/32\"", "trusted-edges:\n- 203.0.113.1", "trusted-edges: [203.0.113.1]")) {
            val settings = load("$list\nedge-only: true\n")
            assertTrue(settings.edgeOnly, list)
            assertTrue(settings.warnings.single().contains("no longer used"), list)
        }
        assertTrue(load("trusted-edges: []\nedge-only: false").warnings.isEmpty())
    }

    @Test
    fun `reads allowed-hosts in every list style`() {
        val styles = listOf(
            "allowed-hosts: [play.example.com, 'Example.com']",
            "allowed-hosts:\n  - play.example.com # main\n  - \"example.com\"",
            "allowed-hosts:\n- play.example.com\n- example.com.",
            "allowed-hosts: [\nplay.example.com,\nexample.com:25565\n]",
            "allowed-hosts: play.example.com, example.com",
        )
        for (style in styles) {
            val settings = load("$style\nedge-only: true\n")
            assertTrue(settings.edgeOnly, style)
            assertEquals("play.example.com, example.com", settings.allowedHosts.toString(), style)
            assertTrue(settings.warnings.isEmpty(), style)
        }
        for (none in listOf("allowed-hosts: []", "allowed-hosts:", "allowed-hosts: ~", "edge-only: false")) {
            assertTrue(load(none).allowedHosts.isEmpty, none)
        }
    }

    @Test
    fun `an entry that is not a hostname keeps allowed-hosts on`() {
        val settings = load("allowed-hosts: ['*.example.com']")
        assertFalse(settings.allowedHosts.isEmpty)
        assertFalse(settings.allowedHosts.accepts("play.example.com"))
        assertTrue(settings.warnings.single().contains("*.example.com"))
    }

    @Test
    fun `keeps the edge list next to the config`() {
        Files.writeString(directory.resolve("edges.txt"), "203.0.113.0/27\n")
        val settings = load("edge-only: true")
        settings.edges.loadSaved()
        assertEquals(1, settings.edges.size)
    }
}
