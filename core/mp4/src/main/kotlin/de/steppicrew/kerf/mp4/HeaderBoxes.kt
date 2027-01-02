package de.steppicrew.kerf.mp4

import java.nio.ByteBuffer
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

private const val TIMES = BOX_START + 4 // creation and modification time follow version and flags in mvhd, tkhd and mdhd
private val MP4_EPOCH: Instant = Instant.parse("1904-01-01T00:00:00Z")
private const val MAX_UINT32 = 0xFFFF_FFFFL

/** The creation time of an `mvhd`, or null if it is not set. */
internal fun ByteArray.creationTime(): OffsetDateTime? {
    val buffer = ByteBuffer.wrap(this)
    val seconds = if (this[BOX_START].toInt() == 1) buffer.getLong(TIMES) else buffer.getInt(TIMES).toUInt().toLong()
    // A 64-bit field can hold nonsense far outside any calendar.
    return if (seconds in 1..MAX_UINT32) MP4_EPOCH.plusSeconds(seconds).atOffset(ZoneOffset.UTC) else null
}

/** An `mvhd`, `tkhd` or `mdhd` created and last changed at [date], unless that is null. */
internal fun ByteArray.withCreationTime(date: OffsetDateTime?): ByteArray {
    if (date == null) return this
    val seconds = Duration.between(MP4_EPOCH, date.toInstant()).seconds.coerceIn(1, MAX_UINT32)
    val copy = copyOf()
    val buffer = ByteBuffer.wrap(copy)
    if (this[BOX_START].toInt() == 1) {
        buffer.putLong(TIMES, seconds).putLong(TIMES + Long.SIZE_BYTES, seconds)
    } else {
        buffer.putInt(TIMES, seconds.toInt()).putInt(TIMES + Int.SIZE_BYTES, seconds.toInt())
    }
    return copy
}

/** A `tkhd` whose picture is turned clockwise by [quarterTurns] more; the size in it stays the unturned one. */
internal fun ByteArray.turned(quarterTurns: Int): ByteArray {
    val turns = Math.floorMod(quarterTurns, FULL_TURN)
    if (turns == 0) return this
    val copy = copyOf()
    val buffer = ByteBuffer.wrap(copy)
    val at = tkhdMatrixOffset()
    val width = buffer.getInt(at + TKHD_MATRIX_SIZE).toLong()
    val height = buffer.getInt(at + TKHD_MATRIX_SIZE + Int.SIZE_BYTES).toLong()
    // The matrix maps (x, y) to (ax + cy + tx, bx + dy + ty); a quarter turn clockwise maps (x, y) to (-y, x).
    var (a, b) = buffer.getInt(at) to buffer.getInt(at + MATRIX_B)
    var (c, d) = buffer.getInt(at + MATRIX_C) to buffer.getInt(at + MATRIX_D)
    if (listOf(a, b, c, d).all { it == 0 }) {
        a = FIXED_ONE.toInt()
        d = a
    }
    repeat(turns) {
        a = -b.also { b = a }
        c = -d.also { d = c }
    }

    // The turned picture's top left corner goes to 0, 0.
    fun shift(
        x: Int,
        y: Int,
    ): Int = -(minOf(0, width * x shr FIXED_BITS) + minOf(0, height * y shr FIXED_BITS)).toInt()
    buffer
        .putInt(at, a)
        .putInt(at + MATRIX_B, b)
        .putInt(at + MATRIX_C, c)
        .putInt(at + MATRIX_D, d)
    buffer.putInt(at + MATRIX_TX, shift(a, c)).putInt(at + MATRIX_TY, shift(b, d))
    if (buffer.getInt(at + MATRIX_W) == 0) buffer.putInt(at + MATRIX_W, 1 shl MATRIX_W_BITS)
    return copy
}

private const val FULL_TURN = 4
private const val FIXED_BITS = 16

// Byte offsets in the matrix, stored as a b u / c d v / tx ty w.
private const val MATRIX_B = 4
private const val MATRIX_C = 12
private const val MATRIX_D = 16
private const val MATRIX_TX = 24
private const val MATRIX_TY = 28
private const val MATRIX_W = 32
private const val MATRIX_W_BITS = 30

// Offsets in the whole tkhd box: header 8, version/flags 4, times/id/duration 20 (v0) or 32 (v1), then 16.
private const val TKHD_MATRIX_V0 = 48
private const val TKHD_MATRIX_V1 = 60
private const val TKHD_MATRIX_SIZE = 36

private fun ByteArray.tkhdMatrixOffset(): Int = if (this[BOX_START].toInt() == 1) TKHD_MATRIX_V1 else TKHD_MATRIX_V0

/** The `tkhd` transformation matrix (rotation and mirroring). */
internal fun TrackBoxes.matrix(): ByteArray = tkhd.tkhdMatrixOffset().let { tkhd.copyOfRange(it, it + TKHD_MATRIX_SIZE) }
