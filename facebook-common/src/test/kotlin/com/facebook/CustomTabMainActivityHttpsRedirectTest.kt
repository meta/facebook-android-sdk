/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook

import android.content.Intent
import android.os.Bundle
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.facebook.internal.ServerProtocol
import com.facebook.login.LoginTargetApp
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

class CustomTabMainActivityHttpsRedirectTest : FacebookTestCase() {
  @Test
  fun `Facebook HTTPS OAuth callback opts the actual browser launch into external routing`() {
    val parameters = parameters("https://example.com/login/callback")
    val browser = launch(parameters)

    assertThat(browser.getBooleanExtra(EXTERNAL_HANDLER_EXTRA, false)).isTrue()
    assertThat(browser.`package`).isEqualTo(CHROME_PACKAGE)
    assertThat(browser.data!!.getQueryParameter(ServerProtocol.DIALOG_PARAM_REDIRECT_URI))
        .isEqualTo("https://example.com/login/callback")
    assertThat(browser.data!!.getQueryParameter(ServerProtocol.DIALOG_PARAM_STATE))
        .isEqualTo("test-state")
    assertThat(parameters.getString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI))
        .isEqualTo("https://example.com/login/callback")
  }

  @Test
  fun `custom scheme and intent URI callbacks keep the existing browser launch behavior`() {
    for (redirect in listOf("fbconnect://cct.example", "fb123://authorize", "intent://example")) {
      assertThat(launch(parameters(redirect)).hasExtra(EXTERNAL_HANDLER_EXTRA)).isFalse()
    }
  }

  @Test
  fun `missing empty and HTTP callbacks do not opt into external routing`() {
    for (redirect in listOf(null, "", "http://example.com/login/callback")) {
      assertThat(launch(parameters(redirect)).hasExtra(EXTERNAL_HANDLER_EXTRA)).isFalse()
    }
  }

  @Test
  fun `non OAuth dialogs do not opt into external routing`() {
    assertThat(
            launch(parameters("https://example.com/login/callback"), action = "share")
                .hasExtra(EXTERNAL_HANDLER_EXTRA))
        .isFalse()
  }

  @Test
  fun `Instagram HTTPS OAuth launch keeps its existing behavior`() {
    assertThat(
            launch(
                    parameters("https://example.com/login/callback"),
                    target = LoginTargetApp.INSTAGRAM)
                .hasExtra(EXTERNAL_HANDLER_EXTRA))
        .isFalse()
  }

  @Test
  fun `destroyed HTTPS and LVA wrappers cannot navigate from a later legacy broadcast`() {
    for (lva in listOf(false, true)) {
      val intent = Intent().apply {
        putExtra(CustomTabMainActivity.EXTRA_ACTION, "oauth")
        putExtra(CustomTabMainActivity.EXTRA_PARAMS, parameters("https://example.com/login/callback"))
        putExtra(CustomTabMainActivity.EXTRA_TARGET_APP, LoginTargetApp.FACEBOOK.toString())
        putExtra(CustomTabMainActivity.EXTRA_CHROME_PACKAGE, CHROME_PACKAGE)
        if (lva) putExtra(CustomTabMainActivity.EXTRA_ANDROID_LVA_STATE, "synthetic-lva-state")
      }
      val controller = Robolectric.buildActivity(CustomTabMainActivity::class.java, intent).create()
      val activity = controller.get()
      assertThat(shadowOf(activity).nextStartedActivity).isNotNull()
      controller.destroy()
      LocalBroadcastManager.getInstance(activity).sendBroadcastSync(
          Intent(CustomTabActivity.CUSTOM_TAB_REDIRECT_ACTION)
              .putExtra(CustomTabMainActivity.EXTRA_URL, "fbconnect://cct.example?state=unmarked"))
      assertThat(shadowOf(activity).nextStartedActivity).describedAs("destroyed wrapper, LVA=$lva").isNull()
    }
  }

  private fun parameters(redirect: String?): Bundle =
      Bundle().apply {
        putString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI, redirect)
        putString(ServerProtocol.DIALOG_PARAM_STATE, "test-state")
      }

  private fun launch(
      parameters: Bundle,
      action: String = "oauth",
      target: LoginTargetApp = LoginTargetApp.FACEBOOK
  ): Intent {
    val intent = Intent().apply {
      putExtra(CustomTabMainActivity.EXTRA_ACTION, action)
      putExtra(CustomTabMainActivity.EXTRA_PARAMS, parameters)
      putExtra(CustomTabMainActivity.EXTRA_TARGET_APP, target.toString())
      putExtra(CustomTabMainActivity.EXTRA_CHROME_PACKAGE, CHROME_PACKAGE)
    }
    val controller = Robolectric.buildActivity(CustomTabMainActivity::class.java, intent).create()
    val browser = shadowOf(controller.get()).nextStartedActivity
    controller.destroy()
    return browser
  }

  companion object {
    private const val EXTERNAL_HANDLER_EXTRA =
        "android.support.customtabs.extra.SEND_TO_EXTERNAL_HANDLER"
    private const val CHROME_PACKAGE = "com.android.chrome"
  }
}
