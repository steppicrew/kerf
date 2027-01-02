package de.steppicrew.kerf.mp4

import java.nio.ByteBuffer
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** Walks the metadata boxes (`udta`, `meta` with its items, XMP) and edits the values in them. */
internal abstract class MetadataEdit {
    /** Any other box; null removes it. */
    abstract fun leaf(box: ByteArray): ByteArray?

    /** An `ilst` item, by its key or four-character name; null removes it. */
    abstract fun item(
        name: String,
        item: ByteArray,
    ): ByteArray?

    /** An XMP packet; null removes it. */
    abstract fun xmp(text: String): String?

    /** [box] edited: the same array if nothing changed, null if nothing is left of it. */
    fun edit(box: ByteArray): ByteArray? =
        when (box.type()) {
            "udta" -> box.editChildren(BOX_START, ::edit)
            "meta" -> meta(box)
            "XMP_" -> xmpBox(box, BOX_START)
            "uuid" -> if (box.isXmpUuid()) xmpBox(box, BOX_START + UUID_SIZE) else leaf(box)
            else -> leaf(box)
        }

    private fun meta(box: ByteArray): ByteArray? {
        // ISO files have version and flags before the children, QuickTime files don't.
        val from = if (box.size >= BOX_START * 2 && box.textAt(BOX_START + FOURCC_SIZE) == "hdlr") BOX_START else BOX_START + FOURCC_SIZE
        val children = box.children(from)?.first
        if (children == null || children.none { it.type() == "ilst" }) return leaf(box)
        val keys = children.firstOrNull { it.type() == "keys" }?.keys()
        return box.editChildren(from) { child ->
            if (child.type() == "ilst") child.editChildren(BOX_START) { item(itemName(it, keys), it) } else child
        }
    }

    private fun itemName(
        item: ByteArray,
        keys: List<String>?,
    ): String {
        // With a keys box, an item's type is the number of its key.
        val key = keys?.getOrNull(ByteBuffer.wrap(item).getInt(FOURCC_SIZE) - 1)
        val freeform = if (item.type() == "----") item.children(BOX_START)?.first?.firstOrNull { it.type() == "name" } else null
        return key ?: freeform?.drop(BOX_START + FOURCC_SIZE)?.toByteArray()?.text() ?: item.type()
    }

    private fun xmpBox(
        box: ByteArray,
        from: Int,
    ): ByteArray? {
        val text = String(box, from, box.size - from, Charsets.UTF_8)
        val edited = xmp(text) ?: return null
        return if (edited == text) box else rebuilt(box, from, listOf(edited.toByteArray()))
    }

    private fun ByteArray.editChildren(
        from: Int,
        edit: (ByteArray) -> ByteArray?,
    ): ByteArray? {
        val (children, tail) = children(from) ?: return leaf(this)
        val edited = children.mapNotNull(edit)
        val same = edited.size == children.size && edited.indices.all { edited[it] === children[it] }
        return when {
            same -> this
            edited.isEmpty() -> null
            else -> rebuilt(this, from, edited + tail)
        }
    }
}

/** Drops the boxes Android has blanked ([isBlanked]): they say nothing any more. */
internal class BlankRemoval : MetadataEdit() {
    override fun leaf(box: ByteArray): ByteArray? = box.takeUnless { it.isBlanked() }

    override fun item(
        name: String,
        item: ByteArray,
    ): ByteArray = item

    override fun xmp(text: String): String = text
}

/** Removes every value that tells where the video was recorded; [found] says whether there was one. */
internal class LocationRemoval : MetadataEdit() {
    var found = false
        private set
    var coordinates: Coordinates? = null
        private set

    /** Whether Android has blanked a location. */
    var withheld = false
        private set

    override fun leaf(box: ByteArray): ByteArray? =
        when {
            box.isBlanked() -> box.also { withheld = true }
            box.type() == "loci" -> remove(box.loci())
            box.type() == "©xyz" || tellsLocation(box) -> remove(parseCoordinates(box.text()))
            else -> box
        }

