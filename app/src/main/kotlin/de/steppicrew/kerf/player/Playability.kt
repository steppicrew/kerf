// Tracks.isTypeSupported is still @UnstableApi in Media3.
@file:OptIn(UnstableApi::class)

package de.steppicrew.kerf.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** Errors where the file was read but this phone can't play it. Not those of a file that is gone. */
private val CANT_PLAY =
    setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    )

/**
 * Whether the player can't show the current video's picture. Kerf opens only files with a video
 * track, so that is also so if the player found none (a codec it doesn't know) or none this phone
 * decodes: it then plays the sound alone, without any error. Cutting needs no decoder and still works.
 */
fun Player.cantShowPicture(): Boolean {
    playerError?.let { return it.errorCode in CANT_PLAY }
    // The tracks are only known once prepared; a playlist's next item starts without any.
    val prepared = playbackState == Player.STATE_READY || !currentTracks.isEmpty
    return mediaItemCount > 0 && prepared && !currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
}
