/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * CloudStream host compatibility surface for Mpv∞.
 */
package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/**
 * Android extension base class expected by CloudStream .cs3 packages.
 * BasePlugin itself is supplied by the official CloudStream library artifact.
 */
abstract class Plugin : BasePlugin() {
  @Throws(Throwable::class)
  open fun load(context: Context) {
    load()
  }

  var resources: Resources? = null
  var openSettings: ((context: Context) -> Unit)? = null
}
