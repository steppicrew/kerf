package de.steppicrew.kerf.mkv

import de.steppicrew.kerf.mp4.MetadataChanges
import de.steppicrew.kerf.mp4.SeekableSource
import de.steppicrew.kerf.mp4.VideoMetadata
import de.steppicrew.kerf.mp4.formatDate
import de.steppicrew.kerf.mp4.isDateName
import de.steppicrew.kerf.mp4.isLocationName
import de.steppicrew.kerf.mp4.parseCoordinates
import de.steppicrew.kerf.mp4.parseDate
import de.steppicrew.kerf.mp4.tellsLocation
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** DateUTC counts nanoseconds from here. */
private val MKV_EPOCH: Instant = Instant.parse("2001-01-01T00:00:00Z")
private val TAG_MASTERS = setOf(Id.TAGS, Id.TAG, Id.SIMPLE_TAG)
private const val SUBTITLES_TO_CHECK = 50
private const val MAX_SUBTITLE_SIZE = 4096

/**
 * What this movie says about itself. [source] is its file: subtitles are looked into, as drones
 * write the position there, if the movie was parsed with their frames.
 *
 * It can't be turned: Matroska's ProjectionPoseRoll counts counterclockwise, as FFmpeg reads it, but
 * ExoPlayer, and so most players on Android, takes it as clockwise and would show it upside down.
 */
fun MkvMovie.metadata(source: SeekableSource): VideoMetadata {
    val values = tags.flatMap { Element.parse(it, TAG_MASTERS) }.flatMap { it.simpleTags() }
    val locations = values.filter { it.tellsLocation() }
    return VideoMetadata(
        recordedAt = values.filter { isDateName(it.tagName) }.firstNotNullOfOrNull { parseDate(it.tagText) } ?: dateUtc(),
        hasLocation = locations.isNotEmpty() || tracks.any { it.subtitlesTellLocation(source) },
        coordinates = locations.firstNotNullOfOrNull { parseCoordinates(it.tagText) },
        canTurn = false,
    )
}

private fun MkvMovie.dateUtc(): OffsetDateTime? =
    infoChildren
        .flatMap { Element.parse(it, emptySet()) }
        .firstOrNull { it.id == Id.DATE_UTC && it.data.size == Long.SIZE_BYTES }
        ?.let { MKV_EPOCH.plusNanos(it.uint).atOffset(ZoneOffset.UTC) }

/** Info's children for the output, with [changes]. */
internal fun MkvMovie.infoChildren(changes: MetadataChanges): List<ByteArray> {
    val date = changes.recordedAt ?: return infoChildren
    val nanos = Duration.between(MKV_EPOCH, date.toInstant()).toNanos()
    val dateUtc = EbmlWriter().apply { uint(Id.DATE_UTC, nanos, Long.SIZE_BYTES) }.toByteArray()
    return infoChildren.filterNot { bytes -> Element.parse(bytes, emptySet()).single().id == Id.DATE_UTC } + dateUtc
}

/** [tags] (whole Tags elements) with [changes]; one left without any tag goes. */
internal fun changedTags(
    tags: List<ByteArray>,
    changes: MetadataChanges,
): List<ByteArray> {
    if (!changes.removeLocation && changes.recordedAt == null) return tags
    return tags.mapNotNull { bytes ->
        val root = Element.parse(bytes, TAG_MASTERS).single()
        val kept =
            root.children.orEmpty().mapNotNull { tag ->
                if (tag.id != Id.TAG) return@mapNotNull tag.takeUnless { it.id == Id.CRC_32 } // no longer true
                val children = tag.children.orEmpty().mapNotNull { it.changed(changes) }
                if (children.any { it.id == Id.SIMPLE_TAG }) tag.withChildren(children) else null
            }
        if (kept.none { it.id == Id.TAG }) null else EbmlWriter().apply { root.withChildren(kept).write(this) }.toByteArray()
    }
}

/** A Tag's child with [changes], or a SimpleTag's. */
private fun Element.changed(changes: MetadataChanges): Element? =
    when {
        id == Id.CRC_32 -> null // no longer true
        id != Id.SIMPLE_TAG -> this
        changes.removeLocation && tellsLocation() -> null
        else -> {
            val date = changes.recordedAt?.takeIf { isDateName(tagName) }?.let { formatDate(it).toByteArray() }
            withChildren(
                children.orEmpty().mapNotNull {
                    if (date != null &&
                        it.id == Id.TAG_STRING
                    ) {
                        Element(it.id, date, null)
                    } else {
                        it.changed(changes)
                    }
                },
            )
        }
    }

/** This element's SimpleTags at every depth; a tag may have further ones inside. */
private fun Element.simpleTags(): List<Element> =
    (if (id == Id.SIMPLE_TAG) listOf(this) else emptyList()) + children.orEmpty().flatMap { it.simpleTags() }

private val Element.tagName: String get() = child(Id.TAG_NAME)?.string.orEmpty()
private val Element.tagText: String get() = child(Id.TAG_STRING)?.string.orEmpty()

private fun Element.tellsLocation(): Boolean = isLocationName(tagName) || parseCoordinates(tagText) != null

/** Whether the first subtitles give a position, as those written by drones do. */
internal fun MkvTrack.subtitlesTellLocation(source: SeekableSource): Boolean =
    type == TrackType.SUBTITLE &&
        (0 until minOf(frames.count, SUBTITLES_TO_CHECK)).any { i ->
            val size = minOf(frames.sizes[i], MAX_SUBTITLE_SIZE)
            tellsLocation(ByteArray(size).also { source.read(frames.offsets[i], size).get(it) })
        }
