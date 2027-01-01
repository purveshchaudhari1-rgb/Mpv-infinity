/*
 * Basic in-app browser for MPV Infinity.
 * Pages use Android System WebView (the Chromium-based Android web engine).
 */

package app.infinity.mpvz.ui.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import org.json.JSONTokener

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebBrowserContent() {
    val context = LocalContext.current
    var address by remember { mutableStateOf("https://www.google.com") }
    var currentUrl by remember { mutableStateOf(address) }
    var detectedVideoUrl by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun playDetectedVideo() {
        val videoUrl = detectedVideoUrl ?: return
        runCatching {
            context.startActivity(
                Intent(context, app.infinity.mpvz.ui.player.PlayerActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse(videoUrl)
                    type = "video/*"
                }
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Website address") }
            )
            Button(onClick = {
                val value = address.trim()
                val url = if (value.startsWith("http://") || value.startsWith("https://")) {
                    value
                } else if (value.contains(".") && !value.contains(" ")) {
                    "https://$value"
                } else {
                    "https://www.google.com/search?q=${Uri.encode(value)}"
                }
                currentUrl = url
                detectedVideoUrl = null
                webView?.loadUrl(url)
            }) {
                Text("Go")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) {
                Text("Back")
            }
            Button(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) {
                Text("Forward")
            }
            Button(onClick = { webView?.reload() }) {
                Text("Reload")
            }
        }

        detectedVideoUrl?.let {
            Button(onClick = { playDetectedVideo() }, modifier = Modifier.fillMaxWidth()) {
                Text("▶  Play detected video with MPV")
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (!url.isNullOrBlank()) {
                                currentUrl = url
                                address = url
                            }
                            // Detect ordinary HTML5 video URLs. DRM/blob-only streams may
                            // not be directly playable outside the page and are not offered.
                            view?.evaluateJavascript(
                                """(function(){var v=document.querySelector('video');if(!v)return '';var u=v.currentSrc||v.src||'';return (u.startsWith('http://')||u.startsWith('https://'))?u:'';})()"""
                            ) { result ->
                                val candidate = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
                                detectedVideoUrl = candidate?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                            }
                        }
                    }
                    loadUrl(currentUrl)
                    webView = this
                }
            },
            update = { view -> webView = view }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }
}
