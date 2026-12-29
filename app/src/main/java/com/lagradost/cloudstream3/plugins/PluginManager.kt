/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Minimal CloudStream plugin host compatibility surface for extensions that inspect load state.
 */
package com.lagradost.cloudstream3.plugins

object PluginManager {
  @Volatile
  var currentlyLoading: String? = null
}
