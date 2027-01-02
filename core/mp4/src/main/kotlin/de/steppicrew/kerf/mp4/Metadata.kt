package de.steppicrew.kerf.mp4

import java.time.OffsetDateTime

/** What an export writes differently from the original's metadata; by default, nothing. */
data class MetadataChanges(
    /** Turns the picture clockwise by this many quarter turns, on top of the original's rotation. */
    val quarterTurns: Int = 0,
    /** The new recording date and time; null keeps the original's. */
    val recordedAt: OffsetDateTime? = null,
    val removeLocation: Boolean = false,
) {
    val isEmpty: Boolean get() = this == NONE

    companion object {
        val NONE = MetadataChanges()
    }
}

/** Where a video was recorded, in degrees. */
data class Coordinates(
    val latitude: Double,
    val longitude: Double,
)

/** What a video says about itself, as far as [MetadataChanges] can change it. */
class VideoMetadata(
    val recordedAt: OffsetDateTime?,
    /** Whether the video tells where it was recorded, in whatever form. */
    val hasLocation: Boolean,
    /** The place, if the video gives it in a form Kerf reads; else null even if [hasLocation]. */
    val coordinates: Coordinates?,
    /** Whether the container has a rotation that every player understands the same way. */
    val canTurn: Boolean,
    /** Whether Android blanked a location before Kerf got the file, as it does for videos other apps hand over. */
    val locationWithheld: Boolean = false,
)

/** [source] is this movie's file: captions are looked into, as drones write the position there. */
fun Mp4Movie.metadata(source: SeekableSource): VideoMetadata {
    val boxes = moovExtras + fileExtras + tracks.flatMap { it.boxes.extras }
    val location = LocationRemoval().also { removal -> boxes.forEach { removal.edit(it) } }
    val dates = DateChange(null).also { change -> boxes.forEach { change.edit(it) } }
    return VideoMetadata(
        recordedAt = dates.found ?: mvhd.creationTime(),
        hasLocation = location.found || tracks.any { it.recordsLocation() || it.captionsTellLocation(source) },
        coordinates = location.coordinates,
        canTurn = true,
        locationWithheld = location.withheld,
    )
}

/** What the output takes from this movie, with [changes]. */
internal fun Mp4Movie.template(changes: MetadataChanges): MovieTemplate =
    MovieTemplate(
        ftyp = ftyp,
        mvhd = mvhd.withCreationTime(changes.recordedAt),
        moovExtras = moovExtras.changed(changes),
        fileExtras = fileExtras.changed(changes),
    )

internal fun TrackBoxes.changed(
    changes: MetadataChanges,
    isVideo: Boolean,
): TrackBoxes {
    val turns = if (isVideo) changes.quarterTurns else 0
    return TrackBoxes(
        tkhd = tkhd.withCreationTime(changes.recordedAt).turned(turns),
        mdhd = mdhd.withCreationTime(changes.recordedAt),
        hdlr = hdlr,
        mediaHeader = mediaHeader,
        dinf = dinf,
        stsd = stsd,
        extras = extras.changed(changes),
    )
}

private fun List<ByteArray>.changed(changes: MetadataChanges): List<ByteArray> {
    val edits =
        listOfNotNull(BlankRemoval(), LocationRemoval().takeIf { changes.removeLocation }, changes.recordedAt?.let { DateChange(it) })
    return mapNotNull { box -> edits.fold(box as ByteArray?) { edited, edit -> edited?.let(edit::edit) } }
}

/** Sample formats of action cameras, drones and phones that hold GPS data: GoPro, Google, DJI, Sony. */
private val LOCATION_FORMATS = setOf("gpmd", "camm", "djmd", "dbgi", "rtmd")
private const val CAPTIONS_TO_CHECK = 50
private const val MAX_CAPTION_SIZE = 4096

/** Whether this is a track known to record positions. */
internal fun Mp4Track.recordsLocation(): Boolean =
    !isVideo && !isAudio && (boxes.sampleFormat() in LOCATION_FORMATS || boxes.stsd.text().contains("location", ignoreCase = true))

/**
 * Whether a track has to go for a video without location: any timed metadata not known to be
 * harmless, since it may hold positions in a form Kerf doesn't know. Captions are checked by
 * [captionsTellLocation] instead.
 */
internal fun Mp4Track.mayRecordLocation(): Boolean =
    when {
        isVideo || isAudio || isSubtitle || handler == "tmcd" -> false
        boxes.sampleFormat() == "mebx" -> recordsLocation() // Apple's: the description names every value in it
        else -> true
    }

/** Whether the first captions give a position, as those written by drones do. */
internal fun Mp4Track.captionsTellLocation(source: SeekableSource): Boolean =
    isSubtitle &&
        (0 until minOf(sampleCount, CAPTIONS_TO_CHECK)).any { i ->
            val size = minOf(samples.layout.sizes[i], MAX_CAPTION_SIZE)
            val bytes = ByteArray(size).also { source.read(samples.layout.offsets[i], size).get(it) }
            tellsLocation(bytes)
        }
