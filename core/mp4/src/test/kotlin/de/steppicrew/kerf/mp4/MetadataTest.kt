package de.steppicrew.kerf.mp4

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.time.OffsetDateTime

private const val PLACE = "+48.1371+011.5761/"
private val MUNICH = Coordinates(48.1371, 11.5761)
private val NEW_DATE = OffsetDateTime.parse("2026-05-04T12:34:56+02:00")

class MetadataTest {
    private val track = TestTrack(stts = listOf(4 to 40), stss = listOf(1))

    private fun quickTimeText(
        type: String,
        text: String,
    ) = latin1Box(
        type,
        bytes {
            writeShort(text.length)
            writeShort(0x15c7)
            writeBytes(text)
        },
    )

    /** Like [box], for types with a © (one byte in the file). */
    private fun latin1Box(
        type: String,
        body: ByteArray,
    ) = box("xxxx", body).also { type.toByteArray(Charsets.ISO_8859_1).copyInto(it, 4) }

    private fun data(text: String) =
        box(
            "data",
            bytes {
                writeInt(1)
                writeInt(0)
                writeBytes(text)
            },
        )

    /** Apple's `meta`: numbered items named by a `keys` box. */
    private fun appleMeta(vararg items: Pair<String, String>) =
        box(
            "meta",
            fullBox("hdlr", 0) { write(ByteArray(20)) },
            fullBox("keys", 0) {
                writeInt(items.size)
                items.forEach { (key, _) -> write(box("mdta", key.toByteArray())) }
            },
            box(
                "ilst",
                *items
                    .mapIndexed { i, (_, value) -> data(value).let { bytes { writeInt(8 + it.size).also { _ -> writeInt(i + 1) } } + it } }
                    .toTypedArray(),
            ),
        )

    private fun movie(vararg extras: ByteArray): Pair<Mp4Movie, SeekableSource> {
        val source = ByteArraySource(fileWithData(track, extras.fold(ByteArray(0), ByteArray::plus)))
        return Mp4Parser.parse(source) to source
    }

    private fun read(vararg extras: ByteArray): VideoMetadata = movie(*extras).let { (movie, source) -> movie.metadata(source) }

    private fun export(
        changes: MetadataChanges,
        vararg extras: ByteArray,
    ): ByteArray {
        val (movie, source) = movie(*extras)
        val out = ByteArrayOutputStream()
        val plan = Remuxer.plan(listOf(movie), listOf(source), listOf(RemuxSegment(0, 0, 160_000)), changes = changes)
        plan.writer.write(Channels.newChannel(out))
        return out.toByteArray()
    }

    private fun ByteArray.metadata() = ByteArraySource(this).let { Mp4Parser.parse(it).metadata(it) }

    private fun ByteArray.latin1() = String(this, Charsets.ISO_8859_1)

    @Test
    fun `a location is found and removed in every place`() {
        val places =
            mapOf(
                "udta" to box("udta", quickTimeText("©xyz", PLACE)),
                "Apple" to appleMeta("com.apple.quicktime.location.ISO6709" to PLACE),
                "freeform" to box("udta", box("meta", ByteArray(4) + fullBox("hdlr", 0) {} + box("ilst", latin1Box("©xyz", data(PLACE))))),
                "XMP attribute" to box("udta", box("XMP_", "<a exif:GPSLatitude=\"48,8.2N\" xmp:Rating=\"5\"/>".toByteArray())),
                "XMP element" to box("udta", box("XMP_", "<a><exif:GPSLatitude>48,8.2N</exif:GPSLatitude></a>".toByteArray())),
                "maker's text" to box("udta", box("abcd", "{\"Latitude\":48.1}".toByteArray())),
                "3GPP" to
                    box(
                        "udta",
                        fullBox("loci", 0) {
                            writeShort(0)
                            writeBytes("Munich")
                            writeByte(0)
                            writeByte(0)
                            writeInt((11.5761 * 65536).toInt())
                            writeInt((48.1371 * 65536).toInt())
                            writeInt(0)
                        },
                    ),
            )
        for ((name, extra) in places) {
            assertTrue(name, read(extra).hasLocation)
            val cleaned = export(MetadataChanges(removeLocation = true), extra)
            assertFalse(name, cleaned.metadata().hasLocation)
            assertFalse(name, listOf("48.13", "48,8", "48.1").any { it in cleaned.latin1() })
            // Untouched without the change.
            assertTrue(name, export(MetadataChanges.NONE, extra).metadata().hasLocation)
        }
        for (name in listOf("udta", "Apple", "freeform")) assertEquals(name, MUNICH, read(places.getValue(name)).coordinates)
        assertEquals(48.1371, read(places.getValue("3GPP")).coordinates!!.latitude, 0.0001)
        assertEquals(11.5761, read(places.getValue("3GPP")).coordinates!!.longitude, 0.0001)
    }

