package xyz.orachen.health.panel.watch

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class WatchSleepWindow(val startMs: Long, val endMs: Long)

/** File selection and the legacy sleep-state format; no stage or sensor data is inferred. */
internal object WatchLegacySleep {
    const val DICTIONARY_BIT = 143
    const val SERVICE = 0x0a
    const val PARAMETERS = 0x02
    const val STATE_NAME = "sleep_state.bin"
    const val STATE_TYPE = 0x0e
    const val MAX_FILE_BYTES = 16 * 1_000
    private const val RECORD_BYTES = 16
    private const val DAY_SECONDS = 86_400L

    enum class Route(val code: String) {
        DICTIONARY("dictionary_700013"),
        STATE_2C("sleep_state_2c"),
        STATE_0A("sleep_state_0a"),
    }

    fun route(dictionary: Boolean, stateVia2c: Boolean?): Route = when {
        dictionary -> Route.DICTIONARY
        stateVia2c == true -> Route.STATE_2C
        else -> Route.STATE_0A
    }

    fun stateVia2c(settings: WatchFields): Boolean? {
        if (settings.has(127) && settings.resultCode() != 100000) return null
        val bitmap = settings.bytesOrEmpty(2).singleOrNull() ?: return null
        return bitmap.toInt() and 0x02 != 0
    }

    fun listFilesRequest(start: Int, end: Int): WatchFields =
        WatchFields().number(2, 1).put(0x83, WatchFields().integer(4, start).integer(5, end).encode())

    fun fileNames(reply: WatchFields): List<String> {
        if (!reply.has(1)) throw WatchProtocolException("旧睡眠文件清单未确认")
        return reply.bytesOrEmpty(1).toString(Charsets.UTF_8).split(';').filter { it.isNotEmpty() }
    }

    fun appendChunk(raw: ByteArray, file: ByteArray, offset: Int, blockEnd: Int, sequence: Int): Int {
        if (raw.size < 2 || (raw[0].toInt() and 0xff) != (sequence and 0xff) ||
            raw.size - 1 > blockEnd - offset
        ) throw WatchProtocolException("旧睡眠文件分片不连续")
        raw.copyInto(file, offset, startIndex = 1)
        return offset + raw.size - 1
    }

    fun parseState(data: ByteArray, startSeconds: Int, endSeconds: Int): List<WatchSleepWindow> {
        if (data.size > MAX_FILE_BYTES || data.size % RECORD_BYTES != 0) {
            throw WatchProtocolException("旧睡眠文件记录长度无效")
        }
        val input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val windows = linkedSetOf<WatchSleepWindow>()
        while (input.remaining() >= RECORD_BYTES) {
            val start = input.int.toLong() and 0xffffffffL
            val end = input.int.toLong() and 0xffffffffL
            input.position(input.position() + 8)
            if (start == 0L && end == 0L) continue
            if (start == 0L || end - start !in 1..DAY_SECONDS) {
                throw WatchProtocolException("旧睡眠文件起止时间无效")
            }
            // Some firmware returns the whole file. Keep an interval crossing the start of
            // the requested window, but never import unfinished or unrelated intervals.
            if (end > startSeconds && end <= endSeconds) {
                windows.add(WatchSleepWindow(start * 1_000, end * 1_000))
            }
        }
        return windows.sortedBy { it.startMs }
    }
}
