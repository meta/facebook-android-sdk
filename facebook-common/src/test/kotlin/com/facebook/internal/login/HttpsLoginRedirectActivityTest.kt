/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import android.app.Application
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import com.facebook.FacebookSdk
import com.facebook.FacebookTestCase
import java.util.concurrent.atomic.AtomicBoolean
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(application = Application::class, sdk = [29], shadows = [HttpsLoginProviderTestHelper::class])
class HttpsLoginRedirectActivityTest : FacebookTestCase() {
  private val callback = "https://example.com/callback"
  private val host = ComponentName("com.example", "com.example.LoginHost")
  private var oldInitialized = false
  private var oldAppId: Any? = null

  @Before
  fun setupSyntheticSdk() {
    HttpsLoginAttempt.resetForTests()
    val initialized = FacebookSdk::class.java.getDeclaredField("sdkInitialized")
        .apply { isAccessible = true }.get(null) as AtomicBoolean
    oldInitialized = initialized.getAndSet(true)
    val appId = FacebookSdk::class.java.getDeclaredField("applicationId").apply { isAccessible = true }
    oldAppId = appId.get(null)
    appId.set(null, "123")
  }

  @After
  fun restore() {
    HttpsLoginAttempt.resetForTests()
    FacebookSdk::class.java.getDeclaredField("applicationId").apply { isAccessible = true }.set(null, oldAppId)
    (FacebookSdk::class.java.getDeclaredField("sdkInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(oldInitialized)
  }

  private fun incoming(action: String = Intent.ACTION_VIEW, state: String = "state") =
      Intent(action, Uri.parse("$callback?state=$state&access_token=synthetic")).apply {
        putExtra("credential", "synthetic")
        addCategory("synthetic-category")
        identifier = "synthetic-identifier"
        clipData = ClipData.newPlainText("synthetic", "synthetic")
        selector = Intent().putExtra("credential", "synthetic")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }

  private fun assertScrubbed(intent: Intent) {
    assertThat(intent.action).isNull()
    assertThat(intent.data).isNull()
    assertThat(intent.extras).isNull()
    assertThat(intent.selector).isNull()
    assertThat(intent.categories).isNull()
    assertThat(intent.identifier).isNull()
    assertThat(intent.clipData).isNull()
    assertThat(intent.flags).isZero()
  }

  @Test
  fun `only a fresh matching callback navigates and ignored replay recreation envelopes are scrubbed`() {
    HttpsLoginAttempt.arm("logger", "123", callback, "state", host)
    val bad = incoming(state = "wrong")
    val receiver = Robolectric.buildActivity(HttpsLoginRedirectActivity::class.java, bad).create()
    assertScrubbed(bad)
    assertThat(shadowOf(receiver.get()).nextStartedActivity).isNull()
    val good = incoming()
    receiver.newIntent(good)
    assertScrubbed(good)
    val forward = shadowOf(receiver.get()).nextStartedActivity
    assertThat(forward.component).isEqualTo(host)
    assertThat(forward.getBundleExtra(HttpsLoginAttempt.EXTRA_VALUES)?.getString("access_token"))
        .isEqualTo("synthetic")
    val replay = incoming()
    receiver.newIntent(replay)
    assertScrubbed(replay)
    assertThat(shadowOf(receiver.get()).nextStartedActivity).isNull()
    val recreation = incoming()
    val recreated = Robolectric.buildActivity(HttpsLoginRedirectActivity::class.java, recreation)
        .create(android.os.Bundle())
    assertScrubbed(recreation)
    assertThat(shadowOf(recreated.get()).nextStartedActivity).isNull()
    receiver.destroy(); recreated.destroy()
  }

  @Test
  fun `cold SDK callback neither initializes SDK nor launches a host`() {
    (FacebookSdk::class.java.getDeclaredField("sdkInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(false)
    val incoming = incoming()
    val receiver = Robolectric.buildActivity(HttpsLoginRedirectActivity::class.java, incoming).create()
    assertScrubbed(incoming)
    assertThat(FacebookSdk.isInitialized()).isFalse()
    assertThat(shadowOf(receiver.get()).nextStartedActivity).isNull()
    receiver.destroy()
  }

}
