package de.steppicrew.kerf.media

import android.content.Context
import android.net.Uri
import android.util.Log
import de.steppicrew.kerf.mkv.MkvFormatException
import de.steppicrew.kerf.mkv.MkvParser
import de.steppicrew.kerf.mkv.metadata
import de.steppicrew.kerf.mp4.FileChannelSource
import de.steppicrew.kerf.mp4.Mp4FormatException
import de.steppicrew.kerf.mp4.Mp4Parser
import de.steppicrew.kerf.mp4.VideoMetadata
import de.steppicrew.kerf.mp4.metadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException

/** Reads a video's recording date and location for the metadata panel, from the file's headers alone. */
object MetadataReader {
    /** Null if the file can't be read. */
    suspend fun read(
        context: Context,
        uri: Uri,
    ): VideoMetadata? =
        withContext(Dispatchers.IO) {
            try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException("Cannot open $uri")
                pfd.use {
                    FileChannelSource(FileInputStream(it.fileDescriptor).channel).use { source ->
                        if (MkvParser.isMatroska(source)) {
                            MkvParser.parse(source, MkvParser.Frames.NONE).metadata(source)
                        } else {
                            Mp4Parser.parse(source).metadata(source)
                        }
                    }
                }
            } catch (e: IOException) {
                unreadable(e)
            } catch (e: SecurityException) {
                unreadable(e)
            } catch (e: Mp4FormatException) {
                unreadable(e)
            } catch (e: MkvFormatException) {
                unreadable(e)
            }
        }

    private fun unreadable(e: Exception): VideoMetadata? {
        Log.w("Kerf", "Cannot read the metadata", e)
        return null
    }
}
