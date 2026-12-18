package de.steppicrew.kerf.edit

/** A user selection in source time; the ends may be given in either order. */
class Selection(
    a: Long,
    b: Long,
) {
    val startUs: Long = minOf(a, b)
    val endUs: Long = maxOf(a, b)
}

sealed interface CutResult {
    data class Done(
        val edit: Edit,
    ) : CutResult

    /** The selection covers only parts that are already removed (Remove) or kept as is (Keep). */
    data object Unchanged : CutResult

    /** Remove: no keyframe inside the selection where the remaining video could resume. */
    data object NoKeyframe : CutResult

    /** Keep: the selection lies entirely in removed parts. Remove: nothing would be left. */
    data object NothingLeft : CutResult
}

/*
 * Selections are snapped so that Kerf never cuts away anything outside the selection; where a cut
 * must move to a keyframe, it keeps a little more instead. A selection end inside an already
 * removed gap needs no snapping: the next segment already starts at a keyframe.
 */

/**
 * Keep: on a video not cut yet, keeps only [selection]; once something is cut, adds [selection] to
 * what is kept, so clips can be picked one after another. The start moves back to the keyframe at
 * or before it.
 */
fun Edit.keep(
    source: Source,
    selection: Selection,
): CutResult {
    val from = keepStartUs(source, selection)
    return if (isWhole(source.uri)) {
        result(keepRange(source.uri, from, selection.endUs))
    } else {
        result(addRange(source.uri, from, selection.endUs))
    }
}

/** Removes [selection] from [source]. Its end moves back to the keyframe at or before it. */
fun Edit.remove(
    source: Source,
    selection: Selection,
): CutResult {
    val to = removeEndUs(source, selection)
    return when {
        to == null -> CutResult.NoKeyframe
        segments.all { it.sourceUri == source.uri && it.startUs >= selection.startUs && it.endUs <= to } ->
            CutResult.NothingLeft
        else -> result(removeRange(source.uri, selection.startUs, to))
    }
}

/**
 * Where Keep starts for [selection]: at the keyframe at or before its start. Once something is cut,
 * a start inside a kept segment stays (that segment is extended), as does one at a kept segment's end.
 */
fun Edit.keepStartUs(
    source: Source,
    selection: Selection,
): Long {
    val keyframe = source.starts.floor(selection.startUs) ?: source.starts.first
    if (isWhole(source.uri)) return keyframe
    val joins = segments.any { it.sourceUri == source.uri && selection.startUs >= it.startUs && selection.startUs <= it.endUs }
    return if (joins) selection.startUs else keyframe
}

/**
 * The selection the In/Out marks describe ([Source.selection]), except that a missing mark stops at
 * the nearest cut instead of the file's start or end: with parts already cut, setting only Out
 * selects back to the last cut before it, not across everything cut so far.
 */
fun Edit.selection(
    source: Source,
    markInUs: Long?,
    markOutUs: Long?,
): Selection? {
    val marks = source.selection(markInUs, markOutUs) ?: return null
    val cuts =
        segments
            .filter { it.sourceUri == source.uri }
            .flatMap { listOf(it.startUs, it.endUs) }
            .filter { it > 0 && it < source.durationUs }
    return when {
        markInUs != null && markOutUs != null -> marks
        markInUs == null ->
            Selection(cuts.filter { it < (markOutUs ?: marks.endUs) }.maxOrNull() ?: marks.startUs, marks.endUs)
        else ->
            Selection(marks.startUs, cuts.filter { it > markInUs }.minOrNull() ?: marks.endUs)
    }
}

/**
 * Where the video resumes after Remove: at the keyframe at or before the selection's end, unless
 * that lies in a removed part; null if there is no keyframe inside the selection.
 */
fun Edit.removeEndUs(
    source: Source,
    selection: Selection,
): Long? =
    if (segmentAt(source.uri, selection.endUs) == null) {
        selection.endUs
    } else {
        source.starts.floor(selection.endUs)?.takeIf { it > selection.startUs }
    }

/** The segment of [sourceUri] that contains [us], or `null` if [us] lies in a removed part. */
fun Edit.segmentAt(
    sourceUri: String,
    us: Long,
): Segment? = segments.firstOrNull { it.sourceUri == sourceUri && us >= it.startUs && us < it.endUs }

private fun Edit.result(after: Edit): CutResult = if (after === this) CutResult.Unchanged else CutResult.Done(after)
