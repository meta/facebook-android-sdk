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
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import com.facebook.AccessTokenSource
import com.facebook.CustomTabMainActivity
import com.facebook.FacebookException
import com.facebook.FacebookOperationCanceledException
import com.facebook.FacebookRequestError
import com.facebook.FacebookSdk
import com.facebook.FacebookSdk.getExecutor
import com.facebook.FacebookServiceException
import com.facebook.internal.AndroidLvaGate
import com.facebook.internal.CustomTab.Companion.getURIForAction
import com.facebook.internal.CustomTabUtils.getChromePackage
import com.facebook.internal.CustomTabUtils.getValidRedirectURI
import com.facebook.internal.InstagramCustomTab
import com.facebook.internal.ServerProtocol
import com.facebook.internal.Utility.generateRandomString
import com.facebook.internal.Utility.isNullOrEmpty
import com.facebook.internal.Utility.parseUrlQueryString
import com.facebook.internal.Validate
import com.facebook.internal.login.HttpsLoginAttempt
import com.facebook.login.LoginClient.Request
import java.lang.NumberFormatException
import org.json.JSONException
import org.json.JSONObject

class CustomTabLoginMethodHandler : WebLoginMethodHandler {
  private var currentPackage: String? = null
  private var expectedChallenge: String?
  private var validRedirectURI: String

  constructor(loginClient: LoginClient) : super(loginClient) {
    expectedChallenge = generateRandomString(CHALLENGE_LENGTH)
    calledThroughLoggedOutAppSwitch = false
    validRedirectURI = getValidRedirectURI(developerDefinedRedirectURI)
  }

  override val nameForLogging: String = "custom_tab"
  override val tokenSource: AccessTokenSource = AccessTokenSource.CHROME_CUSTOM_TAB
  private val developerDefinedRedirectURI: String
    get() = super.getRedirectUrl()

  override fun getRedirectUrl(): String = validRedirectURI

  override fun getSSODevice(): String? = "chrome_custom_tab"

  override val methodStartLoggingExtras: Map<String?, String?>?
    get() =
        methodLoggingExtras?.get(AndroidLvaClientArm.LOGGING_EXTRA)?.let {
          mapOf(AndroidLvaClientArm.LOGGING_EXTRA to it)
        }

