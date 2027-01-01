/*
 * Basic in-app web browser screen for MPV Infinity.
 * Web pages are rendered with Android WebView.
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
import androidx.compose.material3.MaterialTheme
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebBrowserContent() {
    val context = LocalContext.current
    var address by remember { mutableStateOf("https://www.google.com") }
    var currentUrl by remember { mutableStateOf(address) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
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

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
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
