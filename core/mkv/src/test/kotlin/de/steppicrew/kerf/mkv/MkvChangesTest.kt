package de.steppicrew.kerf.mkv

import de.steppicrew.kerf.mp4.ByteArraySource
import de.steppicrew.kerf.mp4.Coordinates
import de.steppicrew.kerf.mp4.FileChannelSource
import de.steppicrew.kerf.mp4.MetadataChanges
import de.steppicrew.kerf.mp4.RemuxSegment
import de.steppicrew.kerf.mp4.VideoMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.channels.Channels
import java.time.OffsetDateTime

class MkvChangesTest {
    private val newDate = OffsetDateTime.parse("2026-05-04T12:34:56+02:00")

    private fun tags(vararg values: Pair<String, String>): ByteArray =
        EbmlWriter()
            .apply {
                master(Id.TAGS) {
                    master(Id.TAG) {
                        for ((name, value) in values) {
                            master(Id.SIMPLE_TAG) {
                                binary(Id.TAG_NAME, name.toByteArray())
                                binary(Id.TAG_STRING, value.toByteArray())
                            }
                        }
                    }
                }
            }.toByteArray()

    /** Cuts the fixture with [tags] instead of its own, and reads the result back from its headers alone. */
    private fun export(
        tags: ByteArray,
        changes: MetadataChanges,
    ): Pair<MkvMovie, VideoMetadata> =
        FileChannelSource.open(fixture("h264_bframes_aac_subs.mkv")).use { source ->
            val m = MkvParser.parse(source)
            val movie =
                MkvMovie(m.docType, m.ebmlHeader, m.infoChildren, m.timestampScale, null, m.tracks, m.chapters, listOf(tags), m.attachments)
            val out = ByteArrayOutputStream()
            val segments = listOf(RemuxSegment(0, 0, 4_000_000))
            MkvRemuxer.plan(listOf(movie), listOf(source), segments, changes = changes).writer.write(Channels.newChannel(out))
            val result = ByteArraySource(out.toByteArray())
            MkvParser.parse(result, MkvParser.Frames.NONE).let { it to it.metadata(result) }
        }

    private val tags =
        tags(
            "LOCATION" to "+48.1371+011.5761/",
            "COM.APPLE.QUICKTIME.CREATIONDATE" to "2020-01-02T03:04:05+0100",
            "ARTIST" to "Someone",
        )

    @Test
    fun `location and date are read from the tags`() {
        val (_, metadata) = export(tags, MetadataChanges.NONE)
        assertEquals(Coordinates(48.1371, 11.5761), metadata.coordinates)
        assertEquals(OffsetDateTime.parse("2020-01-02T03:04:05+01:00"), metadata.recordedAt)
        assertFalse(metadata.canTurn)
    }

    @Test
    fun `only the location is removed`() {
        val (movie, metadata) = export(tags, MetadataChanges(removeLocation = true))
        assertFalse(metadata.hasLocation)
        val text = movie.tags.joinToString { String(it) }
        assertFalse("48.1371" in text)
        assertTrue("Someone" in text && "2020-01-02" in text)
        assertEquals(3, movie.tracks.size) // the subtitles say nothing about a place
        assertEquals(emptyList<ByteArray>(), export(tags("LOCATION" to "Munich"), MetadataChanges(removeLocation = true)).first.tags)
    }

    @Test
    fun `the date changes in tags and header`() {
        val changes = MetadataChanges(recordedAt = newDate)
        assertEquals(newDate, export(tags, changes).second.recordedAt)
        val (movie, metadata) = export(tags("ARTIST" to "Someone"), changes)
        assertEquals(newDate.toInstant(), metadata.recordedAt!!.toInstant())
        assertEquals(1, movie.infoChildren.count { Element.parse(it, emptySet()).single().id == Id.DATE_UTC })
        assertNull(export(tags("ARTIST" to "Someone"), MetadataChanges.NONE).second.recordedAt)
    }

    @Test
    fun `tags behind the clusters are found`() {
        val file = fixture("h264_mkvmerge.mkv")
        val all = FileChannelSource.open(file).use { MkvParser.parse(it) }
        val headers = FileChannelSource.open(file).use { MkvParser.parse(it, MkvParser.Frames.NONE) }
        assertTrue(all.tags.isNotEmpty())
        assertEquals(all.tags.map { String(it) }, headers.tags.map { String(it) })
    }
}
