package de.steppicrew.kerf.mp4

import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** A position as ISO 6709 writes it, e.g. +48.1371+011.5761/, in the forms with a decimal point. */
private val ISO_6709 = Regex("""([+-]\d{2}(?:\d{2}){0,2}\.\d+)([+-]\d{3}(?:\d{2}){0,2}\.\d+)""")
private val GPS_TEXT = Regex("""gps[\s_:(=l59u]|latitude|longitude""", RegexOption.IGNORE_CASE)
private val LOCATION_NAME = Regex("""location|gps|latitude|longitude|©xyz""", RegexOption.IGNORE_CASE)

/** Whether free text or an unknown box gives a position. */
fun tellsLocation(bytes: ByteArray): Boolean = bytes.text().let { ISO_6709.containsMatchIn(it) || GPS_TEXT.containsMatchIn(it) }

/** Whether a value of this [name] is about the place of recording. */
fun isLocationName(name: String): Boolean = LOCATION_NAME.containsMatchIn(name)

/** The position in an ISO 6709 [text] of plain degrees; null for other forms. */
fun parseCoordinates(text: String): Coordinates? {
    val (latitude, longitude) = ISO_6709.find(text)?.destructured ?: return null
    val inDegrees = latitude.substringBefore('.').length == DEGREES_LATITUDE && longitude.substringBefore('.').length == DEGREES_LONGITUDE
    return if (inDegrees) Coordinates(latitude.toDouble(), longitude.toDouble()) else null
}

// Sign and digits before the decimal point.
private const val DEGREES_LATITUDE = 3
private const val DEGREES_LONGITUDE = 4

private val DATE_NAME = Regex("""(.*\.)?creation_?(date|time)|date(_recorded)?|©day""", RegexOption.IGNORE_CASE)
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxx")
private val DATE_FORMATS =
    listOf(
        "yyyy-MM-dd'T'HH:mm:ss[.SSSSSS][.SSS][XXX][XX][X]",
        "yyyy-MM-dd HH:mm:ss[XXX][XX][X]",
    ).map(DateTimeFormatter::ofPattern)

/** Whether a value of this [name] is the date of recording. */
fun isDateName(name: String): Boolean = DATE_NAME.matches(name)

/** [date] as metadata values write it, e.g. 2026-05-04T12:34:56+0200. */
fun formatDate(date: OffsetDateTime): String = DATE_FORMAT.format(date)

/** A full date, time and offset as metadata values write them, or null for anything less. */
fun parseDate(text: String): OffsetDateTime? =
    DATE_FORMATS.firstNotNullOfOrNull { format ->
        try {
            OffsetDateTime.parse(text.trim(), format)
        } catch (_: DateTimeParseException) {
            null
        }
    }
