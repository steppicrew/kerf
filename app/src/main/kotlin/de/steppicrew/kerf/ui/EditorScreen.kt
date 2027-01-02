// The player button states are still @UnstableApi in Media3.
@file:OptIn(UnstableApi::class)

package de.steppicrew.kerf.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import de.steppicrew.kerf.R
import de.steppicrew.kerf.billing.ProBadge
import de.steppicrew.kerf.billing.ProDialog
import de.steppicrew.kerf.billing.allowedChanges
import de.steppicrew.kerf.billing.proLocked
import de.steppicrew.kerf.edit.Segment
import de.steppicrew.kerf.edit.cutEdges
import de.steppicrew.kerf.edit.cutPointsUs
import de.steppicrew.kerf.edit.keepStartUs
import de.steppicrew.kerf.edit.locate
import de.steppicrew.kerf.edit.removeEndUs
import de.steppicrew.kerf.export.ExportState
import de.steppicrew.kerf.export.ExportViewModel

/**
 * What the picker offers. Android calls MKV video/x-matroska, but cloud and messenger apps report
 * other names, or none at all (octet-stream); a file that turns out to be no video gets a message.
 */
private val VIDEO_TYPES =
    arrayOf(
        "video/mp4",
        "video/quicktime",
        "video/x-matroska",
        "video/matroska",
        "video/mkv",
        "video/x-mkv",
        "application/x-matroska",
        "video/webm",
        "application/octet-stream",
    )

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    exportViewModel: ExportViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::open)
        }
    val openVideo = { picker.launch(VIDEO_TYPES) }
    val askNotifications = rememberNotificationRequest()
    // When an export really starts: not on Save, which may first open the track sheet and be cancelled.
    val exportState by exportViewModel.state.collectAsStateWithLifecycle()
    val exporting = exportState is ExportState.Running
    LaunchedEffect(exporting) { if (exporting) askNotifications() }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        when (val s = state) {
            EditorState.Empty -> StartScreen(openVideo) { viewModel.open(it.uri.toUri()) }
            EditorState.Loading -> CircularProgressIndicator()
            is EditorState.Failed -> {
                BackHandler(onBack = viewModel::close)
                FailedMessage(s.reason, openVideo)
            }
            is EditorState.Ready ->
                Editor(viewModel, s, openVideo) { exportViewModel.save(s.realEdit, s.sequence.pieces(s.edit), s.changes) }
        }
    }
    ExportDialogs(exportViewModel)
    val layout by exportViewModel.layout.collectAsStateWithLifecycle()
    layout?.let { pending ->
        SaveLayoutDialog(
            locked = proLocked(),
            onShowPro = { viewModel.showPro(true) },
            onChoose = exportViewModel::chooseLayout,
            onDismiss = exportViewModel::dismissLayout,
        )
    }
    val choosing by exportViewModel.choosing.collectAsStateWithLifecycle()
    choosing?.let { pending ->
        TrackSheet(
            choice = pending.choice,
            locked = proLocked(),
            onShowPro = { viewModel.showPro(true) },
            onSave = exportViewModel::choose,
            onDismiss = exportViewModel::dismissChoice,
        )
    }
}

/**
 * Asks once per export for the notification permission (Android 13+), which shows an export's
 * progress and result while Kerf is in the background. The export runs either way, and Android
 * itself stops asking after the user declined twice.
 */
@Composable
private fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun FailedMessage(
    reason: OpenError,
    onOpen: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val message =
            when (reason) {
                OpenError.UNSUPPORTED -> R.string.error_unsupported
                OpenError.UNREADABLE -> R.string.error_unreadable
                OpenError.NO_ACCESS -> R.string.error_no_access
            }
        Text(stringResource(message), modifier = Modifier.padding(horizontal = 24.dp))
        // Without access the same video is picked again, otherwise usually another one.
        val open = if (reason == OpenError.NO_ACCESS) R.string.open_video else R.string.open_other_video
        Button(onClick = onOpen) { Text(stringResource(open)) }
    }
}

