package xyz.orachen.health.panel.watch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WatchLegacySleepTest {
    @Test
    fun sleepFileRouteUsesDeviceCapabilitiesInOrder() {
        val via2c = WatchLegacySleep.stateVia2c(WatchFields().number(2, 0x06))
        val via0a = WatchLegacySleep.stateVia2c(WatchFields().number(2, 0x04))
        assertEquals(WatchLegacySleep.Route.DICTIONARY, WatchLegacySleep.route(true, via0a))
        assertEquals(WatchLegacySleep.Route.STATE_2C, WatchLegacySleep.route(false, via2c))
        assertEquals(WatchLegacySleep.Route.STATE_0A, WatchLegacySleep.route(false, via0a))
        assertNull(WatchLegacySleep.stateVia2c(WatchFields().number(2, 2).integer(127, 144001)))
        assertNull(WatchLegacySleep.stateVia2c(WatchFields().put(2)))
    }

    @Test
    fun decodesSleepStateWithoutGeneratingStagesAndKeepsARecordCrossingTheCursor() {
        val from = 1_800_000_000
        val start = from - 600
        val end = from + 600
        val file = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(start).putInt(end).putLong(-1)
            .putInt(0).putInt(0).putLong(0)
            .putInt(start).putInt(end).putLong(0)
            .putInt(end + 1).putInt(end + 1000).putLong(0)
            .array()
        assertEquals(listOf(WatchSleepWindow(start * 1000L, end * 1000L)), WatchLegacySleep.parseState(file, from, end))
        assertThrows(WatchProtocolException::class.java) { WatchLegacySleep.parseState(file.copyOf(63), from, end) }
    }

    @Test
    fun legacyBlocksRejectUnorderedOrOversizedChunks() {
        val file = ByteArray(4)
        assertEquals(2, WatchLegacySleep.appendChunk(byteArrayOf(0, 7, 8), file, 0, 4, 0))
        assertThrows(WatchProtocolException::class.java) {
            WatchLegacySleep.appendChunk(byteArrayOf(2, 9), file, 2, 4, 1)
        }
        assertThrows(WatchProtocolException::class.java) {
            WatchLegacySleep.appendChunk(byteArrayOf(1, 9, 10, 11), file, 2, 4, 1)
        }
        assertEquals(4, WatchLegacySleep.appendChunk(byteArrayOf(1, 9, 10), file, 2, 4, 1))
        assertArrayEquals(byteArrayOf(7, 8, 9, 10), file)
    }
}
