/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import com.facebook.FacebookTestCase
import java.net.URLEncoder
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

@Config(application = Application::class, shadows = [HttpsLoginProviderTestHelper::class])
class HttpsLoginAttemptTest : FacebookTestCase() {
  private val callback = "https://example.com/login/callback"
  private val state = "{\"0_auth_logger_id\":\"logger\",\"7_challenge\":\"fresh challenge\"}"
  private val host = ComponentName("com.example", "com.example.LoginHost")
  private var now = 10L

  @Before
  fun reset() {
    HttpsLoginAttempt.resetForTests()
    HttpsLoginAttempt.elapsedTime = { now }
  }

  @After
  fun restore() { HttpsLoginAttempt.resetForTests() }

  private fun arm(state: String = this.state) =
      checkNotNull(HttpsLoginAttempt.arm("logger", "123", callback, state, host))

  private fun result(base: String = callback, separator: String = "?") =
      base + separator + "state=" + URLEncoder.encode(state, "UTF-8") + "&access_token=synthetic"

  @Test
  fun `query and fragment results retain credentials only in the transient delivery`() {
    for (separator in listOf("?", "#")) {
      val generation = arm()
      val delivery = checkNotNull(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(separator = separator), "123"))
      assertThat(delivery.values.getString("access_token")).isEqualTo("synthetic")
      assertThat(HttpsLoginAttempt.read(generation).toString()).doesNotContain("synthetic")
      assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNull()
      assertThat(HttpsLoginAttempt.startProcessing(generation, "logger", "123", host, delivery.values)).isTrue()
      assertThat(HttpsLoginAttempt.startProcessing(generation, "logger", "123", host, delivery.values)).isFalse()
    }
  }

  @Test
  fun `wrong action app state endpoint and malformed or duplicate parameters do not consume`() {
    val generation = arm()
    val encoded = URLEncoder.encode(state, "UTF-8")
    val invalid = listOf(
        result("https://example.com.evil/login/callback"), result("https://example.com/login/callback/extra"),
        result("https://user@example.com/login/callback"), result("https://example.com:444/login/callback"),
        result("http://example.com/login/callback"), callback + "?state=wrong",
        result() + "&st%61te=$encoded", result() + "#state=$encoded", result() + "&x=%FF",
        result() + "&x=%XX", result() + "&access%5Ftoken=duplicate",
        callback + "?state=$encoded", callback + "?state=$encoded&access_token=")
    for (uri in invalid) {
      assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, uri, "123")).isNull()
      assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
    }
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_MAIN, result(), "123")).isNull()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "other-app")).isNull()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNotNull()
  }

  @Test
  fun `host request app and state are rechecked when processing starts`() {
    val generation = arm()
    val delivery = checkNotNull(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123"))
    assertThat(HttpsLoginAttempt.startProcessing(generation, "other-request", "123", host, delivery.values)).isFalse()
    assertThat(HttpsLoginAttempt.startProcessing(generation, "logger", "other-app", host, delivery.values)).isFalse()
    assertThat(HttpsLoginAttempt.startProcessing(generation, "logger", "123", ComponentName("other", "Host"), delivery.values)).isFalse()
    delivery.values.putString("state", "wrong")
    assertThat(HttpsLoginAttempt.startProcessing(generation, "logger", "123", host, delivery.values)).isFalse()
  }

  @Test
  fun `expiry supersession cancellation and process loss reject old delivery`() {
    val old = arm()
    val replacement = arm("new-state")
    HttpsLoginAttempt.clear(old)
    assertThat(HttpsLoginAttempt.read(replacement)).isNotNull()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNull()
    now += HttpsLoginAttempt.TIMEOUT_MS
    assertThat(HttpsLoginAttempt.read(replacement)).isNull()
    val cancelled = arm()
    HttpsLoginAttempt.clear(cancelled)
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNull()
    arm()
    HttpsLoginAttempt.resetForTests()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNull()
  }

  @Test
  fun `renew extends only the waiting launch with the same callback and state`() {
    val generation = arm()
    assertThat(HttpsLoginAttempt.renew("$callback/other", state)).isFalse()
    assertThat(HttpsLoginAttempt.renew(callback, "other-state")).isFalse()
    now += HttpsLoginAttempt.TIMEOUT_MS - 1
    assertThat(HttpsLoginAttempt.renew(callback, state)).isTrue()
    now += HttpsLoginAttempt.TIMEOUT_MS - 1
    assertThat(HttpsLoginAttempt.read(generation)).isNotNull()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNotNull()
    assertThat(HttpsLoginAttempt.renew(callback, state)).isFalse()
    now += HttpsLoginAttempt.TIMEOUT_MS
    assertThat(HttpsLoginAttempt.renew(callback, state)).isFalse()
  }

  @Test
  fun `renew moves the waiting launch to the reopened state only`() {
    val marked = "{\"lva\":1}"
    val generation = arm(marked)
    assertThat(HttpsLoginAttempt.renew(callback, marked, "")).isFalse()
    assertThat(HttpsLoginAttempt.renew(callback, marked, state)).isTrue()
    assertThat(HttpsLoginAttempt.read(generation)?.state).isEqualTo(state)
    val markedResult = callback + "?state=" + URLEncoder.encode(marked, "UTF-8") +
        "&access_token=synthetic"
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, markedResult, "123")).isNull()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNotNull()
  }

  @Test
  fun `native activity result and HTTPS delivery have a single winner`() {
    val generation = arm()
    assertThat(HttpsLoginAttempt.startNativeResult(generation)).isTrue()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNull()
    val next = arm()
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123")).isNotNull()
    assertThat(HttpsLoginAttempt.startNativeResult(next)).isFalse()
  }

  @Test
  fun `racing callback deliveries consume only once`() {
    arm()
    val accepted = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
    val threads = (1..2).map {
      Thread { accepted.add(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, result(), "123") != null) }
          .apply { start() }
    }
    threads.forEach { it.join() }
    assertThat(accepted.count { it }).isEqualTo(1)
  }
}
