/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.annotation.RestrictTo
import com.facebook.FacebookSdk

/** Manifest-owned App Link ingress, not a public login-completion API. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
class HttpsLoginRedirectActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    receive(intent, savedInstanceState == null)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    receive(intent, true)
  }

  private fun receive(incoming: Intent, fresh: Boolean) {
    val action = incoming.action
    val raw = incoming.dataString
    scrub(incoming)
    setIntent(Intent())
    // Do not initialize the SDK, request grants, or restore an attempt on a cold callback.
    val delivery = if (fresh && FacebookSdk.isInitialized()) {
      HttpsLoginAttempt.receive(action, raw, FacebookSdk.getApplicationId())
    } else null
    if (delivery != null) {
      val record = delivery.record
      val target = Intent().setComponent(record.host).setAction(HttpsLoginAttempt.ACTION)
          .putExtra(HttpsLoginAttempt.EXTRA_GENERATION, record.generation)
          .putExtra(HttpsLoginAttempt.EXTRA_VALUES, delivery.values)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      try {
        startActivity(target)
      } catch (_: RuntimeException) {
        HttpsLoginAttempt.clear(record.generation)
      }
    }
    finish()
  }

  companion object {
    /** Credential-bearing envelopes must not survive recreation or leak into another route. */
    internal fun scrub(intent: Intent) {
      intent.action = null
      intent.data = null
      intent.type = null
      intent.replaceExtras(null as Bundle?)
      intent.selector = null
      intent.categories?.toList()?.forEach { intent.removeCategory(it) }
      intent.setPackage(null)
      intent.component = null
      intent.sourceBounds = null
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) intent.clipData = null
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) intent.identifier = null
      intent.flags = 0
    }
  }
}
