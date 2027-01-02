package com.jsquared.zaudio.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jsquared.zaudio.ZAudioApplication

/**
 * Play, pause and back from the widget. When the app was killed, the player first restores the
 * last book and then does the action, so the book starts through the playback service.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? ZAudioApplication ?: return
        val pending = goAsync()
        // Android may stop the process once the broadcast is finished, so finish it after the action.
        app.container.playerController.afterRestore {
            try {
                when (action) {
                    ACTION_PLAY_PAUSE -> playPause()
                    ACTION_SKIP_BACK -> skipBack()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.jsquared.zaudio.widget.PLAY_PAUSE"
        const val ACTION_SKIP_BACK = "com.jsquared.zaudio.widget.SKIP_BACK"
    }
}
