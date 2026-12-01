/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook

/**
 * Android has explicitly disabled supported-link handling for this app during HTTPS login.
 *
 * Delivered to [FacebookCallback.onError] before authorization starts. Apps can identify this
 * type to provide their own localized explanation or recovery UI without parsing [message].
 * This does not indicate that the callback domain failed verification.
 */
class FacebookAppLinkHandlingDisabledException(message: String?) :
    FacebookAuthorizationException(message) {
  companion object {
    const val serialVersionUID: Long = 1
  }
}
