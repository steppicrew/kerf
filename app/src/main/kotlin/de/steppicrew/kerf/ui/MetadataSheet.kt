package de.steppicrew.kerf.ui

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.steppicrew.kerf.R
import de.steppicrew.kerf.billing.ProLabel
import de.steppicrew.kerf.mp4.Coordinates
import de.steppicrew.kerf.mp4.MetadataChanges
import de.steppicrew.kerf.mp4.VideoMetadata
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * What the saved video says about itself: its rotation, recording date and location. Changes show at
 * once (the preview above turns) and are written when saving. Without Pro ([locked]), the rotation
 * and date are shown, but changing them opens the paywall; the location can always be removed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataSheet(
    original: VideoMetadata,
    changes: MetadataChanges,
    joined: Boolean,
    locked: Boolean,
    onShowPro: () -> Unit,
    onChange: (MetadataChanges) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The preview stays bright: it shows how the video is turned.
        scrimColor = Color.Transparent,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.metadata_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.metadata_hint), style = MaterialTheme.typography.bodyMedium)
            if (joined) Text(stringResource(R.string.metadata_joined), style = MaterialTheme.typography.bodyMedium)
            Heading(R.string.metadata_rotation, locked && original.canTurn)
            Rotation(original.canTurn, changes) { if (locked) onShowPro() else onChange(it) }
            Heading(R.string.metadata_date, locked)
            RecordingDate(original.recordedAt, changes, onShowPro.takeIf { locked }, onChange)
            Heading(R.string.metadata_location, locked = false)
            Location(original, changes, onChange)
            Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.ok)) }
        }
    }
}

@Composable
private fun Heading(
    @StringRes text: Int,
    locked: Boolean,
) = Row(
    Modifier.padding(top = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(stringResource(text), style = MaterialTheme.typography.labelLarge)
    if (locked) ProLabel()
}

@Composable
private fun Rotation(
    canTurn: Boolean,
    changes: MetadataChanges,
    onChange: (MetadataChanges) -> Unit,
) {
    if (!canTurn) {
        Text(stringResource(R.string.metadata_turn_unsupported), style = MaterialTheme.typography.bodyMedium)
        return
    }

    fun turn(by: Int) = onChange(changes.copy(quarterTurns = Math.floorMod(changes.quarterTurns + by, FULL_TURN)))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val turned = changes.quarterTurns * QUARTER_DEGREES
        Text(
            if (turned == 0) stringResource(R.string.metadata_unchanged) else stringResource(R.string.metadata_turned, turned),
            modifier = Modifier.weight(1f),
        )
        // The button that turns left stays on the left in right-to-left languages, too.
        Ltr {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onClick = { turn(-1) }) {
                    Icon(painterResource(R.drawable.ic_turn_left), stringResource(R.string.metadata_turn_left))
                }
                FilledTonalIconButton(onClick = { turn(1) }) {
                    Icon(painterResource(R.drawable.ic_turn_right), stringResource(R.string.metadata_turn_right))
                }
            }
        }
    }
}

private const val FULL_TURN = 4
private const val QUARTER_DEGREES = 90

private enum class Picker { DATE, TIME }

/** The date and the time in this phone's time zone, each a button that changes it, or does [onLocked]. */
@Composable
private fun RecordingDate(
    original: OffsetDateTime?,
    changes: MetadataChanges,
    onLocked: (() -> Unit)?,
    onChange: (MetadataChanges) -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val shown = (changes.recordedAt ?: original)?.atZoneSameInstant(zone)?.toLocalDateTime()
    var picker by remember { mutableStateOf<Picker?>(null) }

    fun set(date: LocalDateTime) {
        picker = null
        onChange(changes.copy(recordedAt = date.atZone(zone).toOffsetDateTime()))
    }

    fun open(wanted: Picker) {
        if (onLocked != null) onLocked() else picker = wanted
    }
    FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shown == null) {
            OutlinedButton(onClick = { open(Picker.DATE) }) { Text(stringResource(R.string.metadata_date_set)) }
        } else {
            OutlinedButton(onClick = { open(Picker.DATE) }) {
                Text(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(shown))
            }
            OutlinedButton(onClick = { open(Picker.TIME) }) {
                val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
                Text(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(shown))
            }
        }
        if (changes.recordedAt != null) {
            TextButton(onClick = { onChange(changes.copy(recordedAt = null)) }) { Text(stringResource(R.string.metadata_reset)) }
        }
    }
    when (picker) {
        Picker.DATE ->
            DateDialog(shown?.toLocalDate(), onDismiss = { picker = null }) { set(it.atTime(shown?.toLocalTime() ?: LocalTime.NOON)) }
        Picker.TIME ->
            TimeDialog(shown?.toLocalTime() ?: LocalTime.NOON, onDismiss = { picker = null }) { time ->
                shown?.let { set(it.toLocalDate().atTime(time)) }
            }
        null -> Unit
    }
}

/** MP4's date field ends in 2040. */
private val YEARS = 1970..2039

/** The picker counts days in UTC, whatever the phone's time zone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(
    date: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val start = date?.takeIf { it.year in YEARS }?.atStartOfDay(ZoneOffset.UTC)
    val state = rememberDatePickerState(initialSelectedDateMillis = start?.toInstant()?.toEpochMilli(), yearRange = YEARS)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
                },
                enabled = state.selectedDateMillis != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state, Modifier.verticalScroll(rememberScrollState()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    time: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(time.hour, time.minute, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimeInput(state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Location(
    original: VideoMetadata,
    changes: MetadataChanges,
    onChange: (MetadataChanges) -> Unit,
) {
    if (!original.hasLocation) {
        Text(stringResource(if (original.locationWithheld) R.string.metadata_location_withheld else R.string.metadata_location_none))
        return
    }
    Text(original.coordinates?.label() ?: stringResource(R.string.metadata_location_included))
    Row(
        Modifier.fillMaxWidth().toggleable(
            value = changes.removeLocation,
            role = Role.Switch,
        ) { onChange(changes.copy(removeLocation = it)) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.metadata_location_remove), Modifier.weight(1f))
        Switch(checked = changes.removeLocation, onCheckedChange = null)
    }
}

/** As map apps show and accept it, e.g. "48.1371, 11.5761", in every language: isolated, or right-to-left text swaps the two. */
private fun Coordinates.label(): String = String.format(Locale.ROOT, "\u2066%.4f, %.4f\u2069", latitude, longitude)
