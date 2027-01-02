package com.agam.pixelhub.university

import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.agam.pixelhub.container
import com.agam.pixelhub.ui.BackButton
import com.agam.pixelhub.ui.Gutter
import com.agam.pixelhub.ui.theme.Hub
import com.agam.pixelhub.ui.theme.HubType
import com.agam.pixelhub.ui.theme.PixelHubTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Amizone's own login page on screen. PixelHub fills in the saved login, the user taps "Login", then
 * PixelHub reads both parts and closes. Closing it earlier stops the refresh. Left in the
 * background it stays as it is until the next refresh is due, which takes its place and closes it.
 */
class AmizoneLoginActivity : ComponentActivity() {
    private var page by mutableStateOf<WebView?>(null)
    private var status by mutableStateOf("Opening Amizone…")
    private var visit: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixelHubTheme {
                LoginPage(page, status, onBack = { finish() })
            }
        }
        visit = lifecycleScope.launch {
            val result = container.university.logInOnScreen(
                this@AmizoneLoginActivity,
                show = { page = it },
                status = { status = it },
            )
            if (result != null) Toast.makeText(applicationContext, result, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        // onDestroy, which also cancels it, can come seconds after the screen is gone.
        if (isFinishing) visit?.cancel()
    }
}

@Composable
private fun LoginPage(page: WebView?, status: String, onBack: () -> Unit) {
    val c = Hub.colors
    // safeDrawing includes the keyboard, so the page shrinks above it.
    Column(Modifier.fillMaxSize().background(c.ground).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Amizone login", style = HubType.section, color = c.ink, maxLines = 1)
                Text(
                    status,
                    style = HubType.small,
                    color = c.inkMuted,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (page != null) {
            key(page) {
                AndroidView(
                    factory = {
                        page.apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}
