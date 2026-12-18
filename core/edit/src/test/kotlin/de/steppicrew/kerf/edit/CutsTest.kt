package de.steppicrew.kerf.edit

import org.junit.Assert.assertEquals
import org.junit.Test

private const val S = 1_000_000L

class CutsTest {
    /** 10 s, keyframes every 2 s. */
    private val clip = Source("a.mp4", 10 * S, Timestamps(longArrayOf(0, 2 * S, 4 * S, 6 * S, 8 * S)))
    private val edit = Edit.of(clip)

    private fun CutResult.segments() = (this as CutResult.Done).edit.segments

    private fun seg(
        start: Long,
        end: Long,
    ) = Segment("a.mp4", start, end)

    @Test
    fun `keep snaps the start back to a keyframe and keeps the end exact`() {
        assertEquals(listOf(seg(2 * S, 7 * S + 5)), edit.keep(clip, Selection(3 * S, 7 * S + 5)).segments())
    }

    @Test
    fun `selection ends may come in either order`() {
        assertEquals(listOf(seg(2 * S, 7 * S)), edit.keep(clip, Selection(7 * S, 3 * S)).segments())
    }

    @Test
    fun `remove keeps the start exact and snaps the end back to a keyframe`() {
        assertEquals(listOf(seg(0, 3 * S), seg(6 * S, 10 * S)), edit.remove(clip, Selection(3 * S, 7 * S)).segments())
    }

    @Test
    fun `remove up to the end of the video needs no keyframe`() {
        assertEquals(listOf(seg(0, 7 * S)), edit.remove(clip, Selection(7 * S, 10 * S)).segments())
    }

    @Test
    fun `remove without a keyframe inside the selection is refused`() {
        assertEquals(CutResult.NoKeyframe, edit.remove(clip, Selection(3 * S, 3 * S + 500_000)))
    }

    @Test
    fun `remove of everything is refused`() {
        assertEquals(CutResult.NothingLeft, edit.remove(clip, Selection(0, 10 * S)))
    }

    @Test
    fun `selection ends inside a removed gap are not snapped`() {
        val gap = edit.remove(clip, Selection(3 * S, 6 * S)).let { (it as CutResult.Done).edit } // [0,3) + [6,10)
        // Remove up to inside the gap: no keyframe needed, the next segment starts at its own.
        assertEquals(listOf(seg(0, 1 * S), seg(6 * S, 10 * S)), gap.remove(clip, Selection(1 * S, 5 * S)).segments())
    }

    @Test
    fun `selections that change nothing are reported`() {
        assertEquals(CutResult.Unchanged, edit.keep(clip, Selection(0, 10 * S)))
        val gap = edit.remove(clip, Selection(3 * S, 6 * S)).let { (it as CutResult.Done).edit }
        assertEquals(CutResult.Unchanged, gap.remove(clip, Selection(4 * S, 5 * S)))
        assertEquals(CutResult.Unchanged, gap.keep(clip, Selection(7 * S, 9 * S)))
    }

    private val Selection.range get() = startUs to endUs

    @Test
    fun `a second keep adds a clip instead of narrowing the first`() {
        val first = (edit.keep(clip, Selection(2 * S, 3 * S)) as CutResult.Done).edit
        assertEquals(listOf(seg(2 * S, 3 * S), seg(6 * S, 7 * S)), first.keep(clip, Selection(6 * S + 5, 7 * S)).segments())
        // Picked out of order, the clips still play in time order.
        assertEquals(listOf(seg(0, 1 * S), seg(2 * S, 3 * S)), first.keep(clip, Selection(0, 1 * S)).segments())
    }

    @Test
    fun `an added clip that touches a kept part joins it`() {
        val first = (edit.keep(clip, Selection(2 * S, 3 * S)) as CutResult.Done).edit
        // Starts inside the kept part: no keyframe needed, the part just grows.
        assertEquals(listOf(seg(2 * S, 5 * S)), first.keep(clip, Selection(2 * S + 5, 5 * S)).segments())
        assertEquals(listOf(seg(2 * S, 5 * S)), first.keep(clip, Selection(3 * S, 5 * S)).segments())
    }

    @Test
    fun `keep after remove brings removed footage back from a keyframe`() {
        val gap = (edit.remove(clip, Selection(3 * S, 8 * S)) as CutResult.Done).edit // [0,3) + [8,10)
        assertEquals(listOf(seg(0, 3 * S), seg(4 * S, 5 * S), seg(8 * S, 10 * S)), gap.keep(clip, Selection(5 * S - 1, 5 * S)).segments())
        assertEquals(4 * S, gap.keepStartUs(clip, Selection(5 * S - 1, 5 * S)))
    }

    @Test
    fun `a missing mark stops at the nearest cut`() {
        val cut = (edit.remove(clip, Selection(3 * S, 6 * S)) as CutResult.Done).edit // [0,3) + [6,10)
        assertEquals(6 * S to 8 * S, cut.selection(clip, null, 7 * S)?.range)
        assertEquals(1 * S to 3 * S, cut.selection(clip, 1 * S, null)?.range)
        // Nothing cut yet: the file's start and end, as before.
        assertEquals(0L to 8 * S, edit.selection(clip, null, 7 * S)?.range)
        assertEquals(1 * S to 10 * S, edit.selection(clip, 1 * S, null)?.range)
    }
}
