/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import android.content.Context
import android.content.pm.verify.domain.DomainVerificationManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo

/** Reads the app-wide user toggle, not domain verification or selected-host state. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
internal object HttpsLoginLinkHandling {
  fun isExplicitlyDisabled(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
    if (sdkInt < Build.VERSION_CODES.S) return false
    return try {
      Api31.isLinkHandlingAllowed(context) == false
    } catch (_: Exception) {
      false // Unknown system state does not introduce a new login rejection.
    }
  }

  @RequiresApi(Build.VERSION_CODES.S)
  private object Api31 {
    fun isLinkHandlingAllowed(context: Context): Boolean? =
        context.getSystemService(DomainVerificationManager::class.java)
            ?.getDomainVerificationUserState(context.packageName)?.isLinkHandlingAllowed
  }
}
