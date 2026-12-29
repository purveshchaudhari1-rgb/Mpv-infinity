/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * CloudStream host compatibility surface for Mpv∞.
 */
package com.lagradost.cloudstream3

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.lang.ref.WeakReference

/**
 * Minimal Android host surface required by common CloudStream extensions.
 * The full CloudStream application UI is intentionally not embedded.
 */
class CloudStreamApp {
  companion object {
    @Volatile private var contextRef: WeakReference<Context>? = null
    val context: Context? get() = contextRef?.get()

    fun init(context: Context) {
      val appContext = context.applicationContext
      contextRef = WeakReference(appContext)
      com.lagradost.api.setContext(appContext)
    }

    fun openBrowser(url: String) {
      val ctx = context ?: return
      runCatching {
        ctx.startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      }
    }
  }
}

/** Legacy name retained for older extensions. */
class AcraApplication {
  companion object {
    val context: Context? get() = CloudStreamApp.context
    fun openBrowser(url: String) = CloudStreamApp.openBrowser(url)
  }
}
