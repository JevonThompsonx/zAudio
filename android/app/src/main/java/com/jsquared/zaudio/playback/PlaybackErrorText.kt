package com.jsquared.zaudio.playback

import androidx.media3.common.PlaybackException

/** What went wrong in words for a listener. Media3's own text ("Source error") says nothing useful. */
internal fun playbackErrorText(errorCode: Int): String = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    -> "The server cannot be reached. Check your connection, or play a downloaded book."
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server refused to send this audio file."
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The audio file is missing."
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "The audio file cannot be opened."
    in 2000..2999 -> "The audio could not be loaded."
    in 3000..4999 -> "This phone cannot play this audio file."
    else -> "Playback stopped because of a problem."
}
