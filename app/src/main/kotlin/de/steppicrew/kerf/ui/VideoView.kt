// PlayerSurface and PresentationState are still @UnstableApi in Media3.
@file:OptIn(UnstableApi::class)

package de.steppicrew.kerf.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.media3.ui.compose.state.rememberPresentationState
import de.steppicrew.kerf.R
import de.steppicrew.kerf.player.cantShowPicture

/**
 * The video, letterboxed into whatever space [modifier] gives it. A TextureView, not a SurfaceView:
 * it is drawn in normal Compose order, so it can never cover the timeline and controls.
 * (Media3's ContentFrame took the whole screen height here and pushed the controls off-screen.)
 * [quarterTurns] turns it clockwise as the saved video will be.
 * If the phone can't play the video, a message says so instead of leaving the box black.
 */
@Composable
fun VideoView(
    player: Player,
    modifier: Modifier = Modifier,
    quarterTurns: Int = 0,
) {
    val presentation = rememberPresentationState(player)
    if (rememberIsPlaying(player)) KeepScreenOn()
    val size = presentation.videoSizeDp
    Box(modifier.clipToBounds().background(Color.Black), contentAlignment = Alignment.Center) {
        // The surface must exist before the size is known: the player only reports a size once it
        // has rendered a frame, which needs the surface. Until then it simply fills the box.
        val surfaceModifier =
            if (size != null && size.width > 0f && size.height > 0f) {
                val aspect = size.width / size.height
                Modifier.aspectRatio(if (quarterTurns % 2 == 0) aspect else 1 / aspect)
            } else {
                Modifier.fillMaxSize()
            }.turned(quarterTurns)
        PlayerSurface(player = player, surfaceType = SURFACE_TYPE_TEXTURE_VIEW, modifier = surfaceModifier)
        if (rememberCantShowPicture(player)) {
            Text(
                stringResource(R.string.preview_unplayable),
                modifier = Modifier.padding(horizontal = 24.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Turns the content clockwise; after an odd number of quarter turns, its width is this element's height. */
private fun Modifier.turned(quarterTurns: Int): Modifier =
    layout { measurable, constraints ->
        val sideways = quarterTurns % 2 != 0
        val inner =
            if (sideways) {
                Constraints(constraints.minHeight, constraints.maxHeight, constraints.minWidth, constraints.maxWidth)
            } else {
                constraints
            }
        val content = measurable.measure(inner)
        val width = if (sideways) content.height else content.width
        val height = if (sideways) content.width else content.height
        layout(width, height) {
            content.placeWithLayer((width - content.width) / 2, (height - content.height) / 2) { rotationZ = quarterTurns * QUARTER }
        }
    }

private const val QUARTER = 90f

/** Whether [player] is playing, updated as it starts and stops. */
@Composable
private fun rememberIsPlaying(player: Player): Boolean {
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return playing
}

/** Whether [player] can't show the current video's picture, updated as it loads videos and fails. */
@Composable
private fun rememberCantShowPicture(player: Player): Boolean {
    var cantShow by remember(player) { mutableStateOf(player.cantShowPicture()) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    cantShow = player.cantShowPicture()
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return cantShow
}
