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

import app.zeraph.origo.common.edge.ZeraphEdges
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.notExists
import kotlin.io.path.readText

class Settings(
    val edgeOnly: Boolean,
    val edges: ZeraphEdges,
    val allowedHosts: AllowedHosts = AllowedHosts(),
    internal val warnings: List<String> = emptyList(),
) {
    /** Hooks up logging and starts the edge list. */
    fun report(info: (String) -> Unit, warn: (String) -> Unit) {
        Log.install(info, warn)
        info("Origo $VERSION")
        warnings.forEach(warn)
        edges.start()
        info("Recognising ${edges.size} Zeraph edge address range(s), refreshed from zeraph.app")
        info("Keep proxy protocol off for this backend in the Zeraph panel and Origo restores player IPs")
        if (edgeOnly) info("edge-only is on: connections that do not come through a Zeraph edge are refused")
        if (!allowedHosts.isEmpty) info("allowed-hosts is on: only connections to these hostnames are let in: $allowedHosts")
    }

    companion object {
        private val VERSION = resource("/origo-version.txt").use { it.readBytes().decodeToString().trim() }

        // YAML 1.1 booleans.
        private val ON = setOf("true", "yes", "on", "y")
        private val OFF = setOf("false", "no", "off", "n")

        fun load(directory: Path): Settings {
            val file = directory.resolve("config.yml")
            if (file.notExists()) {
                directory.createDirectories()
                resource("/origo-config.yml").use { Files.copy(it, file) }
            }

            val config = ConfigFile(file.readText())
            val warnings = mutableListOf<String>()
            if (config.list("trusted-edges").isNotEmpty()) {
                warnings += "trusted-edges in config.yml is no longer used: Origo now downloads Zeraph's edge list itself. You can delete it."
            }
            return Settings(
                edgeOnly = edgeOnly(config, warnings),
                edges = ZeraphEdges(saved = directory.resolve("edges.txt")),
                allowedHosts = allowedHosts(config, warnings),
                warnings = warnings,
            )
        }

        /** A value that can't be understood counts as on, so a typo never opens the server up. */
        private fun edgeOnly(config: ConfigFile, warnings: MutableList<String>): Boolean {
            val value = config.text("edge-only")?.lowercase()
            if (value in ON) return true
            if (value in OFF) return false
            if (value == null && !config.hasUnread("edge-only")) return false
            if (value != null && (value.isEmpty() || value in ConfigFile.NOTHING)) {
                warnings += "edge-only in config.yml has no value, so it is off. Set it to true or false."
                return false
            }
            warnings += "edge-only in config.yml could not be read as true or false, so it is treated as on: " +
                "connections that do not come through a Zeraph edge are refused. Write it as edge-only: true or edge-only: false."
            return true
        }

        private fun allowedHosts(config: ConfigFile, warnings: MutableList<String>): AllowedHosts {
            val names = config.list("allowed-hosts")
            for (name in names.filterNot(AllowedHosts::isHostname)) {
                warnings += "allowed-hosts in config.yml contains \"$name\", which is not a hostname, so it matches nobody"
            }
            return AllowedHosts(names)
        }

        private fun resource(name: String) = Settings::class.java.getResourceAsStream(name)!!
    }
}
