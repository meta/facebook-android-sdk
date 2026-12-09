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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.LayoutRes
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.facebook.common.R
import com.facebook.internal.login.HttpsLoginAttempt

/**
 * This Fragment is a necessary part of the overall Facebook login process but is not meant to be
 * used directly.
 *
 * @see com.facebook.FacebookActivity
 */
open class LoginFragment : Fragment() {
  private var callingPackage: String? = null
  private var request: LoginClient.Request? = null
  lateinit var loginClient: LoginClient
    private set
  lateinit var launcher: ActivityResultLauncher<Intent>
    private set

  // The legacy CCT result and the native launcher are distinct channels. Each is launched at
  // most once per login host; keep its original binding through fallback and recreation.
  private var httpsCctLaunchGeneration: String? = null
  private var httpsNativeLaunchGeneration: String? = null
  private var nativeResultHost: FragmentActivity? = null
  // One trusted native result and its original launch binding; never saved across process death.
  private var deferredNativeResult: Pair<String?, ActivityResult>? = null

  internal fun bindHttpsCctLaunch(generation: String?) {
    httpsCctLaunchGeneration = generation
  }

  internal fun bindHttpsNativeLaunch(generation: String?) {
    httpsNativeLaunchGeneration = generation
  }

  private var progressBar: View? = null
  private val httpsHandler = Handler(Looper.getMainLooper())
  private var httpsTimeout: Runnable? = null
  private var httpsPendingView: View? = null

  /** Scoped HTTPS proof: an ambiguous child teardown is pending, with explicit Cancel and expiry. */
  private fun showHttpsPending() {
    val generation = loginClient.httpsRedirectGeneration ?: return
    val record = HttpsLoginAttempt.read(generation)
    if (record == null || loginClient.getCurrentHandler()?.let {
          loginClient.isHttpsCurrent(it, generation)
        } != true) {
      loginClient.cancelHttpsRedirect(generation)
      return
    }
    val root = view as? ViewGroup ?: return
    httpsPendingView?.let { root.removeView(it) }
    val pendingView = LinearLayout(root.context).apply {
      orientation = LinearLayout.VERTICAL
      val padding = resources.getDimensionPixelSize(R.dimen.com_facebook_https_login_pending_padding)
      setPadding(padding, padding, padding, padding)
      addView(TextView(context).apply {
        setText(R.string.com_facebook_https_login_pending)
      })
      addView(Button(context).apply {
        setText(R.string.com_facebook_https_login_cancel)
        setOnClickListener { loginClient.cancelHttpsRedirect(generation) }
      })
    }
    httpsPendingView = pendingView
    root.addView(pendingView)
    scheduleHttpsTimeout(generation, record.deadline)
  }

