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
import android.content.IntentFilter
import android.net.Uri
import android.os.PatternMatcher
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import com.facebook.FacebookSdk
import com.facebook.FacebookTestCase
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class CustomTabUtilsHttpsRedirectTest : FacebookTestCase() {
  private val appPackage = "com.thirdparty.example"
  private val callback = "https://login.example.com/facebook/callback"
  private val context: Context = mock()
  private val pm: PackageManager = mock()
  private val contextField = FacebookSdk::class.java.getDeclaredField("applicationContext")
      .apply { isAccessible = true }
  private var oldContext: Any? = null
  private val initialized = FacebookSdk::class.java.getDeclaredField("sdkInitialized")
      .apply { isAccessible = true }.get(null) as java.util.concurrent.atomic.AtomicBoolean
  private var oldInitialized = false
  private var ownedHttps = true
  private var legacy = false
  private var receiverPackage = appPackage
  private var receiverName = "com.facebook.internal.login.HttpsLoginRedirectActivity"
  private var receiverCategories = setOf(Intent.CATEGORY_DEFAULT, Intent.CATEGORY_BROWSABLE)
  private var receiverExported = true

  @Before
  fun installResolver() {
    oldContext = contextField.get(null)
    contextField.set(null, context)
    oldInitialized = initialized.getAndSet(true)
    whenever(context.packageName).thenReturn(appPackage)
    whenever(context.packageManager).thenReturn(pm)
    whenever(pm.queryIntentActivities(any<Intent>(), any<Int>())).thenAnswer { invocation ->
      val intent = invocation.getArgument<Intent>(0)
      val flags = invocation.getArgument<Int>(1)
      val filter = IntentFilter(Intent.ACTION_VIEW).apply {
        receiverCategories.forEach { addCategory(it) }
        addDataScheme("https")
        addDataAuthority("login.example.com", null)
        addDataPath("/facebook/callback", PatternMatcher.PATTERN_LITERAL)
      }
      val matchesHttps = filter.match(intent.action, intent.type, intent.scheme,
          intent.data, intent.categories, "test") >= 0 &&
          (flags and PackageManager.MATCH_DEFAULT_ONLY == 0 ||
              filter.hasCategory(Intent.CATEGORY_DEFAULT))
      when {
        ownedHttps && matchesHttps -> listOf(receiver(receiverName, receiverPackage))
        legacy && intent.dataString == "fbconnect://cct.$appPackage" ->
            listOf(receiver("com.facebook.CustomTabActivity", appPackage))
        else -> emptyList<ResolveInfo>()
      }
    }
  }

  @After
  fun restoreContext() {
    contextField.set(null, oldContext)
    initialized.set(oldInitialized)
  }

  @Test
  fun `HTTPS selects the app SDK receiver without any legacy custom-scheme receiver`() {
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEqualTo(callback)
  }

  @Test
  fun `HTTPS receiver without DEFAULT does not qualify for browser return`() {
    receiverCategories = setOf(Intent.CATEGORY_BROWSABLE)
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEmpty()
  }

  @Test
  fun `HTTPS receiver without BROWSABLE does not qualify for browser return`() {
    receiverCategories = setOf(Intent.CATEGORY_DEFAULT)
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEmpty()
  }

  @Test
  fun `incomplete or private HTTPS receiver leaves legacy eligibility unchanged`() {
    legacy = true
    receiverCategories = setOf(Intent.CATEGORY_DEFAULT)
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEqualTo("fbconnect://cct.$appPackage")
    receiverCategories = setOf(Intent.CATEGORY_DEFAULT, Intent.CATEGORY_BROWSABLE)
    receiverExported = false
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEqualTo("fbconnect://cct.$appPackage")
  }

  @Test
  fun `another app or a different activity does not qualify as the SDK HTTPS receiver`() {
    receiverPackage = "com.other.app"
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEmpty()
    receiverPackage = appPackage
    receiverName = "com.thirdparty.example.MainActivity"
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEmpty()
  }

  @Test
  fun `an unregistered HTTPS path does not qualify without a compatible legacy route`() {
    assertThat(CustomTabUtils.getValidRedirectURI("https://login.example.com/other")).isEmpty()
  }

  @Test
  fun `legacy custom-scheme selection still requires its existing receiver`() {
    ownedHttps = false
    assertThat(CustomTabUtils.getValidRedirectURI("fb123://authorize/")).isEmpty()
    legacy = true
    assertThat(CustomTabUtils.getValidRedirectURI("fb123://authorize/"))
        .isEqualTo("fbconnect://cct.$appPackage")
  }

  @Test
  fun `nonparticipating apps keep the existing legacy fallback instead of arming HTTPS`() {
    ownedHttps = false
    legacy = true
    assertThat(CustomTabUtils.getValidRedirectURI(callback)).isEqualTo("fbconnect://cct.$appPackage")
  }

  private fun receiver(name: String, pkg: String): ResolveInfo = ResolveInfo().apply {
    activityInfo = ActivityInfo().apply {
      this.name = name
      packageName = pkg
      exported = name == "com.facebook.CustomTabActivity" || receiverExported
    }
  }
}
