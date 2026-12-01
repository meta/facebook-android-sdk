/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.login

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.os.Parcel
import androidx.annotation.VisibleForTesting
import com.facebook.AccessTokenSource
import com.facebook.FacebookException
import com.facebook.FacebookSdk
import com.facebook.FacebookSdk.getExecutor
import com.facebook.FacebookServiceException
import com.facebook.internal.NativeProtocol
import com.facebook.internal.ServerProtocol.getErrorConnectionFailure
import com.facebook.internal.ServerProtocol.getErrorsProxyAuthDisabled
import com.facebook.internal.ServerProtocol.getErrorsUserCanceled
import com.facebook.internal.Utility.isNullOrEmpty
import com.facebook.internal.login.HttpsLoginAttempt
import java.util.UUID
import org.json.JSONObject

@VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
abstract class NativeAppLoginMethodHandler : LoginMethodHandler {
  private val httpsChallenge: String

  internal constructor(loginClient: LoginClient) : super(loginClient) {
    httpsChallenge = UUID.randomUUID().toString()
  }
  internal constructor(source: Parcel) : super(source) {
    httpsChallenge = source.readString() ?: ""
  }

  override fun putChallengeParam(param: JSONObject) {
    // Ordinary native state is unchanged. HTTPS needs a nonce independent of overrideable logger IDs.
    val request = loginClient.pendingRequest
    if (request != null && !request.isInstagramLogin &&
        request.applicationId == FacebookSdk.getApplicationId() && supportsHttpsRedirect(request.redirectURI)) {
      param.put(LoginLogger.EVENT_PARAM_CHALLENGE, httpsChallenge)
    }
  }

  override fun writeToParcel(dest: Parcel, flags: Int) {
    super.writeToParcel(dest, flags)
    dest.writeString(httpsChallenge)
  }

  /**
   * handle the success response from the initial request when user confirms on GDP
   *
   * @param request initial request
   * @param extras data returned from initial request
   */
  private fun processSuccessResponse(request: LoginClient.Request, extras: Bundle) {
    if (extras.containsKey("code") && !isNullOrEmpty(extras.getString("code"))) {
      // if contains "code" which mean this is code flow and need to exchange for token
      val generation = httpsRedirectGeneration
      getExecutor().execute {
        if (generation != null && (!loginClient.isHttpsRequestCurrent(this, generation) ||
            HttpsLoginAttempt.read(generation)?.phase != HttpsLoginAttempt.Phase.PROCESSING)) {
          return@execute
        }
        try {
          val processedExtras = processCodeExchange(request, extras)
          if (generation != null) {
            val outcome = createLoginResult(request, processedExtras, generation)
            loginClient.withHttpsAttempt(this, generation) { loginClient.completeAndValidate(outcome) }
          } else handleResultOk(request, processedExtras)
        } catch (ex: FacebookServiceException) {
          val requestError = ex.requestError
          finishCurrentResponse(generation) {
            handleResultError(
                request, requestError.errorType, requestError.errorMessage,
                requestError.errorCode.toString())
          }
        } catch (ex: FacebookException) {
          finishCurrentResponse(generation) { handleResultError(request, null, ex.message, null) }
        }
      }
    } else {
      // Lightweight Login will go through this flow
      handleResultOk(request, extras)
    }
  }

  private fun finishCurrentResponse(generation: String?, action: () -> Unit) {
    if (generation != null) loginClient.withHttpsAttempt(this, generation, action)
    else action()
  }

  abstract override fun tryAuthorize(request: LoginClient.Request): Int

