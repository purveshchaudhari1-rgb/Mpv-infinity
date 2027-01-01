/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 */
package app.infinity.mpvz.ui.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.URLUtil
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

private data class MobileBrowserSettings(
    val homePage: String = "https://www.google.com",
    val searchEngine: String = "Google",
    val blockAds: Boolean = true,
    val javaScript: Boolean = true,
    val cookies: Boolean = true,
    val desktopMode: Boolean = false,
    val zoom: Int = 100,
    val blockedHosts: List<String> = emptyList()
) {
    companion object {
        fun load(context: Context): MobileBrowserSettings {
            val p = context.getSharedPreferences("mobile_chromium_browser", Context.MODE_PRIVATE)
            return MobileBrowserSettings(
                p.getString("home", "https://www.google.com") ?: "https://www.google.com",
                p.getString("search", "Google") ?: "Google",
                p.getBoolean("ads", true), p.getBoolean("javascript", true),
                p.getBoolean("cookies", true), p.getBoolean("desktop", false),
                p.getInt("zoom", 100).coerceIn(50, 200),
                p.getStringSet("blocked_hosts", emptySet())?.toList()?.sorted().orEmpty()
            )
        }
    }
    fun save(context: Context) {
        context.getSharedPreferences("mobile_chromium_browser", Context.MODE_PRIVATE).edit()
            .putString("home", homePage).putString("search", searchEngine)
            .putBoolean("ads", blockAds).putBoolean("javascript", javaScript)
            .putBoolean("cookies", cookies).putBoolean("desktop", desktopMode)
            .putInt("zoom", zoom).putStringSet("blocked_hosts", blockedHosts.toSet()).apply()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebBrowserContent() {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(MobileBrowserSettings.load(context)) }
    var address by remember { mutableStateOf(prefs.homePage) }
    var currentUrl by remember { mutableStateOf(prefs.homePage) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var detectedVideo by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var incognito by remember { mutableStateOf(false) }
    var blockedHostInput by remember { mutableStateOf("") }

    fun syncHistory(view: WebView?) {
        canBack = view?.canGoBack() == true
        canForward = view?.canGoForward() == true
    }
    fun applySettings(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = prefs.javaScript
            domStorageEnabled = !incognito
            cacheMode = if (incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            saveFormData = !incognito
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            textZoom = prefs.zoom
            useWideViewPort = true
            loadWithOverviewMode = prefs.desktopMode
            userAgentString = if (prefs.desktopMode) {
                WebSettings.getDefaultUserAgent(context).replace("Mobile", "").replace("Android", "X11; Linux x86_64")
            } else WebSettings.getDefaultUserAgent(context)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        CookieManager.getInstance().setAcceptCookie(prefs.cookies && !incognito)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, prefs.cookies && !incognito)
        if (incognito) { view.clearCache(true); view.clearHistory(); view.clearFormData() }
        view.isVerticalScrollBarEnabled = true
        view.isHorizontalScrollBarEnabled = false
        view.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        view.isNestedScrollingEnabled = true
    }
    fun navigate(raw: String) {
        val q = raw.trim()
        if (q.isBlank()) return
        val target = when {
            q.startsWith("https://", true) || q.startsWith("http://", true) -> q
            q.contains(".") && !q.contains(" ") -> "https://$q"
            else -> {
                val encoded = Uri.encode(q)
                when (prefs.searchEngine) {
                    "DuckDuckGo" -> "https://duckduckgo.com/?q=$encoded"
                    "Bing" -> "https://www.bing.com/search?q=$encoded"
                    else -> "https://www.google.com/search?q=$encoded"
                }
            }
        }
        currentUrl = target; address = target; detectedVideo = null
        webView?.loadUrl(target)
    }

    BackHandler(enabled = canBack) {
        webView?.goBack()
        syncHistory(webView)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedTextField(address, { address = it }, Modifier.weight(1f), singleLine = true, label = { Text("Search or enter address") })
            Button(onClick = { navigate(address) }) { Text("Go") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(enabled = canBack, onClick = { webView?.goBack(); syncHistory(webView) }) { Text("‹ Back") }
            TextButton(enabled = canForward, onClick = { webView?.goForward(); syncHistory(webView) }) { Text("Forward ›") }
            TextButton(onClick = { webView?.reload() }) { Text("↻") }
            TextButton(onClick = { navigate(prefs.homePage) }) { Text("Home") }
            TextButton(onClick = { showSettings = true }) { Text("⚙") }
            TextButton(onClick = {
                incognito = !incognito
                if (incognito) { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() }
                webView?.let { applySettings(it); it.reload() }
            }) { Text(if (incognito) "Incognito ON" else "Incognito") }
        }
        if (progress in 1..99) Text("Loading $progress%")
        detectedVideo?.let {
            Button(onClick = {
                context.startActivity(Intent(context, app.infinity.mpvz.ui.player.PlayerActivity::class.java).apply {
                    action = Intent.ACTION_VIEW; setDataAndType(Uri.parse(it), "video/*")
                })
            }, modifier = Modifier.fillMaxWidth()) { Text("▶ Play detected video with MPV") }
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    applySettings(this)
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = false
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val host = request?.url?.host?.lowercase().orEmpty()
                            if (prefs.blockAds && isBlockedAdHost(host, prefs.blockedHosts)) {
                                return WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                            }
                            return super.shouldInterceptRequest(view, request)
                        }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (!url.isNullOrBlank()) { currentUrl = url; address = url }
                            syncHistory(view)
                            view?.evaluateJavascript("(function(){var v=document.querySelector('video');if(!v)return '';var u=v.currentSrc||v.src||'';return /^https?:/.test(u)?u:'';})()") { result ->
                                val candidate = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
                                detectedVideo = candidate?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                            }
                        }
                    }
                    setDownloadListener(DownloadListener { url, agent, disposition, mime, _ ->
                        runCatching {
                            val request = DownloadManager.Request(Uri.parse(url)).setMimeType(mime)
                                .addRequestHeader("User-Agent", agent)
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, URLUtil.guessFileName(url, disposition, mime))
                            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("Cookie", it) }
                            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                        }
                    })
                    loadUrl(currentUrl); webView = this
                }
            },
            update = { webView = it; applySettings(it) }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Browser settings") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(prefs.homePage, { prefs = prefs.copy(homePage = it) }, label = { Text("Homepage URL") }, singleLine = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Search: ${prefs.searchEngine}")
                        TextButton(onClick = { prefs = prefs.copy(searchEngine = when (prefs.searchEngine) { "Google" -> "DuckDuckGo"; "DuckDuckGo" -> "Bing"; else -> "Google" }) }) { Text("Change") }
                    }
                    SettingSwitch("Block common ads and trackers", prefs.blockAds) { prefs = prefs.copy(blockAds = it) }
                    Text("Custom blocked websites")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(blockedHostInput, { blockedHostInput = it }, Modifier.weight(1f), label = { Text("Domain (example.com)") }, singleLine = true)
                        TextButton(onClick = {
                            val host = blockedHostInput.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":").removePrefix("www.")
                            if (host.contains(".") && host.none { it.isWhitespace() }) {
                                prefs = prefs.copy(blockedHosts = (prefs.blockedHosts + host).distinct().sorted())
                                blockedHostInput = ""
                            }
                        }) { Text("Add") }
                    }
                    prefs.blockedHosts.forEach { host ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(host)
                            TextButton(onClick = { prefs = prefs.copy(blockedHosts = prefs.blockedHosts - host) }) { Text("Remove") }
                        }
                    }
                    SettingSwitch("Incognito mode (this session)", incognito) { enabled ->
                        incognito = enabled
                        if (enabled) { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() }
                        webView?.let { applySettings(it); it.reload() }
                    }
                    SettingSwitch("JavaScript", prefs.javaScript) { prefs = prefs.copy(javaScript = it) }
                    SettingSwitch("Accept cookies", prefs.cookies) { prefs = prefs.copy(cookies = it) }
                    SettingSwitch("Desktop site", prefs.desktopMode) { prefs = prefs.copy(desktopMode = it) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Zoom: ${prefs.zoom}%")
                        TextButton(onClick = { prefs = prefs.copy(zoom = if (prefs.zoom >= 200) 50 else prefs.zoom + 25) }) { Text("Change") }
                    }
                    Text("Ad blocking uses a starter domain list; it will not remove every ad.")
                }
            },
            confirmButton = {
                TextButton(onClick = { prefs.save(context); webView?.let { applySettings(it); it.reload() }; showSettings = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { prefs = MobileBrowserSettings.load(context); showSettings = false }) { Text("Cancel") } }
        )
    }
    DisposableEffect(Unit) {
        onDispose { webView?.apply { stopLoading(); destroy() }; webView = null }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f)); Switch(checked, onChange)
    }
}

private fun isBlockedAdHost(host: String, customHosts: List<String>): Boolean {
    val domains = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com", "adform.net", "taboola.com", "outbrain.com", "scorecardresearch.com", "zedo.com", "popads.net", "popcash.net", "adsterra.com")
    return (domains + customHosts).any { host == it || host.endsWith(".$it") }
}