@Composable
private fun Editor(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    onOpen: () -> Unit,
    onExport: () -> Unit,
) {
    val positionUs by viewModel.positionUs.collectAsStateWithLifecycle()
    val tourTargets = remember { TourTargets() }
    val tour by viewModel.tour.step.collectAsStateWithLifecycle()
    // Back closes the video, to the recent projects; from there it leaves the app. During the tour it ends the tour.
    BackHandler(onBack = viewModel::close)
    BackHandler(enabled = tour != null, onBack = viewModel.tour::end)

    TourHost(tourTargets) {
        Box(Modifier.fillMaxSize()) {
            EditorContent(viewModel, state, positionUs, onOpen, onExport)
            tour?.let { TourOverlay(tourTargets, it, onNext = viewModel.tour::next, onEnd = viewModel.tour::end) }
        }
    }
    val metadata by viewModel.metadata.original.collectAsStateWithLifecycle()
    metadata?.let { original ->
        MetadataSheet(
            original = original,
            changes = allowedChanges(state.changes),
            joined = state.sequence.parts.size > 1,
            locked = proLocked(),
            onShowPro = { viewModel.showPro(true) },
            onChange = viewModel.metadata::change,
            onDismiss = viewModel.metadata::close,
        )
    }
    if (state.showPro) ProDialog(onDismiss = { viewModel.showPro(false) })
}

/**
 * Everything below each other, which gives the timeline the full width; or, in a wide window too low for
 * that, such as a phone in landscape, in two halves:
 * the video between the top bar and the play buttons, and beside it the timeline and the cutting buttons.
 */
@Composable
private fun EditorContent(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    positionUs: Long,
    onOpen: () -> Unit,
    onExport: () -> Unit,
) {
    val turns = allowedChanges(state.changes).quarterTurns
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (isSideBySide(maxWidth, maxHeight)) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    TopBar(viewModel, state, onOpen, onExport)
                    VideoView(viewModel.preview.player, Modifier.weight(1f).fillMaxWidth(), turns)
                    PlayRow(viewModel, state, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                // Scrolls only where it doesn't fit, e.g. with very large text.
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { CutControls(viewModel, state, positionUs) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                TopBar(viewModel, state, onOpen, onExport)
                VideoView(viewModel.preview.player, Modifier.weight(1f).fillMaxWidth(), turns)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CutControls(viewModel, state, positionUs)
                    PlayRow(viewModel, state)
                }
            }
        }
    }
}

/** Whether a window of this size shows the editor (and the tour) in two halves. */
internal fun isSideBySide(
    width: Dp,
    height: Dp,
): Boolean = width >= MIN_SIDE_BY_SIDE_WIDTH.dp && height < MIN_STACKED_HEIGHT.dp && width > height

private const val MIN_SIDE_BY_SIDE_WIDTH = 560

/** The bar and the controls take about 420 dp; below this, the video would get less than 240. */
private const val MIN_STACKED_HEIGHT = 660

/** Edit or Result, opening and saving, and the menu. */
@Composable
private fun TopBar(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    onOpen: () -> Unit,
    onExport: () -> Unit,
) {
    val appendPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::append)
        }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeSwitch(state.mode, viewModel::setMode, Modifier.weight(1f).tourTarget(TourTarget.MODE))
        IconButton(onClick = onOpen) {
            Icon(painterResource(R.drawable.ic_open), stringResource(R.string.open_other_video))
        }
        FilledTonalIconButton(onClick = onExport, modifier = Modifier.tourTarget(TourTarget.SAVE)) {
            Icon(painterResource(R.drawable.ic_export), stringResource(R.string.export))
        }
        Box(Modifier.tourTarget(TourTarget.MENU)) {
            OverflowMenu(
                smartCut = state.sequence.smartCut,
                onShowPro = { viewModel.showPro(true) },
                onClose = viewModel::close,
                onAppend = { appendPicker.launch(VIDEO_TYPES) },
                onMetadata = viewModel.metadata::open,
                onSmartCut = viewModel::setSmartCut,
                onTour = viewModel.tour::start,
            )
        }
    }
}

