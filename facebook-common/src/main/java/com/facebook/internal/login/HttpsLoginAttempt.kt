/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

/** One process-local HTTPS launch. Never retains a host, client, listener or credential. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
internal object HttpsLoginAttempt {
  enum class Phase { WAITING, DELIVERED, PROCESSING }

  data class Record(
      val generation: String,
      val authId: String,
      val appId: String,
      val callback: String,
      val state: String,
      val host: ComponentName,
      val deadline: Long,
      val phase: Phase = Phase.WAITING)

  data class Delivery(val record: Record, val values: Bundle)

  private var pending: Record? = null
  @VisibleForTesting internal var elapsedTime: () -> Long = { SystemClock.elapsedRealtime() }

  const val ACTION = "com.facebook.internal.login.HTTPS_RETURN"
  const val EXTRA_GENERATION = "com.facebook.internal.login.HTTPS_GENERATION"
  const val EXTRA_VALUES = "com.facebook.internal.login.HTTPS_VALUES"
  const val TIMEOUT_MS = 5 * 60 * 1000L

  fun isHttps(callback: String?): Boolean =
      try { callback != null && endpoint(URI(callback)) } catch (_: Exception) { false }

  @Synchronized
  fun arm(authId: String, appId: String, callback: String, state: String,
      host: ComponentName): String? {
    if (!isHttps(callback) || state.isEmpty() || state.length > 4096) return null
    val generation = UUID.randomUUID().toString()
    pending = Record(generation, authId, appId, callback, state, host,
        elapsedTime() + TIMEOUT_MS)
    return generation
  }

  @Synchronized
  fun read(generation: String): Record? {
    val record = pending ?: return null
    if (elapsedTime() >= record.deadline) {
      pending = null
      return null
    }
    return record.takeIf { it.generation == generation }
  }

  /**
   * LVA reopens the same request (Continue, or the default-browser fallback with the LVA marker
   * removed from its state), so a still-waiting launch gets a fresh window and the reopened state.
   */
  @Synchronized
  fun renew(callback: String, state: String, newState: String = state): Boolean {
    val record = pending?.let { read(it.generation) } ?: return false
    if (record.phase != Phase.WAITING || record.callback != callback || record.state != state ||
        newState.isEmpty() || newState.length > 4096) {
      return false
    }
    pending = record.copy(state = newState, deadline = elapsedTime() + TIMEOUT_MS)
    return true
  }

  /** Exact endpoint and strict, unique decoded parameters are checked BEFORE navigation. */
  @Synchronized
  fun receive(action: String?, raw: String?, appId: String): Delivery? {
    val record = pending?.let { read(it.generation) } ?: return null
    if (record.phase != Phase.WAITING || record.appId != appId ||
        action != Intent.ACTION_VIEW || raw == null || raw.length > 16 * 1024) return null
    val values = try {
      val uri = URI(raw)
      val expected = URI(record.callback)
      if (uri.isOpaque || uri.scheme != "https" || uri.rawUserInfo != null ||
          uri.host != expected.host || uri.port != expected.port ||
          uri.rawPath != expected.rawPath) return null
      val result = Bundle()
      val keys = mutableSetOf<String>()
      for (part in listOfNotNull(uri.rawQuery, uri.rawFragment)) {
        for (pair in part.split('&')) {
          if (pair.isEmpty()) continue
          val split = pair.indexOf('=')
          val key = decode(if (split < 0) pair else pair.substring(0, split))
          val value = decode(if (split < 0) "" else pair.substring(split + 1))
          if (key.isEmpty() || !keys.add(key)) return null
          result.putString(key, value)
        }
      }
      if (result.getString("state") != record.state) return null
      val success = listOf("access_token", "code").any { !result.getString(it).isNullOrEmpty() }
      val error = listOf("error", "error_type", "error_code", "error_msg", "error_message",
          "error_description").any { !result.getString(it).isNullOrEmpty() }
      if (!success && !error) return null
      result
    } catch (_: Exception) { return null }
    val delivered = record.copy(phase = Phase.DELIVERED)
    pending = delivered
    return Delivery(delivered, values)
  }

  @Synchronized
  fun startProcessing(generation: String, authId: String, appId: String,
      host: ComponentName, values: Bundle): Boolean {
    val record = read(generation) ?: return false
    if (record.phase != Phase.DELIVERED || record.authId != authId || record.appId != appId ||
        record.host != host || values.getString("state") != record.state) return false
    pending = record.copy(phase = Phase.PROCESSING)
    return true
  }

  /** A trusted native Activity Result may win the race; HTTPS delivery then loses. */
  @Synchronized
  fun startNativeResult(generation: String): Boolean {
    val record = read(generation) ?: return false
    if (record.phase != Phase.WAITING) return false
    pending = record.copy(phase = Phase.PROCESSING)
    return true
  }

  /** An empty child cancellation can win only before an HTTPS result is reserved. */
  @Synchronized
  fun clearIfWaiting(generation: String): Boolean {
    val record = read(generation) ?: return false
    if (record.phase != Phase.WAITING) return false
    pending = null
    return true
  }

  @Synchronized
  fun clear(generation: String?) {
    if (generation != null && pending?.generation == generation) pending = null
  }

  @VisibleForTesting
  internal fun resetForTests() {
    pending = null
    elapsedTime = { SystemClock.elapsedRealtime() }
  }

  private fun endpoint(uri: URI): Boolean =
      !uri.isOpaque && uri.scheme == "https" && uri.host != null &&
          uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null

  private fun decode(raw: String): String {
    val bytes = ByteArrayOutputStream()
    var start = 0
    var i = 0
    fun writeText(end: Int) {
      if (end > start) bytes.write(raw.substring(start, end).toByteArray(Charsets.UTF_8))
    }
    while (i < raw.length) {
      when (raw[i]) {
        '%' -> {
          writeText(i)
          require(i + 2 < raw.length)
          val high = Character.digit(raw[i + 1], 16)
          val low = Character.digit(raw[i + 2], 16)
          require(high >= 0 && low >= 0)
          bytes.write(high * 16 + low)
          i += 3
          start = i
        }
        '+' -> {
          writeText(i)
          bytes.write(32)
          i++
          start = i
        }
        else -> i++
      }
    }
    writeText(raw.length)
    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
  }
}
