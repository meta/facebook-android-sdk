/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.internal.login

import com.facebook.internal.FacebookInitProvider
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Prevent manifest-driven SDK startup before @Before pins the synthetic fixture. */
@Implements(value = FacebookInitProvider::class, isInAndroidSdk = false)
class HttpsLoginProviderTestHelper {
  @Implementation
  fun onCreate(): Boolean = true
}
