package de.steppicrew.kerf.mp4

import java.nio.ByteBuffer

/** Boxes as byte arrays, header included: how long the header is. */
internal const val BOX_START = 8
internal const val UUID_SIZE = 16
private const val XMP_UUID = "be7acfcb97a942e89c71999491e3afac"

internal fun ByteArray.text(): String = String(this, Charsets.ISO_8859_1)

internal fun ByteArray.textAt(at: Int): String = String(this, at, FOURCC_SIZE, Charsets.ISO_8859_1)

internal fun ByteArray.type(): String = textAt(FOURCC_SIZE)

internal fun ByteArray.isXmpUuid(): Boolean =
    size >= BOX_START + UUID_SIZE && copyOfRange(BOX_START, BOX_START + UUID_SIZE).joinToString("") { "%02x".format(it) } == XMP_UUID

/** The boxes inside this one from byte [from] on, and what follows them (e.g. QuickTime's closing zero); null if malformed. */
internal fun ByteArray.children(from: Int): Pair<List<ByteArray>, ByteArray>? {
    val buffer = ByteBuffer.wrap(this)
    val children = mutableListOf<ByteArray>()
    var at = from
    while (size - at >= BOX_START) {
        val length = buffer.getInt(at)
        if (length < BOX_START || length > size - at) return null
        children += copyOfRange(at, at + length)
        at += length
    }
    return if (at > size) null else children to copyOfRange(at, size)
}

/**
 * Whether Android has overwritten this box with zeros, all but its size: it does so with `loci` and `©xyz` when
 * an app without ACCESS_MEDIA_LOCATION reads a video from the media library.
 */
internal fun ByteArray.isBlanked(): Boolean = size > BOX_START && (FOURCC_SIZE until size).all { this[it].toInt() == 0 }

/** [box] with everything from byte [from] on replaced by [parts], and its new size. */
internal fun rebuilt(
    box: ByteArray,
    from: Int,
    parts: List<ByteArray>,
): ByteArray {
    val body = parts.fold(box.copyOf(from)) { all, part -> all + part }
    return body.also { ByteBuffer.wrap(it).putInt(0, it.size) }
}

/** The names in a `keys` box, in order; items refer to them by number, from 1. */
internal fun ByteArray.keys(): List<String>? = children(KEYS_ENTRIES)?.first?.map { it.copyOfRange(BOX_START, it.size).text() }

private const val KEYS_ENTRIES = BOX_START + 8 // after version, flags and the count

/** The position in a 3GPP `loci` box: after the place's name and a role come longitude and latitude. */
internal fun ByteArray.loci(): Coordinates? {
    val name = (LOCI_NAME until size).firstOrNull { this[it].toInt() == 0 }
    val at = (name ?: size) + 2
    if (at + 2 * Int.SIZE_BYTES > size) return null
    val buffer = ByteBuffer.wrap(this)
    return Coordinates(latitude = buffer.getInt(at + Int.SIZE_BYTES) / FIXED_ONE, longitude = buffer.getInt(at) / FIXED_ONE)
}

private const val LOCI_NAME = BOX_START + 6 // after version, flags and language
internal const val FIXED_ONE = 65536.0
