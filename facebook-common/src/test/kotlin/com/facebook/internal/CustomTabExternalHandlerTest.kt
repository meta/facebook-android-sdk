/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal

import android.app.Activity
import android.os.Bundle
import com.facebook.FacebookTestCase
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

class CustomTabExternalHandlerTest : FacebookTestCase() {
  @Test
  fun `existing two argument launch does not opt other callers into external routing`() {
    val activity = Robolectric.buildActivity(Activity::class.java).create().get()
    val parameters = Bundle().apply {
      putString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI, "https://example.com/callback")
    }

    assertThat(CustomTab("oauth", parameters).openCustomTab(activity, "com.android.chrome"))
        .isTrue()
    assertThat(shadowOf(activity).nextStartedActivity
            .hasExtra("android.support.customtabs.extra.SEND_TO_EXTERNAL_HANDLER"))
        .isFalse()
  }
}
