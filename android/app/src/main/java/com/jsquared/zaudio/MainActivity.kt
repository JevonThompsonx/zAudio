package com.jsquared.zaudio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var container: AppContainer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) Diagnostics.log("Notifications", "permission denied")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = (application as ZAudioApplication).container

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // connect() builds a new controller on every call, so it runs once per activity.
        container.playerController.connect()
        handleDeepLink(intent.data)

        setContent {
            ZAudioApp(container)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent.data)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Supported links:
     * - `zaudio://oauth?code=...&state=...` finishes an OIDC sign-in.
     * - `zaudio://play?itemId=...&episodeId=...` starts playback (episodeId is optional).
     */
    private fun handleDeepLink(uri: Uri?) {
        if (uri == null || uri.scheme != "zaudio") return
        when (uri.host) {
            "oauth" -> scope.launch {
                container.authRepository.completeOidcCallback(uri.toString())
                    .onFailure { Diagnostics.log("OIDC", it.message ?: "callback failed") }
            }
            "play" -> {
                val itemId = uri.getQueryParameter("itemId") ?: return
                val episodeId = uri.getQueryParameter("episodeId")
                container.playerController.playItem(itemId, episodeId)
            }
        }
    }
}
