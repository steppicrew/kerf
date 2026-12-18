package de.steppicrew.kerf.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.steppicrew.kerf.R
import de.steppicrew.kerf.billing.ProLabel

/**
 * Saving an edit that keeps several parts: one video of them all, or each part as a video of its
 * own. Without Pro ([locked]) the second shows a badge and opens the paywall.
 */
@Composable
fun SaveLayoutDialog(
    locked: Boolean,
    onShowPro: () -> Unit,
    onChoose: (separate: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_layout_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.save_layout_hint))
                OutlinedButton(onClick = { onChoose(false) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.save_layout_one))
                }
                OutlinedButton(onClick = { if (locked) onShowPro() else onChoose(true) }, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.save_layout_separate))
                        if (locked) ProLabel()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