    @Test
    fun `a location blanked by Android is reported and not copied`() {
        // As Android 16 hands it over: the size is left, the rest is zeros.
        val blanked = box("udta", quickTimeText("©nam", "Title"), ByteArray(35).also { it[3] = 35 })
        val metadata = read(blanked)
        assertTrue(metadata.locationWithheld)
        assertFalse(metadata.hasLocation)
        val saved = export(MetadataChanges.NONE, blanked)
        assertFalse(saved.metadata().locationWithheld)
        assertTrue("Title" in saved.latin1())
        assertFalse(read(box("udta", quickTimeText("©nam", "Title"))).locationWithheld)
    }

    @Test
    fun `removing the location keeps everything else`() {
        val meta =
            appleMeta(
                "com.apple.quicktime.make" to "Apple",
                "com.apple.quicktime.location.ISO6709" to PLACE,
                "title" to "My location",
            )
        val cleaned =
            export(
                MetadataChanges(removeLocation = true),
                box("udta", quickTimeText("©xyz", PLACE), quickTimeText("©mak", "Phone"), ByteArray(4)),
                meta,
                box("udta", box("XMP_", "<a exif:GPSLatitude=\"48,8.2N\" xmp:Rating=\"5\"/>".toByteArray())),
            ).latin1()
        for (kept in listOf("Phone", "Apple", "My location", "xmp:Rating=\"5\"")) assertTrue(kept, kept in cleaned)
    }

    @Test
    fun `a video without a location has none`() {
        val metadata = read(box("udta", quickTimeText("©mak", "Phone")), appleMeta("title" to "+49 123 4567"))
        assertFalse(metadata.hasLocation)
        assertNull(metadata.coordinates)
        assertNull(metadata.recordedAt)
    }

    @Test
    fun `tracks with positions go with the location`() {
        fun gps(handler: String) =
            TestTrack(handler = handler, trackId = 2, stts = listOf(1 to 40), sizes = listOf(32), chunkOffsets = listOf(0))
        val caption = "GPS (11.5, 48.1, 15), D 24m, H 10m".padEnd(40).toByteArray()

        fun tracks(
            handler: String,
            text: ByteArray,
            changes: MetadataChanges,
        ): List<String> {
            // The caption's bytes are in front, where the chunk offset 0 points.
            val front = box("free", text)
            val source =
                ByteArraySource(
                    front + ftyp + moov(track.copy(chunkOffsets = listOf(0)), gps(handler).copy(chunkOffsets = listOf(8))),
                )
            val plan = Remuxer.plan(listOf(Mp4Parser.parse(source)), listOf(source), listOf(RemuxSegment(0, 0, 160_000)), changes = changes)
            val out = ByteArrayOutputStream().also { plan.writer.write(Channels.newChannel(it)) }
            return Mp4Parser.parse(ByteArraySource(out.toByteArray())).tracks.map { it.handler }
        }
        val remove = MetadataChanges(removeLocation = true)
        assertEquals(listOf("vide", "meta"), tracks("meta", caption, MetadataChanges.NONE))
        assertEquals(listOf("vide"), tracks("meta", caption, remove))
        assertEquals(listOf("vide"), tracks("sbtl", caption, remove))
        assertEquals(listOf("vide", "sbtl"), tracks("sbtl", "Hello".padEnd(40).toByteArray(), remove))
    }

