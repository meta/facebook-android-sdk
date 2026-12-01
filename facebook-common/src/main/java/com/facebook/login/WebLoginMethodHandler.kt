/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.login

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.text.TextUtils
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import com.facebook.AccessToken.Companion.getCurrentAccessToken
import com.facebook.AccessTokenSource
import com.facebook.FacebookException
import com.facebook.FacebookOperationCanceledException
import com.facebook.FacebookSdk
import com.facebook.FacebookSdk.getAutoLogAppEventsEnabled
import com.facebook.FacebookSdk.getSdkVersion
import com.facebook.FacebookServiceException
import com.facebook.appevents.AppEventsConstants
import com.facebook.internal.ServerProtocol
import com.facebook.internal.Utility.clearFacebookCookies
import com.facebook.internal.Utility.isNullOrEmpty

/** This class is for internal use. SDK users should not access it directly. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
abstract class WebLoginMethodHandler : LoginMethodHandler {
  private var e2e: String? = null
  abstract val tokenSource: AccessTokenSource

  internal constructor(loginClient: LoginClient) : super(loginClient)
  internal constructor(source: Parcel) : super(source)

  protected open fun getSSODevice(): String? = null

  protected open fun getParameters(request: LoginClient.Request): Bundle {
    val parameters = Bundle()
    if (!isNullOrEmpty(request.permissions)) {
      val scope = TextUtils.join(",", request.permissions)
      parameters.putString(ServerProtocol.DIALOG_PARAM_SCOPE, scope)
      addLoggingExtra(ServerProtocol.DIALOG_PARAM_SCOPE, scope)
    }
    val audience = request.defaultAudience
    parameters.putString(
        ServerProtocol.DIALOG_PARAM_DEFAULT_AUDIENCE, audience.nativeProtocolAudience)
    parameters.putString(ServerProtocol.DIALOG_PARAM_STATE, getClientState(request.authId))
    val previousToken = getCurrentAccessToken()
    val previousTokenString = previousToken?.token
    if (previousTokenString != null && previousTokenString == loadCookieToken()) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_ACCESS_TOKEN, previousTokenString)
      // Don't log the actual access token, just its presence or absence.
      addLoggingExtra(
          ServerProtocol.DIALOG_PARAM_ACCESS_TOKEN, AppEventsConstants.EVENT_PARAM_VALUE_YES)
    } else {
      // The call to clear cookies will create the first instance of CookieSyncManager if
      // necessary
      loginClient.activity?.let { clearFacebookCookies(it) }
      addLoggingExtra(
          ServerProtocol.DIALOG_PARAM_ACCESS_TOKEN, AppEventsConstants.EVENT_PARAM_VALUE_NO)
    }
    parameters.putString(ServerProtocol.DIALOG_PARAM_CBT, System.currentTimeMillis().toString())
    parameters.putString(
        ServerProtocol.DIALOG_PARAM_IES, if (getAutoLogAppEventsEnabled()) "1" else "0")
    return parameters
  }

  protected open fun addExtraParameters(parameters: Bundle, request: LoginClient.Request): Bundle {
    // Use provided redirectURI if available, otherwise use default redirect URL
    val redirectUri = when {
      !request.redirectURI.isNullOrEmpty() -> request.redirectURI
      else -> getRedirectUrl()
    }
    parameters.putString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI, redirectUri)

    if (request.isInstagramLogin) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_APP_ID, request.applicationId)
    } else {
      // Client id is a legacy name. IG Login doesn't support it. This line is kept
      // for FB Login for consistency with old SDKs
      parameters.putString(ServerProtocol.DIALOG_PARAM_CLIENT_ID, request.applicationId)
    }
    parameters.putString(ServerProtocol.DIALOG_PARAM_E2E, LoginClient.getE2E())
    if (request.isInstagramLogin) {
      parameters.putString(
          ServerProtocol.DIALOG_PARAM_RESPONSE_TYPE,
          ServerProtocol.DIALOG_RESPONSE_TYPE_TOKEN_AND_SCOPES)
    } else {
      if (request.permissions.contains(LoginConfiguration.OPENID)) {
        parameters.putString(ServerProtocol.DIALOG_PARAM_NONCE, request.nonce)
      }
      parameters.putString(
          ServerProtocol.DIALOG_PARAM_RESPONSE_TYPE,
          ServerProtocol.DIALOG_RESPONSE_TYPE_ID_TOKEN_AND_SIGNED_REQUEST)
    }

    // PKCE params
    parameters.putString(ServerProtocol.DIALOG_PARAM_CODE_CHALLENGE, request.codeChallenge)
    parameters.putString(
        ServerProtocol.DIALOG_PARAM_CODE_CHALLENGE_METHOD, request.codeChallengeMethod?.name)

    parameters.putString(
        ServerProtocol.DIALOG_PARAM_RETURN_SCOPES, ServerProtocol.DIALOG_RETURN_SCOPES_TRUE)
    parameters.putString(ServerProtocol.DIALOG_PARAM_AUTH_TYPE, request.authType)
    parameters.putString(ServerProtocol.DIALOG_PARAM_LOGIN_BEHAVIOR, request.loginBehavior.name)
    parameters.putString(ServerProtocol.DIALOG_PARAM_SDK_VERSION, "android-${getSdkVersion()}")
    if (getSSODevice() != null) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_SSO_DEVICE, getSSODevice())
    }
    parameters.putString(
        ServerProtocol.DIALOG_PARAM_CUSTOM_TABS_PREFETCHING,
        if (FacebookSdk.hasCustomTabsPrefetching) "1" else "0")
    if (request.isFamilyLogin) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_FX_APP, request.loginTargetApp.toString())
    }
    if (request.shouldSkipAccountDeduplication()) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_SKIP_DEDUPE, "true")
    }

    if (request.forceConfirmation) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_FORCE_CONFIRMATION, "true")
    }

    if (!request.androidSsoContext.isNullOrEmpty()) {
      parameters.putString(
          ServerProtocol.DIALOG_PARAM_ANDROID_SSO_CONTEXT, request.androidSsoContext)
    }

    // Set Login Connect parameters if they are present
    if (request.messengerPageId != null) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_MESSENGER_PAGE_ID, request.messengerPageId)
      parameters.putString(
          ServerProtocol.DIALOG_PARAM_RESET_MESSENGER_STATE,
          if (request.resetMessengerState) "1" else "0")
    }

    return parameters
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PROTECTED)
  open fun onComplete(request: LoginClient.Request, values: Bundle?, error: FacebookException?) {
    val loginClient = loginClient
    e2e = null

    // If a custom redirect URI is provided, don't process the response as a standard Facebook callback.
    // Instead, let the web dialog handle the redirect to the custom URI properly.
    if (!request.redirectURI.isNullOrEmpty() && request.redirectURI != getRedirectUrl()) {
      // For custom redirect URIs, we don't intercept or process the response.
      // The web dialog will handle the redirect and the app should handle the result
      // through its own means (e.g., deep links, URL schemes).
      
      // Only handle explicit errors and cancellations - don't interfere with successful redirects
      if (error is FacebookOperationCanceledException) {
        val outcome = LoginClient.Result.createCancelResult(
            loginClient.pendingRequest, USER_CANCELED_LOG_IN_ERROR_MESSAGE)
        loginClient.completeAndValidate(outcome)
      } else if (error != null) {
        // Handle errors normally
        e2e = null
        var errorCode: String? = null
        var errorMessage = error.message
        if (error is FacebookServiceException) {
          val requestError = error.requestError
          errorCode = requestError.errorCode.toString()
          errorMessage = requestError.toString()
        }
        val outcome = LoginClient.Result.createErrorResult(
            loginClient.pendingRequest, null, errorMessage, errorCode)
        loginClient.completeAndValidate(outcome)
      }
      // For successful custom redirect URI cases (values != null, error == null), 
      // do nothing - let the web dialog handle the redirect without calling completion callbacks.
      // The app will handle the result through its own URL scheme handling.
      return
    }

    completeResponse(request, values, error)
  }

  /** Only the SDK's request-bound HTTPS ingress may use this instead of the custom-URI branch. */
  protected fun completeResponse(
      request: LoginClient.Request, values: Bundle?, error: FacebookException?
  ) {
    val loginClient = loginClient
    e2e = null
    // Standard result processing, including existing cookie-token and token-factory behavior.
    var outcome: LoginClient.Result
    if (values != null) {
      // Actual e2e we got from the dialog should be used for logging.
      if (values.containsKey(ServerProtocol.DIALOG_PARAM_E2E)) {
        e2e = values.getString(ServerProtocol.DIALOG_PARAM_E2E)
      }
      try {
        val token =
            createAccessTokenFromWebBundle(
                request.permissions, values, tokenSource, request.applicationId)
        val authenticationToken = createAuthenticationTokenFromWebBundle(values, request.nonce)
        if (httpsRedirectGeneration != null && token == null) {
          throw FacebookException("No access token in HTTPS result")
        }
        outcome =
            LoginClient.Result.createCompositeTokenResult(
                loginClient.pendingRequest, token, authenticationToken)

        val generation = httpsRedirectGeneration
        if (generation != null && !loginClient.isHttpsCurrent(this, generation)) return
        // Ensure any cookies set by the dialog are saved
        // This is to work around a bug where CookieManager may fail to instantiate if
        // CookieSyncManager has never been created.
        if (loginClient.activity != null) {
          try {
            @Suppress("DEPRECATION")
            val syncManager = android.webkit.CookieSyncManager.createInstance(loginClient.activity)
            @Suppress("DEPRECATION")
            syncManager.sync()
          } catch (e: Exception) {
            // A crash happens in clearing the cookies. It's likely that webview is not available.
          }
          if (token != null) {
            saveCookieToken(token.token)
          }
        }
      } catch (ex: FacebookException) {
        outcome = LoginClient.Result.createErrorResult(loginClient.pendingRequest, null, ex.message)
      }
    } else {
      if (error is FacebookOperationCanceledException) {
        outcome =
            LoginClient.Result.createCancelResult(
                loginClient.pendingRequest, USER_CANCELED_LOG_IN_ERROR_MESSAGE)
      } else {
        // Something went wrong, don't log a completion event since it will skew timing
        // results.
        e2e = null
        var errorCode: String? = null
        var errorMessage = error?.message
        if (error is FacebookServiceException) {
          val requestError = error.requestError
          errorCode = requestError.errorCode.toString()
          errorMessage = requestError.toString()
        }
        outcome =
            LoginClient.Result.createErrorResult(
                loginClient.pendingRequest, null, errorMessage, errorCode)
      }
    }
    if (!isNullOrEmpty(e2e)) {
      logWebLoginCompleted(e2e)
    }
    loginClient.completeAndValidate(outcome)
  }

  private fun loadCookieToken(): String? {
    val context: Context = loginClient.activity ?: FacebookSdk.getApplicationContext()
    val sharedPreferences =
        context.getSharedPreferences(WEB_VIEW_AUTH_HANDLER_STORE, Context.MODE_PRIVATE)
    return sharedPreferences.getString(WEB_VIEW_AUTH_HANDLER_TOKEN_KEY, "")
  }

  private fun saveCookieToken(token: String) {
    val context: Context = loginClient.activity ?: FacebookSdk.getApplicationContext()
    context
        .getSharedPreferences(WEB_VIEW_AUTH_HANDLER_STORE, Context.MODE_PRIVATE)
        .edit()
        .putString(WEB_VIEW_AUTH_HANDLER_TOKEN_KEY, token)
        .apply()
  }

  companion object {
    private const val WEB_VIEW_AUTH_HANDLER_STORE =
        "com.facebook.login.AuthorizationClient.WebViewAuthHandler.TOKEN_STORE_KEY"
    private const val WEB_VIEW_AUTH_HANDLER_TOKEN_KEY = "TOKEN"
  }
}
