/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.content.pm.ResolveInfo
import androidx.browser.customtabs.CustomTabsService
import com.facebook.FacebookSdk.getApplicationContext
import com.facebook.internal.Validate.hasCustomTabRedirectActivity
import com.facebook.internal.login.HttpsLoginAttempt
import com.facebook.internal.login.HttpsLoginRedirectActivity
import com.facebook.internal.instrument.crashshield.AutoHandleExceptions

@AutoHandleExceptions
object CustomTabUtils {
  private val CHROME_PACKAGES = arrayOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev")

  @JvmStatic
  fun getDefaultRedirectURI(): String {
    return Validate.CUSTOM_TAB_REDIRECT_URI_PREFIX + getApplicationContext().packageName
  }

  @JvmStatic
  fun getValidRedirectURI(developerDefinedRedirectURI: String): String {
    if (hasHttpsLoginRedirectActivity(getApplicationContext(), developerDefinedRedirectURI)) {
      return developerDefinedRedirectURI
    }
    val hasDeveloperDefinedRedirect =
        hasCustomTabRedirectActivity(getApplicationContext(), developerDefinedRedirectURI)
    if (hasDeveloperDefinedRedirect) {
      return developerDefinedRedirectURI
    } else {
      val hasDefaultRedirect =
          hasCustomTabRedirectActivity(getApplicationContext(), getDefaultRedirectURI())
      if (hasDefaultRedirect) {
        return getDefaultRedirectURI()
      }
    }
    return ""
  }

  /** Declared SDK ingress only; this does not assert Android domain verification. */
  @JvmStatic
  fun hasHttpsLoginRedirectActivity(context: Context, redirectURI: String?): Boolean {
    if (!HttpsLoginAttempt.isHttps(redirectURI)) return false
    val receiver = Intent(Intent.ACTION_VIEW, Uri.parse(redirectURI))
        .addCategory(Intent.CATEGORY_DEFAULT)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)
    return context.packageManager.queryIntentActivities(receiver, PackageManager.MATCH_DEFAULT_ONLY).any {
      it.activityInfo?.name == HttpsLoginRedirectActivity::class.java.name &&
          it.activityInfo?.packageName == context.packageName && it.activityInfo?.exported == true
    }
  }

  @JvmStatic
  fun getChromePackage(): String? {
    val context = getApplicationContext()
    val serviceIntent = Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION)
    val resolveInfos: List<ResolveInfo>? =
        context.packageManager.queryIntentServices(serviceIntent, 0)
    if (resolveInfos != null) {
      val chromePackages: Set<String> = CHROME_PACKAGES.toHashSet()
      for (resolveInfo in resolveInfos) {
        val serviceInfo = resolveInfo.serviceInfo
        if (serviceInfo != null && chromePackages.contains(serviceInfo.packageName)) {
          return serviceInfo.packageName
        }
      }
    }
    return null
  }
}
