package de.steppicrew.kerf.export

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.steppicrew.kerf.edit.Edit
import de.steppicrew.kerf.entitlement
import de.steppicrew.kerf.exports
import de.steppicrew.kerf.mkv.MkvFormatException
import de.steppicrew.kerf.mp4.Mp4FormatException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** Saving [edit], which keeps several parts, waits for the user to choose one video or [pieces]. */
class ChoosingLayout(
    val edit: Edit,
    val pieces: List<Edit>,
)

/** Saving [pieces] waits for the user to choose which of [choice]'s tracks to keep. */
class ChoosingTracks(
    val pieces: List<Edit>,
    val choice: TrackChoice,
)

/** The screen's view of the process-wide [Exports]: an export keeps running when the screen goes. */
class ExportViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val exports = application.exports
    private val entitlement = application.entitlement
    val state: StateFlow<ExportState> = exports.state

    private val _layout = MutableStateFlow<ChoosingLayout?>(null)

    /** Set while Save asks whether the parts become one video or several. */
    val layout: StateFlow<ChoosingLayout?> = _layout.asStateFlow()

    private val _choosing = MutableStateFlow<ChoosingTracks?>(null)

    /** Set while the track sheet is open. */
    val choosing: StateFlow<ChoosingTracks?> = _choosing.asStateFlow()

    /**
     * Saves [edit]. With several [pieces] (its kept parts), it first asks whether they become one
     * video or one each ([layout]); with more than one audio track or any subtitles, which tracks to
     * keep ([choosing]); a plain video saves at once.
     */
    fun save(
        edit: Edit,
        pieces: List<Edit> = listOf(edit),
    ) {
        if (pieces.size > 1) _layout.value = ChoosingLayout(edit, pieces) else askTracks(edit, listOf(edit))
    }

    /** Saves the edit being chosen for as one video, or with [separate] each part as its own (Pro). */
    fun chooseLayout(separate: Boolean) {
        val choosing = _layout.value ?: return
        _layout.value = null
        askTracks(choosing.edit, if (separate && entitlement.allowsSeparateFiles) choosing.pieces else listOf(choosing.edit))
    }

    fun dismissLayout() {
        _layout.value = null
    }

    private fun askTracks(
        edit: Edit,
        pieces: List<Edit>,
    ) {
        viewModelScope.launch {
            val choice =
                try {
                    Exporter(getApplication()).streams(edit)
                } catch (e: IOException) {
                    unlisted(e)
                } catch (e: SecurityException) {
                    unlisted(e)
                } catch (e: Mp4FormatException) {
                    unlisted(e)
                } catch (e: MkvFormatException) {
                    unlisted(e)
                }
            if (choice?.worthAsking == true) _choosing.value = ChoosingTracks(pieces, choice) else export(pieces)
        }
    }

    /** Saves the edit being chosen for, without the tracks in [drop]. */
    fun choose(drop: Set<Int>) {
        val choosing = _choosing.value ?: return
        _choosing.value = null
        export(choosing.pieces, drop)
    }

    fun dismissChoice() {
        _choosing.value = null
    }

    /** Exports each of [pieces] without the first video's tracks in [drop]; without Pro, every track is kept. */
    fun export(
        pieces: List<Edit>,
        drop: Set<Int> = emptySet(),
    ) = exports.export(pieces, if (entitlement.allowsTrackSelection) drop else emptySet())

    fun cancel() = exports.cancel()

    fun dismiss() = exports.dismiss()

    /** The tracks could not be read: save without asking, and let the export report what is wrong. */
    private fun unlisted(e: Exception): TrackChoice? {
        Log.w("Kerf", "Cannot list tracks", e)
        return null
    }
}
