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

/**
 * Reads config.yml: `key: value` lines and lists of plain values, which is all Origo's settings need.
 * Lines it can't place are kept, so a setting it can't read doesn't go unnoticed.
 */
internal class ConfigFile(text: String) {
    private val values = HashMap<String, MutableList<String>>()
    private val unread = mutableListOf<String>()

    init {
        var current: MutableList<String>? = null
        var indent = 0
        // Editors may add a byte order mark or save as UTF-16, which leaves these characters behind.
        val lines = text.replace("\u0000", "").trimStart('\uFEFF', '\uFFFD').lineSequence()
        for (line in lines.map { it.replace(COMMENT, "") }) {
            val content = line.trim()
            if (content.isEmpty() || content == "---" || content == "...") continue

            val lineIndent = line.indexOfFirst { !it.isWhitespace() }
            val setting = SETTING.matchEntire(line)
            when {
                setting != null -> {
                    indent = lineIndent
                    current = mutableListOf(setting.groupValues[2].trim())
                    values[setting.groupValues[1].lowercase()] = current
                }
                current != null && (lineIndent > indent || content.startsWith("-") || isOpenList(current)) -> current += content
                else -> {
                    current = null
                    unread += content
                }
            }
        }
    }

    /** The value as text, empty when nothing follows the key, or null when the key isn't there. */
    fun text(key: String): String? = values[key]?.joinToString(" ")?.trim()?.let(::unquote)

    fun list(key: String): List<String> = values[key].orEmpty()
        .flatMap { it.removePrefix("-").trim().removePrefix("[").removeSuffix("]").split(',') }
        .map { unquote(it.trim()) }
        .filter { it.isNotEmpty() && it !in NOTHING }

    /** Whether a line that couldn't be read names this setting. */
    fun hasUnread(key: String): Boolean = unread.any { it.contains(key, ignoreCase = true) }

    companion object {
        /** What YAML reads as no value. */
        val NOTHING = setOf("~", "null")

        private val COMMENT = Regex("""(^|\s)#.*""")
        private val SETTING = Regex("""\s*["']?(edge-only|allowed-hosts|trusted-edges)["']?\s*:(.*)""", RegexOption.IGNORE_CASE)

        private fun isOpenList(parts: List<String>) =
            parts.firstOrNull { it.isNotEmpty() }.orEmpty().startsWith("[") && parts.none { it.endsWith("]") }

        private fun unquote(value: String): String {
            val quoted = value.length >= 2 && value.first() == value.last() && value.first() in "\"'"
            return if (quoted) value.substring(1, value.length - 1).trim() else value
        }
    }
}
