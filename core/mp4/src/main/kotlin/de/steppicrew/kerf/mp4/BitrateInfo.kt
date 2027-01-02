package de.steppicrew.kerf.mp4

import java.nio.ByteBuffer

/**
 * This track's `stsd` box without what it says about bit rates: `btrt` boxes removed, and the buffer size
 * and bit rates in an `esds` set to 0 (not stated). They only describe how large one file's samples
 * happen to be, so they differ between videos from the same encoder with the same settings, while no
 * decoder needs them. Anything not understood stays as it is.
 */
internal fun Mp4Track.stsdWithoutBitrates(): ByteArray {
    val stsd = boxes.stsd
    val fields = if (isVideo) VISUAL_FIELDS else AUDIO_FIELDS
    val known = (isVideo || isAudio) && stsd.size >= ENTRY + HEADER + fields && stsd.u32(ENTRY_COUNT) == 1
    val children = if (known) stsd.childBoxes(ENTRY + HEADER + fields, ENTRY + stsd.u32(ENTRY)) else null
    return children?.let { stsd.withoutBitrates(ENTRY + HEADER + fields, it) } ?: stsd
}

/** This `stsd` with a single entry, whose boxes are [children], the first at [start]. */
private fun ByteArray.withoutBitrates(
    start: Int,
    children: List<IntRange>,
): ByteArray {
    val result =
        children.filter { boxType(it.first) != "btrt" }.fold(copyOf(start)) { bytes, range ->
            val box = copyOfRange(range.first, range.last + 1)
            bytes + if (box.boxType(0) == "esds") box.withoutEsdsBitrates() else box
        }
    ByteBuffer.wrap(result).putInt(0, result.size).putInt(ENTRY, result.size - ENTRY)
    return result
}

/** The boxes that exactly fill `[start, end)`, which must be the rest of this array; else null. */
private fun ByteArray.childBoxes(
    start: Int,
    end: Int,
): List<IntRange>? {
    val boxes = mutableListOf<IntRange>()
    var at = start
    while (at + HEADER <= minOf(end, size)) {
        val length = u32(at)
        if (length < HEADER || length > end - at) return null
        boxes += at until at + length
        at += length
    }
    return boxes.takeIf { at == end && end == size }
}

private fun ByteArray.boxType(at: Int): String = String(this, at + Int.SIZE_BYTES, Int.SIZE_BYTES, Charsets.ISO_8859_1)

/** This `esds` box: an ES descriptor (tag 3) that starts with the decoder's configuration (tag 4). */
private fun ByteArray.withoutEsdsBitrates(): ByteArray {
    val es = descriptorBody(HEADER + Int.SIZE_BYTES, ES_DESCRIPTOR)
    // Flags set here mean optional fields before the decoder configuration; those files stay as they are.
    val config =
        es
            ?.takeIf { it + ES_FIELDS <= size && this[it + ES_FLAGS].toInt() and ES_OPTIONAL_FIELDS == 0 }
            ?.let { descriptorBody(it + ES_FIELDS, DECODER_CONFIG) }
            ?.takeIf { it + BITRATES_END <= size }
    return if (config == null) this else copyOf().also { it.fill(0, config + BITRATES, config + BITRATES_END) }
}

/** Where the body of the descriptor at [at] starts, after its tag and its length of up to 4 bytes; null if it isn't [tag]. */
private fun ByteArray.descriptorBody(
    at: Int,
    tag: Int,
): Int? {
    if (at >= size || this[at].toInt() != tag) return null
    val lastLengthByte = (at + 1..at + MAX_LENGTH_BYTES).firstOrNull { it < size && this[it] >= 0 }
    return lastLengthByte?.plus(1)
}

/** Bytes between a sample entry's header and its boxes. */
private const val VISUAL_FIELDS = 78
private const val AUDIO_FIELDS = 28

private const val HEADER = 8

// stsd: header 8, version/flags 4, entry count 4, then the entry.
private const val ENTRY_COUNT = 12
private const val ENTRY = 16

private const val ES_DESCRIPTOR = 3
private const val DECODER_CONFIG = 4
private const val MAX_LENGTH_BYTES = 4

// ES descriptor: id 2, flags 1.
private const val ES_FLAGS = 2
private const val ES_FIELDS = 3
private const val ES_OPTIONAL_FIELDS = 0xE0

// Decoder configuration: object type 1, stream type 1, then buffer size 3, maximum and average bit rate 4 each.
private const val BITRATES = 2
private const val BITRATES_END = 13

private fun ByteArray.u32(at: Int): Int = ByteBuffer.wrap(this).getInt(at)
