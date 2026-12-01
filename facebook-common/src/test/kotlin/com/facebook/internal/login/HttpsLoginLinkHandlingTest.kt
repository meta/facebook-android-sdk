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
import android.content.pm.verify.domain.DomainVerificationUserState
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.verifyZeroInteractions
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Typed Android-34 mockable-jar contract tests, not an Android-31 service/device integration test. */
class HttpsLoginLinkHandlingTest {
  private val context: Context = mock()
  private val manager: DomainVerificationManager = mock()
  private val state: DomainVerificationUserState = mock()
  private val packageName = "com.thirdparty.synthetic"

  @Before
  fun setup() {
    whenever(context.packageName).thenReturn(packageName)
    whenever(context.getSystemService(DomainVerificationManager::class.java)).thenReturn(manager)
    whenever(manager.getDomainVerificationUserState(packageName)).thenReturn(state)
  }

  @Test
  fun `explicit false queries only this package and never domain verification state`() {
    whenever(state.isLinkHandlingAllowed).thenReturn(false)
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 31)).isTrue()
    verify(context).getSystemService(DomainVerificationManager::class.java)
    verify(manager).getDomainVerificationUserState(packageName)
    verify(state).isLinkHandlingAllowed
    verify(state, never()).hostToStateMap
  }

  @Test
  fun `enabled handling does not introduce a rejection`() {
    whenever(state.isLinkHandlingAllowed).thenReturn(true)
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 34)).isFalse()
    verify(state, never()).hostToStateMap
  }

  @Test
  fun `missing service leaves the existing flow unchanged`() {
    whenever(context.getSystemService(DomainVerificationManager::class.java)).thenReturn(null)
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 31)).isFalse()
    verify(manager, never()).getDomainVerificationUserState(packageName)
  }

  @Test
  fun `no declared HTTP domains or otherwise absent user state is not explicit false`() {
    whenever(manager.getDomainVerificationUserState(packageName)).thenReturn(null)
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 31)).isFalse()
    verifyZeroInteractions(state)
  }

  @Test
  fun `service lookup exception leaves the existing flow unchanged`() {
    whenever(context.getSystemService(DomainVerificationManager::class.java))
        .thenThrow(SecurityException("synthetic unavailable service"))
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 31)).isFalse()
    verify(manager, never()).getDomainVerificationUserState(packageName)
  }

  @Test
  fun `user state query exception leaves the existing flow unchanged`() {
    whenever(manager.getDomainVerificationUserState(packageName))
        .thenThrow(IllegalStateException("synthetic unavailable state"))
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 31)).isFalse()
  }

  @Test
  fun `older Android does not query even an explicitly disabled mock state`() {
    whenever(state.isLinkHandlingAllowed).thenReturn(false)
    assertThat(HttpsLoginLinkHandling.isExplicitlyDisabled(context, 30)).isFalse()
    verify(context, never()).getSystemService(DomainVerificationManager::class.java)
    verify(manager, never()).getDomainVerificationUserState(packageName)
    verify(state, never()).isLinkHandlingAllowed
  }
}