/** The timeline and what cuts on it, one below the other. */
@Composable
private fun CutControls(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    positionUs: Long,
) {
    val editing = state.mode == ViewMode.EDIT
    val source = state.source
    val resultUs = state.edit.durationUs
    val keyframeTicks = remember(source) { source.keyframes.toLongArray() }
    Box(Modifier.tourTarget(TourTarget.TIMELINE)) { Ltr { EditorTimeline(viewModel, state, positionUs, keyframeTicks) } }
    Ltr { TimeRow(positionUs, if (editing) source.durationUs else resultUs, resultUs.takeIf { editing }) }
    if (editing) Box(Modifier.tourTarget(TourTarget.TOOL)) { ToolSwitch(state.tool, viewModel::setTool) }
    Ltr { EditActions(viewModel, state) }
    Hint(state)
}

@Composable
private fun PlayRow(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    modifier: Modifier = Modifier,
) = Box(modifier.tourTarget(TourTarget.STEPS)) { Ltr { Transport(viewModel, state) } }

/**
 * Time runs left to right on the timeline in every language, so what belongs to it does too: the
 * times under it, the in/out marks and the step buttons, whose arrows point along it. Text and
 * switches elsewhere follow the language (Arabic right to left).
 */
@Composable
internal fun Ltr(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

@Composable
private fun TimeRow(
    positionUs: Long,
    totalUs: Long,
    resultUs: Long?,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            stringResource(R.string.position, formatUs(positionUs), formatUs(totalUs)),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (resultUs != null) {
            Text(
                stringResource(R.string.result_duration, formatUs(resultUs)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Where Keep and Remove would cut, where that differs from the selection's marks. */
private fun snapsUs(state: EditorState.Ready): List<Long> {
    val selection = state.selection ?: return emptyList()
    val snaps = listOfNotNull(state.edit.keepStartUs(state.source, selection), state.edit.removeEndUs(state.source, selection))
    return snaps.filter { it != selection.startUs && it != selection.endUs }
}

/** The source with its keyframes and removed parts, or the result with its cuts. */
@Composable
private fun EditorTimeline(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
    positionUs: Long,
    keyframeTicks: LongArray,
) {
    val edit = state.edit
    val source = state.source
    val thumbnails by viewModel.thumbnails.collectAsStateWithLifecycle()
    val turns = allowedChanges(state.changes).quarterTurns
    if (state.mode == ViewMode.EDIT) {
        Timeline(
            durationUs = source.durationUs,
            ticksUs = keyframeTicks,
            keptSegments = edit.segments.filter { it.sourceUri == source.uri },
            selection = state.selection,
            marks = listOfNotNull(state.markInUs?.let { Mark.IN to it }, state.markOutUs?.let { Mark.OUT to it }).toMap(),
            positionUs = positionUs,
            onScrub = viewModel::scrubTo,
            tool = state.tool,
            selected = state.selected,
            onSelect = viewModel::selectRange,
            cuts = remember(edit, source) { edit.cutEdges(source) },
            snapsUs = snapsUs(state),
            boundariesUs = state.sequence.boundariesUs,
            onBorderSelect = viewModel::selectBorder,
            onBorderDrag = viewModel::dragBorder,
            thumbnails = thumbnails,
            quarterTurns = turns,
            onScrubEnd = viewModel::seekTo,
        )
    } else {
        Timeline(
            durationUs = edit.durationUs,
            ticksUs = edit.cutPointsUs(),
            keptSegments = listOf(Segment(source.uri, 0, edit.durationUs)),
            selection = null,
            marks = emptyMap(),
            positionUs = positionUs,
            onScrub = viewModel::scrubTo,
            onScrubEnd = viewModel::seekTo,
            thumbnails = thumbnails,
            quarterTurns = turns,
            // The result's time runs through its segments; each slot shows its source frame.
            sourceUsOf = { edit.locate(it.coerceIn(0, edit.durationUs - 1)).sourceUs },
        )
    }
}

@Composable
private fun ModeSwitch(
    mode: ViewMode,
    onSelect: (ViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = mapOf(ViewMode.EDIT to R.string.mode_edit, ViewMode.RESULT to R.string.mode_result)
    SingleChoiceSegmentedButtonRow(modifier) {
        ViewMode.entries.forEachIndexed { index, entry ->
            SegmentedButton(
                selected = mode == entry,
                onClick = { onSelect(entry) },
                shape = SegmentedButtonDefaults.itemShape(index, ViewMode.entries.size),
                // No checkmark: the fill shows the choice, and long labels ("Bearbeiten") need the room.
                icon = {},
            ) { SwitchLabel(labels.getValue(entry)) }
        }
    }
}

/**
 * Feedback for the last action, else what to do next with the current tool. Always two
 * lines high, so switching tools never moves the timeline under the finger.
 */
@Composable
private fun Hint(state: EditorState.Ready) {
    val message = state.message
    val hint =
        when {
            state.mode != ViewMode.EDIT -> null
            state.tool == Tool.PLAYHEAD && state.selection == null -> R.string.hint_playhead
            state.tool == Tool.PLAYHEAD ->
                if (state.edit.isWhole(state.source.uri)) R.string.hint_keep_first else R.string.hint_keep_more
            state.borders().isEmpty() -> R.string.hint_no_cut_points
            else -> R.string.hint_cut_points
        }
    Text(
        (message ?: hint)?.let { stringResource(it) }.orEmpty(),
        color = if (message != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        minLines = 2,
    )
}

/** A switch's label: shrinks rather than losing its last letters in a narrow window. */
@Composable
private fun SwitchLabel(
    @StringRes label: Int,
) = Text(
    stringResource(label),
    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
    maxLines = 1,
)

/** What a drag on the timeline and the step buttons move: the playhead, or the selected cut point. */
@Composable
private fun ToolSwitch(
    tool: Tool,
    onSelect: (Tool) -> Unit,
) {
    val labels = mapOf(Tool.PLAYHEAD to R.string.tool_playhead, Tool.CUT_POINTS to R.string.tool_cut_points)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Tool.entries.forEachIndexed { index, entry ->
            SegmentedButton(
                selected = tool == entry,
                onClick = { onSelect(entry) },
                shape = SegmentedButtonDefaults.itemShape(index, Tool.entries.size),
                icon = {},
            ) { SwitchLabel(labels.getValue(entry)) }
        }
    }
}

/** Start/End marks, selecting or deleting one, and Keep/Remove. Disabled in the result view: edits apply to the source. */
@Composable
private fun EditActions(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
) {
    val editing = state.mode == ViewMode.EDIT
    val canCut = editing && state.selection != null
    val markIn = { viewModel.mark(Mark.IN) }
    val markOut = { viewModel.mark(Mark.OUT) }
    Row(Modifier.fillMaxWidth()) {
        Labelled(R.string.label_mark_in, editing, markIn, Modifier.weight(1f).tourTarget(TourTarget.MARK_IN)) {
            MarkButton(isSet = state.markInUs != null, enabled = editing, onClick = markIn) {
                Icon(painterResource(R.drawable.ic_mark_in), stringResource(R.string.mark_in))
            }
        }
        Labelled(R.string.label_mark_out, editing, markOut, Modifier.weight(1f).tourTarget(TourTarget.MARK_OUT)) {
            MarkButton(isSet = state.markOutUs != null, enabled = editing, onClick = markOut) {
                Icon(painterResource(R.drawable.ic_mark_out), stringResource(R.string.mark_out))
            }
        }
        val hasMarks = editing && (state.markInUs != null || state.markOutUs != null)
        IconButton(
            onClick = viewModel::nextBorder,
            enabled = editing && state.borders().isNotEmpty(),
            modifier = Modifier.tourTarget(TourTarget.NEXT_MARK),
        ) {
            Icon(painterResource(R.drawable.ic_next_mark), stringResource(R.string.next_mark))
        }
        IconButton(onClick = viewModel::deleteBorder, enabled = hasMarks || (editing && state.selected != null)) {
            Icon(painterResource(R.drawable.ic_delete_mark), stringResource(R.string.delete_mark))
        }
        Labelled(R.string.label_keep, canCut, viewModel::keep, Modifier.weight(1f).tourTarget(TourTarget.KEEP)) {
            FilledTonalIconButton(onClick = viewModel::keep, enabled = canCut) {
                Icon(painterResource(R.drawable.ic_keep), stringResource(R.string.keep))
            }
        }
        Labelled(R.string.label_remove, canCut, viewModel::remove, Modifier.weight(1f).tourTarget(TourTarget.REMOVE)) {
            // Removing at the start or end is free; a part from the middle needs Pro.
            ProBadge {
                FilledTonalIconButton(onClick = viewModel::remove, enabled = canCut) {
                    Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.remove))
                }
            }
        }
    }
}

/**
 * An icon button with its name below, the word the tour and the hints use. A long name shrinks to fit.
 * The name takes taps too; screen readers skip it, as the icon already says what the button does.
 */
@Composable
private fun Labelled(
    @StringRes label: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    button: @Composable () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        button()
        Text(
            stringResource(label),
            Modifier.padding(horizontal = 2.dp).clearAndSetSemantics {}.clickable(enabled = enabled, onClick = onClick),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else DISABLED_ALPHA),
            letterSpacing = 0.sp,
            style = MaterialTheme.typography.labelMedium,
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize),
            maxLines = 1,
        )
    }
}

/** Material's opacity of disabled content. */
private const val DISABLED_ALPHA = 0.38f

@Composable
private fun Transport(
    viewModel: EditorViewModel,
    state: EditorState.Ready,
) {
    val playPause = rememberPlayPauseButtonState(viewModel.preview.player)
    val editing = state.mode == ViewMode.EDIT
    val previous = if (editing) R.string.previous_keyframe else R.string.previous_cut
    val next = if (editing) R.string.next_keyframe else R.string.next_cut

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = viewModel::undo, enabled = editing && state.history.canUndo) {
            Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo))
        }
        val previousKeyframe = rememberRepeatingClick { viewModel.step(-1) }
        FilledTonalIconButton(onClick = previousKeyframe.onClick, interactionSource = previousKeyframe.interactionSource) {
            Icon(painterResource(R.drawable.ic_previous_keyframe), stringResource(previous))
        }
        val previousFrame = rememberRepeatingClick { viewModel.stepFrame(-1) }
        IconButton(onClick = previousFrame.onClick, enabled = editing, interactionSource = previousFrame.interactionSource) {
            Icon(painterResource(R.drawable.ic_previous_frame), stringResource(R.string.previous_frame))
        }
        FilledIconButton(onClick = {
            if (!viewModel.preview.replayIfEnded()) playPause.onClick()
        }, enabled = playPause.isEnabled, modifier = Modifier.size(56.dp)) {
            if (playPause.showPlay) {
                Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play))
            } else {
                Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.pause))
            }
        }
        val nextFrame = rememberRepeatingClick { viewModel.stepFrame(1) }
        IconButton(onClick = nextFrame.onClick, enabled = editing, interactionSource = nextFrame.interactionSource) {
            Icon(painterResource(R.drawable.ic_next_frame), stringResource(R.string.next_frame))
        }
        val nextKeyframe = rememberRepeatingClick { viewModel.step(1) }
        FilledTonalIconButton(onClick = nextKeyframe.onClick, interactionSource = nextKeyframe.interactionSource) {
            Icon(painterResource(R.drawable.ic_next_keyframe), stringResource(next))
        }
        IconButton(onClick = viewModel::redo, enabled = editing && state.history.canRedo) {
            Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.redo))
        }
    }
}

/** In or Out: filled in the marks' colour once that mark is set, so it shows even when it is off screen. */
@Composable
private fun MarkButton(
    isSet: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val setLabel = stringResource(R.string.mark_is_set)
    val modifier = modifier.semantics { if (isSet) stateDescription = setLabel }
    if (isSet) {
        val colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        FilledTonalIconButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors) { icon() }
    } else {
        OutlinedIconButton(onClick = onClick, modifier = modifier, enabled = enabled) { icon() }
    }
}
