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

import app.zeraph.origo.common.Log
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.embedded.EmbeddedChannel
import java.lang.module.ModuleDescriptor
import java.lang.module.ModuleFinder
import java.lang.module.ModuleReader
import java.lang.module.ModuleReference
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.URI
import java.nio.ByteBuffer
import java.util.Optional
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddressRewriterTest {

    open class Connection(@JvmField var address: SocketAddress?) : ChannelInboundHandlerAdapter()

    private class RemoteChannel : EmbeddedChannel() {
        override fun remoteAddress0(): SocketAddress = EDGE
    }

    /** A module that holds only [Connection], the way some servers load the game's classes. */
    private class ConnectionModule(descriptor: ModuleDescriptor) : ModuleReference(descriptor, URI("test:/connection")) {
        override fun open() = object : ModuleReader {
            override fun find(name: String): Optional<URI> =
                Optional.ofNullable(Connection::class.java.classLoader.getResource(name)?.toURI())
            override fun read(name: String): Optional<ByteBuffer> =
                find(name).map { ByteBuffer.wrap(it.toURL().readBytes()) }
            override fun list(): Stream<String> = Stream.of(Connection::class.java.name.replace('.', '/') + ".class")
            override fun close() = Unit
        }
    }

    private fun load(descriptor: ModuleDescriptor): Class<*> {
        val module = ConnectionModule(descriptor)
        val finder = object : ModuleFinder {
            override fun find(name: String): Optional<ModuleReference> = Optional.of<ModuleReference>(module).filter { name == descriptor.name() }
            override fun findAll(): Set<ModuleReference> = setOf(module)
        }
        val boot = ModuleLayer.boot()
        val configuration = boot.configuration().resolve(finder, ModuleFinder.of(), listOf(descriptor.name()))
        val layer = boot.defineModulesWithOneLoader(configuration, Connection::class.java.classLoader)
        return layer.findLoader(descriptor.name()).loadClass(Connection::class.java.name)
    }

    private fun rewrite(type: Class<*>): Any? {
        val connection = type.getConstructor(SocketAddress::class.java).newInstance(EDGE)
        val channel = RemoteChannel()
        channel.pipeline().addLast("packet_handler", connection as ChannelHandler)
        AddressRewriter.rewrite(channel, "packet_handler", PLAYER)
        return type.getField("address").get(connection)
    }

    @Test
    fun `sets the address whether or not the server uses named modules`() {
        val packages = setOf(Connection::class.java.packageName)
        val named = load(ModuleDescriptor.newAutomaticModule("game").packages(packages).build())
        assertTrue(named.module.isNamed)

        assertEquals(PLAYER, rewrite(Connection::class.java))
        assertEquals(PLAYER, rewrite(named))
    }

    @Test
    fun `says so once when the address could not be set`() {
        val warnings = mutableListOf<String>()
        Log.install({}, warnings::add)
        repeat(2) {
            val channel = RemoteChannel()
            channel.pipeline().addLast("packet_handler", Connection(null))
            AddressRewriter.rewrite(channel, "packet_handler", PLAYER)
        }
        Log.install({}, {})
        assertTrue(warnings.single().contains("Could not set the player's address"))
    }

    private companion object {
        val EDGE = InetSocketAddress("198.51.100.20", 40000)
        val PLAYER = InetSocketAddress("203.0.113.9", 51234)
    }
}
