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

import app.zeraph.origo.common.address.Cidr
import app.zeraph.origo.common.edge.ZeraphEdges
import app.zeraph.origo.common.pipeline.OrigoDecoder
import io.netty.bootstrap.Bootstrap
import io.netty.bootstrap.ServerBootstrap
import io.netty.channel.Channel
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelInitializer
import io.netty.channel.DefaultChannelPipeline
import io.netty.channel.DefaultEventLoopGroup
import io.netty.channel.EventLoopGroup
import io.netty.channel.ServerChannel
import io.netty.channel.local.LocalAddress
import io.netty.channel.local.LocalChannel
import io.netty.channel.local.LocalServerChannel
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrigoTest {
    /** An in-JVM channel whose handlers see a player's address, as Geyser's does. */
    class PlayerChannel(parent: LocalServerChannel, peer: LocalChannel) : LocalChannel(parent, peer) {
        override fun newChannelPipeline(): DefaultChannelPipeline = object : DefaultChannelPipeline(View(this)) {}
    }

    private class View(channel: Channel) : Channel by channel {
        override fun remoteAddress(): SocketAddress = PLAYER
    }

    class PlayerServerChannel : LocalServerChannel() {
        override fun newLocalChannel(peer: LocalChannel): LocalChannel = PlayerChannel(this, peer)
    }

    private class Accepted(val hasDecoder: Boolean, val initialised: Boolean, val remote: SocketAddress?)

    private val settings = Settings(true, ZeraphEdges().apply { replace(listOf(Cidr.parse("198.51.100.0/24"), Cidr.parse("127.0.0.0/8"))) })

    /** Accepts one connection with Origo installed and reports what became of the server's channel. */
    private fun accept(group: EventLoopGroup, server: Class<out ServerChannel>, client: Class<out Channel>, address: SocketAddress, deferred: Boolean): Accepted {
        val accepted = CompletableFuture<Accepted>()
        var initialised = false
        val initializer = object : ChannelInitializer<Channel>() {
            override fun initChannel(channel: Channel) {
                val init = { _: Channel -> initialised = true; true }
                assertTrue(Origo.install(channel, settings, "packet_handler", if (deferred) init else null))
                accepted.complete(Accepted(channel.pipeline().get(OrigoDecoder.NAME) != null, initialised, channel.remoteAddress()))
            }

            @Deprecated("Deprecated in Netty")
            override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                accepted.completeExceptionally(cause)
            }
        }
        try {
            val listening = ServerBootstrap().group(group).channel(server).childHandler(initializer).bind(address).sync().channel()
            Bootstrap().group(group).channel(client).handler(ChannelInboundHandlerAdapter()).connect(listening.localAddress()).sync()
            return accepted.get(5, TimeUnit.SECONDS)
        } finally {
            group.shutdownGracefully(0, 1, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `leaves an in-JVM connection alone even if it reports an edge address`() {
        for (deferred in listOf(false, true)) {
            val accepted = accept(DefaultEventLoopGroup(), PlayerServerChannel::class.java, LocalChannel::class.java, LocalAddress("origo-$deferred"), deferred)
            assertFalse(accepted.hasDecoder)
            assertEquals(deferred, accepted.initialised)
            assertEquals(PLAYER, accepted.remote)
        }
    }

    @Test
    fun `checks every connection over a socket, loopback included`() {
        for (deferred in listOf(false, true)) {
            val address = InetSocketAddress(InetAddress.getLoopbackAddress(), 0)
            val accepted = accept(NioEventLoopGroup(), NioServerSocketChannel::class.java, NioSocketChannel::class.java, address, deferred)
            assertTrue(accepted.hasDecoder)
            assertFalse(accepted.initialised)
        }
    }

    private companion object {
        val PLAYER = InetSocketAddress("198.51.100.20", 40000)
    }
}
