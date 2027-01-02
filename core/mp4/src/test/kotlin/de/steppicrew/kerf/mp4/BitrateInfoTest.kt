package de.steppicrew.kerf.mp4

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.Channels

/** Videos from one encoder whose `stsd` boxes differ only in their bit rates, as TikTok's do. */
class BitrateInfoTest {
    private val original =
        File(requireNotNull(javaClass.classLoader.getResource("h264_bframes_aac.mp4")).toURI()).readBytes()

    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)

    /** A copy with every [type] box changed by [change], which gets the position of the box's body. */
    private fun ByteArray.patched(
        type: String,
        change: ByteBuffer.(Int) -> Unit,
    ): ByteArray {
        val copy = copyOf()
        val found = Regex(type).findAll(text()).map { it.range.last + 1 }.toList()
        assertTrue("no $type", found.isNotEmpty())
        found.forEach { ByteBuffer.wrap(copy).change(it) }
        return copy
    }

    // The fixture's esds body: version 4, tag and length 5, id and flags 3, tag and length 5, types 2, buffer size 3.
    private val otherBitrates =
        original
            .patched("btrt") { putInt(it + 4, 123_456).putInt(it + 8, 123_456) }
            .patched("esds") { putInt(it + 22, 77_777).putInt(it + 26, 77_777) }

    private fun join(vararg files: ByteArray): Mp4Movie {
        val sources = files.map { ByteArraySource(it) }
        val segments = files.indices.map { RemuxSegment(it, 0, 4_000_000) }
        val out = ByteArrayOutputStream()
        Remuxer.plan(sources.map { Mp4Parser.parse(it) }, sources, segments).writer.write(Channels.newChannel(out))
        return Mp4Parser.parse(ByteArraySource(out.toByteArray()))
    }

    @Test
    fun `videos that differ only in their bit rates are joined, and the output states none`() {
        val first = Mp4Parser.parse(ByteArraySource(original))
        val out = join(original, otherBitrates)
        assertEquals(200, out.videoTrack!!.sampleCount)
        for ((source, track) in first.tracks.zip(out.tracks)) {
            val stsd = track.boxes.stsd
            assertFalse(stsd.text().contains("btrt"))
            assertArrayEquals(source.stsdWithoutBitrates(), stsd)
            assertEquals(stsd.size, ByteBuffer.wrap(stsd).getInt(0))
            assertEquals(stsd.size - 16, ByteBuffer.wrap(stsd).getInt(16))
        }
        val audio = out.tracks.single { it.isAudio }.boxes
        val esds = audio.stsd.copyOfRange(audio.stsd.text().indexOf("esds") + 4, audio.stsd.size)
        assertArrayEquals(ByteArray(11), esds.copyOfRange(19, 30))
        // What the decoder needs follows: the DecoderSpecificInfo descriptor, tag 5.
        assertEquals(5, esds[30].toInt())
    }

    @Test
    fun `equal bit rates are kept`() {
        val first = Mp4Parser.parse(ByteArraySource(original))
        join(original, original).tracks.zip(first.tracks).forEach { (out, source) ->
            assertArrayEquals(source.boxes.stsd, out.boxes.stsd)
        }
    }

    @Test
    fun `other differences are still refused`() {
        val otherProfile = otherBitrates.patched("avcC") { put(it + 1, 77) }
        val otherAudio = otherBitrates.patched("esds") { put(it + 35, 0) }
        for (other in listOf(otherProfile, otherAudio)) {
            assertThrows(IncompatibleSourcesException::class.java) { join(original, other) }
        }
    }
}
