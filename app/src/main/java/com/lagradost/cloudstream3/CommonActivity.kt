/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * CloudStream host compatibility surface for Mpv∞.
 */
package com.lagradost.cloudstream3

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import java.lang.ref.WeakReference

/** Small compatibility bridge for extensions that ask for the currently visible Activity. */
object CommonActivity {
  @Volatile private var activityRef: WeakReference<Activity>? = null
  var activity: Activity?
    get() = activityRef?.get()
    private set(value) { activityRef = value?.let(::WeakReference) }

  fun setActivityInstance(value: Activity?) {
    activity = value
  }

  fun showToast(message: Int) {
    val ctx = activity ?: CloudStreamApp.context ?: return
    showToast(runCatching { ctx.getString(message) }.getOrNull())
  }

  fun showToast(message: String?) {
    if (message.isNullOrBlank()) return
    val ctx: Context = activity ?: CloudStreamApp.context ?: return
    val app = ctx.applicationContext
    if (ctx is Activity) {
      ctx.runOnUiThread { Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show() }
    } else {
      Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
    }
  }

  tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
}