    @Test
    fun `the date changes in every place`() {
        val day = box("udta", quickTimeText("©day", "2020-01-02T03:04:05+0100"))
        val apple = appleMeta("com.apple.quicktime.creationdate" to "2020-01-02T03:04:05+0100", "title" to "2020-01-02")
        val xmp =
            box("udta", box("XMP_", "<a xmp:CreateDate='2020-01-02'><exif:DateTimeOriginal>2020</exif:DateTimeOriginal></a>".toByteArray()))
        assertEquals(OffsetDateTime.parse("2020-01-02T03:04:05+01:00"), read(day).recordedAt)
        assertEquals(OffsetDateTime.parse("2020-01-02T03:04:05+01:00"), read(apple).recordedAt)

        val changed = export(MetadataChanges(recordedAt = NEW_DATE), day, apple, xmp)
        assertEquals(NEW_DATE, changed.metadata().recordedAt)
        val text = changed.latin1()
        assertEquals(2, Regex.fromLiteral("2026-05-04T12:34:56+0200").findAll(text).count())
        assertEquals(2, Regex.fromLiteral("2026-05-04T12:34:56+02:00").findAll(text).count())
        assertEquals(1, Regex("2020").findAll(text).count()) // the title

        // Without such values, the header boxes tell it, in UTC.
        val plain = export(MetadataChanges(recordedAt = NEW_DATE))
        assertEquals(NEW_DATE.toInstant(), plain.metadata().recordedAt!!.toInstant())
        val boxes =
            Mp4Parser
                .parse(ByteArraySource(plain))
                .tracks
                .single()
                .boxes
        val seconds = ByteBuffer.wrap(boxes.tkhd).getInt(12)
        assertTrue(seconds != 0)
        assertEquals(
            listOf(seconds, seconds),
            listOf(16).map { ByteBuffer.wrap(boxes.tkhd).getInt(it) } + ByteBuffer.wrap(boxes.mdhd).getInt(12),
        )
    }

    private fun matrix(
        turns: Int,
        matrix: List<Int>,
    ): List<Int> {
        // The header's size field: 64 x 48.
        val tkhd = trak(track.copy(matrix = matrix)).copyOfRange(8, 8 + 92)
        ByteBuffer.wrap(tkhd).putInt(84, 64 shl 16).putInt(88, 48 shl 16)
        val boxes = TrackBoxes(tkhd, ByteArray(20), ByteArray(0), ByteArray(0), ByteArray(0), ByteArray(0), emptyList())
        val turned = ByteBuffer.wrap(boxes.changed(MetadataChanges(quarterTurns = turns), isVideo = true).matrix())
        return List(9) { turned.getInt() }
    }

    @Test
    fun `turning composes with the original's rotation`() {
        val one = 1 shl 16
        val w = 1 shl 30
        val upright = listOf(one, 0, 0, 0, one, 0, 0, 0, w)
        val right = listOf(0, one, 0, -one, 0, 0, 48 shl 16, 0, w)
        val upsideDown = listOf(-one, 0, 0, 0, -one, 0, 64 shl 16, 48 shl 16, w)
        val left = listOf(0, -one, 0, one, 0, 0, 0, 64 shl 16, w)
        assertEquals(listOf(upright, right, upsideDown, left, upright), (0..4).map { matrix(it, upright) })
        assertEquals(upsideDown, matrix(1, right))
        assertEquals(upright, matrix(-1, right))
        assertEquals(right, matrix(1, List(9) { 0 })) // no matrix counts as upright
    }

    @Test
    fun `no changes leave every byte`() {
        val extra = box("udta", quickTimeText("©xyz", PLACE), quickTimeText("©day", "2020"))
        val (movie, _) = movie(extra)
        assertArrayEquals(extra, movie.template(MetadataChanges.NONE).moovExtras.single())
    }
}