    override fun item(
        name: String,
        item: ByteArray,
    ): ByteArray? {
        val position = parseCoordinates(item.text())
        return if (isLocationName(name) || position != null) remove(position) else item
    }

    override fun xmp(text: String): String? {
        if (!XMP_LOCATION_NAME.containsMatchIn(text)) return text
        found = true
        val cleaned = text.replace(XMP_LOCATION_ATTRIBUTE, "").replace(XMP_LOCATION_ELEMENT, "")
        // A form not understood: rather no packet than one that still tells the place.
        return cleaned.takeUnless { XMP_LOCATION_NAME.containsMatchIn(it) }
    }

    private fun remove(position: Coordinates?): ByteArray? {
        found = true
        coordinates = coordinates ?: position
        return null
    }

    private companion object {
        const val NAME = """[\w-]+:\w*(?:gps|latitude|longitude|location|city|country|provincestate)\w*"""
        val XMP_LOCATION_NAME = Regex("""(?<=[\s</])$NAME""", RegexOption.IGNORE_CASE)
        val XMP_LOCATION_ATTRIBUTE = Regex("""\s$NAME\s*=\s*(?:"[^"]*"|'[^']*')""", RegexOption.IGNORE_CASE)
        val XMP_LOCATION_ELEMENT =
            Regex("""<($NAME)(?:\s[^>]*)?(?:/>|(?<!/)>.*?</\1\s*>)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    }
}

/** Sets every recording date to [date] (null: changes nothing); [found] is the original's, if it gives one in full. */
internal class DateChange(
    private val date: OffsetDateTime?,
) : MetadataEdit() {
    var found: OffsetDateTime? = null
        private set

    override fun leaf(box: ByteArray): ByteArray? {
        // QuickTime text: its length and language, two bytes each, then the text.
        val isDate = box.type() == "©day" && box.size >= BOX_START + FOURCC_SIZE
        if (isDate) found = found ?: parseDate(box.copyOfRange(BOX_START + FOURCC_SIZE, box.size).text())
        return if (isDate && date != null) dayBox(box, formatDate(date).toByteArray()) else box
    }

    private fun dayBox(
        box: ByteArray,
        text: ByteArray,
    ): ByteArray {
        val language = ByteBuffer.wrap(box).getShort(BOX_START + Short.SIZE_BYTES)
        val head = ByteBuffer.allocate(FOURCC_SIZE).putShort(text.size.toShort()).putShort(language)
        return rebuilt(box, BOX_START, listOf(head.array(), text))
    }

    override fun item(
        name: String,
        item: ByteArray,
    ): ByteArray? {
        val (values, tail) = item.takeIf { isDateName(name) }?.children(BOX_START) ?: return item
        val edited =
            values.map { value ->
                if (value.type() != "data" || value.size < DATA_HEADER) return@map value
                found = found ?: parseDate(value.copyOfRange(DATA_HEADER, value.size).text())
                if (date == null) value else rebuilt(value, DATA_HEADER, listOf(formatDate(date).toByteArray()))
            }
        return if (date == null) item else rebuilt(item, BOX_START, edited + tail)
    }

    override fun xmp(text: String): String {
        if (date == null) return text
        val value = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(date)
        return text
            .replace(XMP_DATE_ATTRIBUTE) { "${it.groupValues[1]}\"$value\"" }
            .replace(XMP_DATE_ELEMENT) { "${it.groupValues[1]}$value${it.groupValues[2]}" }
    }

    private companion object {
        /** An item's `data`: after the box header, the value's type and locale. */
        const val DATA_HEADER = BOX_START + 8
        const val NAME = """\w+:(?:CreateDate|CreationDate|DateCreated|DateTimeOriginal|DateTimeDigitized)"""
        val XMP_DATE_ATTRIBUTE = Regex("""(\s$NAME\s*=\s*)(?:"[^"]*"|'[^']*')""")
        val XMP_DATE_ELEMENT = Regex("""(<$NAME>)[^<]*(</)""")
    }
}