  open val tokenSource: AccessTokenSource = AccessTokenSource.FACEBOOK_APPLICATION_WEB

  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
    val request = loginClient.pendingRequest
    if (data == null) {
      // This happens if the user presses 'Back'.
      completeLogin(LoginClient.Result.createCancelResult(request, "Operation canceled"))
    } else if (resultCode == Activity.RESULT_CANCELED) {
      handleResultCancel(request, data)
    } else if (resultCode != Activity.RESULT_OK) {
      completeLogin(
          LoginClient.Result.createErrorResult(
              request, "Unexpected resultCode from authorization.", null))
    } else {
      val extras = data.extras
      if (extras == null) {
        completeLogin(
            LoginClient.Result.createErrorResult(
                request, "Unexpected null from returned authorization data.", null))
        return true
      }
      val error = getError(extras)
      @Suppress("DEPRECATION")
      val errorCode = extras["error_code"]?.toString()
      val errorMessage = getErrorMessage(extras)
      val e2e = extras.getString(NativeProtocol.FACEBOOK_PROXY_AUTH_E2E_KEY)
      if (!isNullOrEmpty(e2e)) {
        logWebLoginCompleted(e2e)
      }
      if (error == null && errorCode == null && errorMessage == null && request != null) {
        processSuccessResponse(request, extras)
      } else {
        handleResultError(request, error, errorMessage, errorCode)
      }
    }
    return true
  }

  private fun completeLogin(outcome: LoginClient.Result?) {
    val generation = httpsRedirectGeneration
    val finish: () -> Unit = {
      if (outcome != null) loginClient.completeAndValidate(outcome)
      else loginClient.tryNextHandler()
    }
    if (generation != null) loginClient.withHttpsAttempt(this, generation) { finish() }
    else finish()
  }

  internal override fun onHttpsRedirect(request: LoginClient.Request, values: Bundle) {
    val error = getError(values)
    val errorCode = values.getString("error_code")
    val errorMessage = getErrorMessage(values) ?: values.getString("error_msg")
    if (errorCode == "4201") {
      completeLogin(LoginClient.Result.createCancelResult(request, null))
    } else if (error == null && errorCode == null && errorMessage == null) {
      processSuccessResponse(request, values)
    } else {
      handleResultError(request, error, errorMessage, errorCode)
    }
  }

  protected open fun handleResultError(
      request: LoginClient.Request?,
      error: String?,
      errorMessage: String?,
      errorCode: String?
  ) {
    if (error != null && error == "logged_out") {
      CustomTabLoginMethodHandler.calledThroughLoggedOutAppSwitch = true
      completeLogin(null)
    } else if (getErrorsProxyAuthDisabled().contains(error)) {
      completeLogin(null)
    } else if (getErrorsUserCanceled().contains(error)) {
      completeLogin(LoginClient.Result.createCancelResult(request, null))
    } else {
      completeLogin(LoginClient.Result.createErrorResult(request, error, errorMessage, errorCode))
    }
  }

  protected open fun handleResultOk(request: LoginClient.Request, extras: Bundle) {
    completeLogin(createLoginResult(request, extras, httpsRedirectGeneration))
  }

  private fun createLoginResult(
      request: LoginClient.Request, extras: Bundle, generation: String?
  ): LoginClient.Result {
    return try {
      val token =
          createAccessTokenFromWebBundle(
              request.permissions, extras, tokenSource, request.applicationId)
      val authenticationToken = createAuthenticationTokenFromWebBundle(extras, request.nonce)
      if (generation != null && token == null) {
        LoginClient.Result.createErrorResult(request, null, "No access token in HTTPS result")
      } else {
        LoginClient.Result.createCompositeTokenResult(request, token, authenticationToken)
      }
    } catch (ex: FacebookException) {
      LoginClient.Result.createErrorResult(request, null, ex.message)
    }
  }

  protected open fun handleResultCancel(request: LoginClient.Request?, data: Intent) {
    val extras = data.extras
    val error = getError(extras)
    @Suppress("DEPRECATION")
    val errorCode: String? = extras?.get("error_code")?.toString()

    // If the device has lost network, the result will be a cancel with a connection failure
    // error. We want our consumers to be notified of this as an error so they can tell their
    // users to "reconnect and try again".
    if (getErrorConnectionFailure() == errorCode) {
      val errorMessage = getErrorMessage(extras)
      completeLogin(LoginClient.Result.createErrorResult(request, error, errorMessage, errorCode))
      return
    }
    completeLogin(LoginClient.Result.createCancelResult(request, error))
  }

  protected open fun getError(extras: Bundle?): String? {
    return extras?.getString("error") ?: extras?.getString("error_type")
  }

  protected open fun getErrorMessage(extras: Bundle?): String? {
    return extras?.getString("error_message") ?: extras?.getString("error_description")
  }

  protected open fun tryIntent(intent: Intent?, requestCode: Int): Boolean {
    if (intent == null || !isCallable(intent)) {
      return false
    }

    val loginFragment = loginClient.fragment as? LoginFragment ?: return false
    val request = loginClient.pendingRequest ?: return false
    armHttpsRedirect(request, intent.getStringExtra("https_redirect_uri"),
        intent.getStringExtra("state"))
    loginFragment.bindHttpsNativeLaunch(httpsRedirectGeneration)
    try {
      loginFragment.launcher.launch(intent)
    } catch (error: RuntimeException) {
      loginClient.clearHttpsRedirect()
      throw error
    }

    return true
  }

  private fun isCallable(intent: Intent): Boolean {
    val list: List<ResolveInfo> =
        FacebookSdk.getApplicationContext()
            .packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    return list.isNotEmpty()
  }
}
