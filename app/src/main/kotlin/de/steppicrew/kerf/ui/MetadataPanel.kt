package de.steppicrew.kerf.ui

import android.app.Application
import android.net.Uri
import de.steppicrew.kerf.R
import de.steppicrew.kerf.entitlement
import de.steppicrew.kerf.media.MetadataReader
import de.steppicrew.kerf.mp4.MetadataChanges
import de.steppicrew.kerf.mp4.VideoMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The metadata panel of the editor whose [state] holds the changes made in it. */
class MetadataPanel(
    private val app: Application,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<EditorState>,
) {
    private val _original = MutableStateFlow<VideoMetadata?>(null)

    /** What the first video says about itself, set while the panel is open. */
    val original: StateFlow<VideoMetadata?> = _original.asStateFlow()

    /** Opens the panel once the file was read; a message says if that fails. */
    fun open() {
        val before = state.value as? EditorState.Ready ?: return
        scope.launch {
            val read =
                MetadataReader.read(
                    app,
                    Uri.parse(
                        before.sequence.parts
                            .first()
                            .uri,
                    ),
                )
            // Meanwhile the video may have been closed, or another appended.
            val ready = (state.value as? EditorState.Ready)?.takeIf { it.sequence === before.sequence } ?: return@launch
            _original.value = read
            if (read == null) state.value = ready.copy(message = R.string.error_unreadable)
        }
    }

    fun close() {
        _original.value = null
    }

    /** Sets what the saved video says differently; all but the location needs Kerf Pro. */
    fun change(changes: MetadataChanges) {
        val ready = state.value as? EditorState.Ready ?: return
        val onlyLocation = changes.copy(removeLocation = ready.changes.removeLocation) == ready.changes
        val allowed = onlyLocation || app.entitlement.allowsMetadataChanges
        state.value = if (allowed) ready.copy(changes = changes) else ready.copy(showPro = true)
    }
}