  override fun tryAuthorize(request: Request): Int {
    val loginClient = loginClient
    assignAndroidLvaClientArm(request)
    val callback = request.redirectURI
    if (callback != null && supportsHttpsRedirect(callback)) {
      val selected = getValidRedirectURI(callback)
      if (selected.isNotEmpty()) validRedirectURI = selected
    }
    if (getRedirectUrl().isEmpty()) {
      return 0
    }
    var parameters = getParameters(request)
    parameters = addExtraParameters(parameters, request)
    if (calledThroughLoggedOutAppSwitch) {
      parameters.putString(ServerProtocol.DIALOG_PARAM_CCT_OVER_LOGGED_OUT_APP_SWITCH, "1")
    }
    if (FacebookSdk.hasCustomTabsPrefetching) {
      if (request.isInstagramLogin) {
        CustomTabPrefetchHelper.mayLaunchUrl(
            InstagramCustomTab.getURIForAction(OAUTH_DIALOG, parameters))
      } else {
        CustomTabPrefetchHelper.mayLaunchUrl(getURIForAction(OAUTH_DIALOG, parameters))
      }
    }
    val activity: Activity = loginClient.activity ?: return 0
    val androidLvaLaunch = launchAndroidLvaIfInScope(request, parameters, activity)
    if (androidLvaLaunch == null) {
      AndroidLvaAttemptRecord.clearActive()
    }
    val intent = Intent(activity, CustomTabMainActivity::class.java)
    intent.putExtra(CustomTabMainActivity.EXTRA_ACTION, OAUTH_DIALOG)
    intent.putExtra(CustomTabMainActivity.EXTRA_PARAMS, parameters)
    // An LVA attempt always opens in stable Chrome; CustomTabMainActivity retries a plain tab if
    // that launch fails.
    intent.putExtra(
        CustomTabMainActivity.EXTRA_CHROME_PACKAGE,
        if (androidLvaLaunch != null) AndroidLvaEligibility.CHROME_PACKAGE else chromePackage)
    intent.putExtra(CustomTabMainActivity.EXTRA_TARGET_APP, request.loginTargetApp.toString())
    if (androidLvaLaunch != null) {
      intent.putExtra(CustomTabMainActivity.EXTRA_ANDROID_LVA_STATE, androidLvaLaunch.state)
      intent.putExtra(
          CustomTabMainActivity.EXTRA_ANDROID_LVA_LAUNCH_NONCE, androidLvaLaunch.launchNonce)
    }
    armHttpsRedirect(request, parameters.getString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI),
        parameters.getString(ServerProtocol.DIALOG_PARAM_STATE))
    val fragment = loginClient.fragment
    // Supported SDK login hosts install LoginFragment (including compatible subclasses).
    (fragment as? LoginFragment)?.bindHttpsCctLaunch(httpsRedirectGeneration)
    try {
      @Suppress("DEPRECATION")
      fragment?.startActivityForResult(intent, CUSTOM_TAB_REQUEST_CODE)
    } catch (error: RuntimeException) {
      loginClient.clearHttpsRedirect()
      throw error
    }
    return 1
  }

  /**
   * Reads the Android SDK LVA gate once for this attempt and assigns its client arm, stored in the
   * request and logged with the method events. The gate belongs to the SDK's app, so a request for
   * another app gets no arm.
   */
  private fun assignAndroidLvaClientArm(request: Request) {
    val arm =
        if (request.applicationId == FacebookSdk.getApplicationId()) {
          AndroidLvaClientArm.assign(AndroidLvaGate.getSnapshot())
        } else {
          null
        }
    request.androidLvaClientArm = arm
    if (arm != null) {
      addLoggingExtra(AndroidLvaClientArm.LOGGING_EXTRA, arm)
    } else {
      methodLoggingExtras?.remove(AndroidLvaClientArm.LOGGING_EXTRA)
    }
  }

  /**
   * Android SDK LVA: for an attempt in scope, marks its state, starts its attempt record and asks
   * for LVA's hand-off with sso `chrome_custom_tab_lva`. The host activity's provisional result
   * identifies the launch until the attempt completes. If the record can't be stored, the attempt
   * goes ahead unenhanced.
   */
  private fun launchAndroidLvaIfInScope(
      request: Request,
      parameters: Bundle,
      activity: Activity
  ): AndroidLvaAttemptRecord.Record? {
    val arm = request.androidLvaClientArm ?: return null
    // On API 30+ the host usually can't see Chrome, so no visible Chrome package counts as stable
    // Chrome; the launch is pinned to it (T301593589). A visible beta or dev Chrome stays out.
    if (!AndroidLvaEligibility.isInScope(
        request,
        parameters.getString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI),
        chromePackage ?: AndroidLvaEligibility.CHROME_PACKAGE,
        activity.packageManager)) {
      return null
    }
    val state =
        try {
          JSONObject(parameters.getString(ServerProtocol.DIALOG_PARAM_STATE) ?: return null)
              .put(AndroidLvaCallbackCheck.STATE_DISCRIMINATOR, 1)
              .toString()
        } catch (e: JSONException) {
          return null
        }
    val record = AndroidLvaAttemptRecord.launch(state, request.authId, arm) ?: return null
    parameters.putString(ServerProtocol.DIALOG_PARAM_STATE, state)
    parameters.putString(
        ServerProtocol.DIALOG_PARAM_SSO_DEVICE, CustomTabMainActivity.ANDROID_LVA_SSO)
    request.androidLvaLaunchState = record.state
    request.androidLvaLaunchNonce = record.launchNonce
    activity.setResult(
        Activity.RESULT_CANCELED,
        AndroidLvaAttemptRecord.putResultExtras(Intent(), record.state, record.launchNonce))
    return record
  }

  private val chromePackage: String?
    get() {
      if (currentPackage != null) {
        return currentPackage
      }
      currentPackage = getChromePackage()
      return currentPackage
    }

  override fun addExtraParameters(parameters: Bundle, request: Request): Bundle {
    // Call parent implementation first to set up base parameters
    val updatedParameters = super.addExtraParameters(parameters, request)

    // For CustomTab, override redirect_uri if intentUriPackageTarget is provided
    // Priority order: redirectURI > intentUriPackageTarget > default
    val redirectUri = when {
      !request.redirectURI.isNullOrEmpty() -> request.redirectURI
      !request.intentUriPackageTarget.isNullOrEmpty() -> buildIntentUriFromPackage(request.intentUriPackageTarget!!)
      else -> getRedirectUrl()
    }
    updatedParameters.putString(ServerProtocol.DIALOG_PARAM_REDIRECT_URI, redirectUri)

    return updatedParameters
  }

  /**
   * Builds an intent URI from a package name.
   * Format: intent://<packageName>
   */
  private fun buildIntentUriFromPackage(packageName: String): String {
    return "intent://$packageName"
  }

  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
    if (data != null) {
      val hasNoBrowserException =
          data.getBooleanExtra(CustomTabMainActivity.NO_ACTIVITY_EXCEPTION, false)
      if (hasNoBrowserException) {
        return super.onActivityResult(requestCode, resultCode, data)
      }
    }
    if (requestCode != CUSTOM_TAB_REQUEST_CODE) {
      return super.onActivityResult(requestCode, resultCode, data)
    }
    val request = loginClient.pendingRequest ?: return false
    if (resultCode == Activity.RESULT_OK) {
      var extraUrl: String? = null
      if (data != null) {
        extraUrl = data.getStringExtra(CustomTabMainActivity.EXTRA_URL)
      }
      onCustomTabComplete(extraUrl, request)
      return true
    }
    super.onComplete(request, null, FacebookOperationCanceledException())
    return false
  }

  private fun onCustomTabComplete(url: String?, request: LoginClient.Request) {
    if (url != null &&
        (url.startsWith(Validate.CUSTOM_TAB_REDIRECT_URI_PREFIX) ||
            url.startsWith(super.getRedirectUrl()))) {
      val uri = Uri.parse(url)
      val values = parseUrlQueryString(uri.query)
      values.putAll(parseUrlQueryString(uri.fragment))
      processCustomTabValues(request, values, false)
    }
  }

  internal override fun onHttpsRedirect(request: LoginClient.Request, values: Bundle) {
    processCustomTabValues(request, values, true)
  }

  private fun processCustomTabValues(request: LoginClient.Request, values: Bundle, https: Boolean) {
    val generation = httpsRedirectGeneration
    val complete: (Bundle?, FacebookException?) -> Unit = { result, error ->
      if (https && generation != null) {
        loginClient.withHttpsAttempt(this, generation) { completeResponse(request, result, error) }
      } else if (!https) {
        super.onComplete(request, result, error)
      }
    }
    if (!validateChallengeParam(values)) {
      complete(null, FacebookException("Invalid state parameter"))
      return
    }
    val error = values.getString("error") ?: values.getString("error_type")
    val errorMessage = values.getString("error_msg") ?: values.getString("error_message") ?:
        values.getString("error_description")
    val errorCode = try {
      values.getString("error_code")?.toInt() ?: FacebookRequestError.INVALID_ERROR_CODE
    } catch (_: NumberFormatException) { FacebookRequestError.INVALID_ERROR_CODE }
    if (isNullOrEmpty(error) && isNullOrEmpty(errorMessage) &&
        errorCode == FacebookRequestError.INVALID_ERROR_CODE) {
      if (values.containsKey("access_token")) {
        complete(values, null)
        return
      }
      getExecutor().execute {
        if (https && (generation == null ||
            !loginClient.isHttpsRequestCurrent(this, generation) ||
            HttpsLoginAttempt.read(generation)?.phase != HttpsLoginAttempt.Phase.PROCESSING)) {
          return@execute
        }
        var processedValues: Bundle? = null
        var exchangeError: FacebookException? = null
        try {
          processedValues = processCodeExchange(request, values)
        } catch (ex: FacebookException) {
          exchangeError = ex
        }
        if (https && generation != null) {
          val outcome = createResponseResult(request, processedValues, exchangeError)
          loginClient.withHttpsAttempt(this, generation) { completeResponse(outcome, processedValues) }
        } else {
          complete(processedValues, exchangeError)
        }
      }
    } else if (error == "access_denied" || error == "OAuthAccessDeniedException" ||
        errorCode == API_EC_DIALOG_CANCEL) {
      complete(null, FacebookOperationCanceledException())
    } else {
      val requestError = FacebookRequestError(errorCode, error, errorMessage)
      complete(null, FacebookServiceException(requestError, errorMessage))
    }
  }

  @Throws(JSONException::class)
  override fun putChallengeParam(param: JSONObject) {
    param.put(LoginLogger.EVENT_PARAM_CHALLENGE, expectedChallenge)
  }

  private fun validateChallengeParam(values: Bundle): Boolean {
    return try {
      val stateString = values.getString(ServerProtocol.DIALOG_PARAM_STATE) ?: return false
      val state = JSONObject(stateString)
      val challenge = state.getString(LoginLogger.EVENT_PARAM_CHALLENGE)
      challenge == expectedChallenge
    } catch (e: JSONException) {
      false
    }
  }

  override fun describeContents(): Int = 0

  internal constructor(source: Parcel) : super(source) {
    expectedChallenge = source.readString()
    validRedirectURI = source.readString().orEmpty()
  }

  override fun writeToParcel(dest: Parcel, flags: Int) {
    super.writeToParcel(dest, flags)
    dest.writeString(expectedChallenge)
    dest.writeString(validRedirectURI)
  }

  companion object {
    internal const val CUSTOM_TAB_REQUEST_CODE = 1
    private const val CHALLENGE_LENGTH = 20
    private const val API_EC_DIALOG_CANCEL = 4201
    const val OAUTH_DIALOG = "oauth"
    @JvmField var calledThroughLoggedOutAppSwitch = false
    @JvmField
    val CREATOR: Parcelable.Creator<CustomTabLoginMethodHandler> =
        object : Parcelable.Creator<CustomTabLoginMethodHandler> {
          override fun createFromParcel(source: Parcel): CustomTabLoginMethodHandler {
            return CustomTabLoginMethodHandler(source)
          }

          override fun newArray(size: Int): Array<CustomTabLoginMethodHandler?> {
            return arrayOfNulls(size)
          }
        }
  }
}
