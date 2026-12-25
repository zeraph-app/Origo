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

package app.zeraph.origo.common.protocol

import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class HandshakeTest {
    @Test
    fun `round-trips a handshake`() {
        val built = Handshake(767, "play.example.com", 25565, 2, 0).withHost("play.example.com", UnpooledByteBufAllocator.DEFAULT)
        val length = built.readableBytes()
        val parsed = assertIs<Handshake.Read.Parsed>(Handshake.read(built)).handshake
        assertEquals(Handshake(767, "play.example.com", 25565, 2, length), parsed)
        assertEquals(0, built.readerIndex())
    }

    @Test
    fun `splits the forwarded address from the hostname`() {
        val forwarded = Handshake(767, "a.example.com${Handshake.MARKER}203.0.113.9/42", 25565, 2, 0).forwarded()!!
        assertEquals("a.example.com", forwarded.host)
        assertEquals(InetSocketAddress("203.0.113.9", 42), forwarded.address)
        assertNull(Handshake(767, "a.example.com", 25565, 2, 0).forwarded())
        assertNull(Handshake(767, "a.example.com${Handshake.MARKER}not-an-ip/1", 25565, 2, 0).forwarded()!!.address)
    }

    @Test
    fun `keeps handshake properties when splitting off the forwarded address`() {
        val forwarded = Handshake(778, "zeraph.example.com?_o=example.com:25565${Handshake.MARKER}203.0.113.9/42", 25565, 2, 0).forwarded()!!
        assertEquals("zeraph.example.com?_o=example.com:25565", forwarded.host)
        assertEquals(InetSocketAddress("203.0.113.9", 42), forwarded.address)
    }

    @Test
    fun `reads the longest host a client can send with the edge marker appended`() {
        val host = "€".repeat(1024) + Handshake.MARKER + "2001:db8:ffff:ffff:ffff:ffff:255.255.255.255/65535"
        val built = Handshake(778, host, 25565, 2, 0).withHost(host, UnpooledByteBufAllocator.DEFAULT)
        assertEquals(host, assertIs<Handshake.Read.Parsed>(Handshake.read(built)).handshake.host)
    }

    @Test
    fun `rejects a packet ID that is not a single byte`() {
        val handshake = Handshake(767, "a.example.com", 25565, 2, 0).withHost("a.example.com", UnpooledByteBufAllocator.DEFAULT)
        val bytes = ByteArray(handshake.readableBytes()).also(handshake::readBytes)
        assertIs<Handshake.Read.Parsed>(Handshake.read(Unpooled.wrappedBuffer(bytes)))

        val padded = byteArrayOf((bytes[0] + 1).toByte(), 0x80.toByte(), 0) + bytes.drop(2)
        assertIs<Handshake.Read.NotHandshake>(Handshake.read(Unpooled.wrappedBuffer(padded)))
    }

    @Test
    fun `rejects what is not a handshake`() {
        assertIs<Handshake.Read.NotHandshake>(Handshake.read(Unpooled.wrappedBuffer(byteArrayOf(0xFE.toByte()))))
        assertIs<Handshake.Read.NotHandshake>(Handshake.read(Unpooled.wrappedBuffer(byteArrayOf(3, 0x05, 0, 0))))
        assertIs<Handshake.Read.NotHandshake>(Handshake.read(Unpooled.wrappedBuffer(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x7F))))
        assertIs<Handshake.Read.Incomplete>(Handshake.read(Unpooled.wrappedBuffer(byteArrayOf(20, 0))))
    }
}
