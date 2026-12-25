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

package app.zeraph.origo.common.pipeline

import app.zeraph.origo.common.HourlyWarning
import io.netty.channel.Channel
import java.lang.reflect.Modifier
import java.net.InetSocketAddress
import java.net.SocketAddress

internal object AddressRewriter {
    private val notRewritten = HourlyWarning()

    fun rewrite(channel: Channel, connectionHandler: String?, address: InetSocketAddress) {
        val original = channel.remoteAddress() ?: return
        val onHandler = connectionHandler?.let(channel.pipeline()::get)?.let { replace(it, original, address) } ?: false
        val onChannel = replace(channel, original, address)

        // The server reads the address from its connection handler where there is one, and from the channel otherwise.
        val rewritten = if (connectionHandler != null) onHandler else onChannel
        if (!rewritten) {
            notRewritten.log("Could not set the player's address on this server version, so players show up with a Zeraph address. Check for an Origo update.")
        }
    }

    /** Returns whether anything was replaced. */
    private fun replace(target: Any, original: SocketAddress, address: InetSocketAddress): Boolean {
        val fields = generateSequence<Class<*>>(target.javaClass) { it.superclass }
            // Stops at the JDK's own classes. Servers may load everything else in named modules.
            .takeWhile { it.classLoader != null }
            .flatMap { it.declaredFields.asSequence() }
            .filter { !Modifier.isStatic(it.modifiers) && it.type in ADDRESS_TYPES && it.trySetAccessible() }
            .filter { it.get(target) == original }
            .toList()
        fields.forEach { it.set(target, address) }
        return fields.isNotEmpty()
    }

    private val ADDRESS_TYPES = setOf(SocketAddress::class.java, InetSocketAddress::class.java)
}
