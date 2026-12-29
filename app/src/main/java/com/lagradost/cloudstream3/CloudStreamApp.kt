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

    private fun preferences() =
      context?.getSharedPreferences("cloudstream_extension_preferences", Context.MODE_PRIVATE)

    fun <T> setKey(path: String, value: T) {
      val editor = preferences()?.edit() ?: return
      when (value) {
        is String -> editor.putString(path, value)
        is Boolean -> editor.putBoolean(path, value)
        is Int -> editor.putInt(path, value)
        is Long -> editor.putLong(path, value)
        is Float -> editor.putFloat(path, value)
        else -> editor.putString(path, value?.toString())
      }.apply()
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> getKey(path: String, defaultValue: T? = null): T? {
      val raw = preferences()?.all?.get(path) ?: return defaultValue
      val value: Any? = when (defaultValue) {
        is String -> raw as? String
        is Boolean -> raw as? Boolean
        is Int -> raw as? Int
        is Long -> raw as? Long
        is Float -> raw as? Float
        else -> raw
      }
      return (value as? T) ?: defaultValue
    }

    fun removeKey(path: String) { preferences()?.edit()?.remove(path)?.apply() }
    fun removeKey(folder: String, path: String) = removeKey("$folder/$path")
    fun removeKeys(folder: String): Int {
      val prefs = preferences() ?: return 0
      val keys = prefs.all.keys.filter { it.startsWith("$folder/") }
      prefs.edit().also { editor -> keys.forEach { key -> editor.remove(key) } }.apply()
      return keys.size
    }
    fun getKeys(folder: String): List<String> =
      preferences()?.all?.keys?.filter { it.startsWith("$folder/") }?.map { it.removePrefix("$folder/") }.orEmpty()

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
    fun <T> setKey(path: String, value: T) = CloudStreamApp.setKey(path, value)
    fun <T> getKey(path: String, defaultValue: T? = null): T? = CloudStreamApp.getKey(path, defaultValue)
    fun removeKey(path: String) = CloudStreamApp.removeKey(path)
    fun removeKey(folder: String, path: String) = CloudStreamApp.removeKey(folder, path)
    fun removeKeys(folder: String): Int = CloudStreamApp.removeKeys(folder)
    fun getKeys(folder: String): List<String> = CloudStreamApp.getKeys(folder)
  }
}