  /** Cancels at the attempt's deadline, which LVA's Continue may have renewed since. */
  private fun scheduleHttpsTimeout(generation: String, deadline: Long) {
    httpsTimeout?.let { httpsHandler.removeCallbacks(it) }
    val timeout = Runnable {
      val record = HttpsLoginAttempt.read(generation)
      if (record == null) loginClient.cancelHttpsRedirect(generation)
      else scheduleHttpsTimeout(generation, record.deadline)
    }
    httpsTimeout = timeout
    httpsHandler.postDelayed(timeout, (deadline - android.os.SystemClock.elapsedRealtime())
        .coerceAtLeast(0))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    @Suppress("DEPRECATION")
    val restoredLoginClient = savedInstanceState?.getParcelable<LoginClient>(SAVED_LOGIN_CLIENT)
    loginClient =
        if (restoredLoginClient != null) {
          restoredLoginClient.fragment = this
          restoredLoginClient
        } else {
          createLoginClient()
        }
    loginClient.onCompletedListener =
        LoginClient.OnCompletedListener { outcome -> onLoginClientCompleted(outcome) }
    val activity = activity ?: return
    initializeCallingPackage(activity)
    val intent = activity.intent
    if (intent != null) {
      val bundle = intent.getBundleExtra(REQUEST_KEY)
      if (bundle != null) {
        @Suppress("DEPRECATION")
        request = bundle.getParcelable(EXTRA_REQUEST)
      }
    }
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    val host = activity ?: return
    // Register once per host after registry restoration. AndroidX 1.2.0 view-owner unregister
    // drops pending results and request-code mappings, so registration must outlive the view.
    if (nativeResultHost !== host) {
      launcher = host.activityResultRegistry.register(
          NATIVE_LOGIN_RESULT_KEY, ActivityResultContracts.StartActivityForResult(), ::onNativeResult)
      nativeResultHost = host
    }
    viewLifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_START) {
        val pending = deferredNativeResult
        deferredNativeResult = null
        pending?.let { deliverNativeResult(it.first, it.second) }
      }
    })
  }

  override fun onDetach() {
    if (nativeResultHost != null) launcher.unregister()
    nativeResultHost = null
    super.onDetach()
  }

  private fun onNativeResult(result: ActivityResult) {
    val generation = httpsNativeLaunchGeneration
    if (!isAdded || viewLifecycleOwnerLiveData.value?.lifecycle?.currentState
        ?.isAtLeast(Lifecycle.State.STARTED) != true) {
      if (deferredNativeResult == null) deferredNativeResult = generation to result
      return
    }
    deliverNativeResult(generation, result)
  }

  private fun deliverNativeResult(generation: String?, result: ActivityResult) {
    if (generation != null) {
      onBoundHttpsResult(generation, LoginClient.getLoginRequestCode(), result.resultCode, result.data)
    } else if (loginClient.httpsRedirectGeneration == null) {
      if (result.resultCode == Activity.RESULT_OK) {
        loginClient.onActivityResult(LoginClient.getLoginRequestCode(), result.resultCode, result.data)
      } else {
        activity?.finish()
      }
    }
  }

  private fun onBoundHttpsResult(generation: String, requestCode: Int, resultCode: Int, data: Intent?) {
    if (generation != loginClient.httpsRedirectGeneration) return
    loginClient.onHttpsActivityResult(generation, requestCode, resultCode, data)
    showHttpsPending()
  }

  protected open fun createLoginClient(): LoginClient {
    return LoginClient(this)
  }

  override fun onDestroyView() {
    httpsPendingView?.let { (it.parent as? ViewGroup)?.removeView(it) }
    httpsPendingView = null
    progressBar = null
    super.onDestroyView()
  }

  override fun onDestroy() {
    deferredNativeResult = null
    httpsHandler.removeCallbacksAndMessages(null)
    loginClient.cancelCurrentHandler()
    completeAbandonedAndroidLvaLaunch()
    super.onDestroy()
  }

  // A system-initiated finish, such as the app icon clearing a single-task launcher's task, drops
  // the host's result, so the caller gets a bare cancel. An Android SDK LVA launch still pending
  // then ends here as a cancel: its record is cleared, so a late callback is rejected, and its
  // method completion is logged with the arm. The host is already finishing, so the completion
  // listener, which would set a result and finish it again, is dropped first.
  private fun completeAbandonedAndroidLvaLaunch() {
    val host = activity ?: return
    if (!host.isFinishing || host.isChangingConfigurations) {
      return
    }
    val pendingRequest = loginClient.pendingRequest ?: return
    if (pendingRequest.androidLvaLaunchState == null) {
      return
    }
    loginClient.onCompletedListener = null
    loginClient.complete(LoginClient.Result.createCancelResult(pendingRequest, null))
  }

  override fun onCreateView(
      inflater: LayoutInflater,
      container: ViewGroup?,
      savedInstanceState: Bundle?
  ): View? {
    val view = inflater.inflate(layoutResId, container, false)
    activity?.let { restoreAndroidLvaProvisionalResult(it, loginClient.pendingRequest) }
    progressBar = view.findViewById<View>(R.id.com_facebook_login_fragment_progress_bar)
    loginClient.backgroundProcessingListener =
        object : LoginClient.BackgroundProcessingListener {
          override fun onBackgroundProcessingStarted() {
            showSpinner()
          }

          override fun onBackgroundProcessingStopped() {
            hideSpinner()
          }
        }
    return view
  }

  @get:LayoutRes
  protected open val layoutResId: Int
    get() = R.layout.com_facebook_login_fragment

  // An activity's result doesn't survive its recreation, so the provisional result that identifies
  // a running Android SDK LVA launch is set again on every new host. This runs from onCreateView,
  // not onCreate: FacebookActivity retains this fragment, so a configuration change it doesn't
  // handle (locale, UI mode) recreates the host without calling onCreate again.
  private fun restoreAndroidLvaProvisionalResult(
      activity: Activity,
      pendingRequest: LoginClient.Request?
  ) {
    val state = pendingRequest?.androidLvaLaunchState ?: return
    val launchNonce = pendingRequest.androidLvaLaunchNonce ?: return
    activity.setResult(
        Activity.RESULT_CANCELED,
        AndroidLvaAttemptRecord.putResultExtras(Intent(), state, launchNonce))
  }

  private fun onLoginClientCompleted(outcome: LoginClient.Result) {
    httpsHandler.removeCallbacksAndMessages(null)
    request = null
    val resultCode =
        if (outcome.code == LoginClient.Result.Code.CANCEL) Activity.RESULT_CANCELED
        else Activity.RESULT_OK
    val bundle = Bundle()
    bundle.putParcelable(RESULT_KEY, outcome)
    val resultIntent = Intent()
    resultIntent.putExtras(bundle)

    val hostActivity = activity
    // The activity might be detached we will send a cancel result in onDetach
    if (isAdded && hostActivity != null) {
      hostActivity.setResult(resultCode, resultIntent)
      hostActivity.finish()
    }
  }

  override fun onResume() {
    super.onResume()

    // If the calling package is null, this generally means that the callee was started
    // with a launchMode of singleInstance. Unfortunately, Android does not allow a result
    // to be set when the callee is a singleInstance, so we log an error and return.
    if (callingPackage == null) {
      Log.e(TAG, NULL_CALLING_PKG_ERROR_MSG)
      activity?.finish()
      return
    }
    loginClient.resumeHttpsCompletion()
    loginClient.startOrContinueAuth(request)
    showHttpsPending()
  }

  override fun onPause() {
    super.onPause()
    val progressBar = view?.findViewById<View>(R.id.com_facebook_login_fragment_progress_bar)
    if (progressBar != null) {
      progressBar.visibility = View.GONE
    }
  }

  @Suppress("DEPRECATION")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    val generation = httpsCctLaunchGeneration
    if (generation != null && requestCode == CustomTabLoginMethodHandler.CUSTOM_TAB_REQUEST_CODE) {
      onBoundHttpsResult(generation, requestCode, resultCode, data)
    } else if (loginClient.httpsRedirectGeneration == null) {
      loginClient.onActivityResult(requestCode, resultCode, data)
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putParcelable(SAVED_LOGIN_CLIENT, loginClient)
  }

  private fun showSpinner() {
    progressBar?.visibility = View.VISIBLE
    onSpinnerShown()
  }

  private fun hideSpinner() {
    progressBar?.visibility = View.GONE
    onSpinnerHidden()
  }

  protected open fun onSpinnerShown() {}

  protected open fun onSpinnerHidden() {}

  private fun initializeCallingPackage(activity: Activity) {
    val componentName = activity.callingActivity ?: return
    callingPackage = componentName.packageName
  }

  companion object {
    internal const val RESULT_KEY = "com.facebook.LoginFragment:Result"
    const val REQUEST_KEY = "com.facebook.LoginFragment:Request"
    const val EXTRA_REQUEST = "request"
    private const val TAG = "LoginFragment"
    private const val NULL_CALLING_PKG_ERROR_MSG =
        "Cannot call LoginFragment with a null calling package. This can occur if the launchMode of the caller is singleInstance."
    private const val SAVED_LOGIN_CLIENT = "loginClient"
    private const val NATIVE_LOGIN_RESULT_KEY = "com.facebook.LoginFragment:NativeLoginResult"
  }
}
