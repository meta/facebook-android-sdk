/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.login

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.util.Base64
import android.view.View
import androidx.browser.customtabs.CustomTabsIntent
import androidx.fragment.app.Fragment
import androidx.test.core.app.ApplicationProvider
import com.facebook.AccessToken
import com.facebook.AuthenticationToken
import com.facebook.AuthenticationTokenClaims
import com.facebook.CallbackManager
import com.facebook.CustomTabActivity
import com.facebook.CustomTabMainActivity
import com.facebook.FacebookActivity
import com.facebook.FacebookAppLinkHandlingDisabledException
import com.facebook.FacebookAuthorizationException
import com.facebook.FacebookException
import com.facebook.FacebookCallback
import com.facebook.FacebookSdk
import com.facebook.FacebookTestCase
import com.facebook.GraphRequest
import com.facebook.GraphResponse
import com.facebook.common.R
import com.facebook.internal.AndroidLvaGate
import com.facebook.internal.security.OidcSecurityUtil
import com.facebook.internal.login.HttpsLoginAttempt
import com.facebook.internal.login.HttpsLoginLinkHandling
import com.facebook.internal.login.HttpsLoginRedirectActivity
import com.facebook.internal.login.HttpsLoginProviderTestHelper
import java.net.URLEncoder
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.json.JSONObject
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowLooper

/** Real SDK handlers and Fragment/Activity envelopes; all values are synthetic, with no startup/network. */
@Config(application = Application::class, shadows = [HttpsLoginProviderTestHelper::class])
class HttpsLoginBridgeTest : FacebookTestCase() {
  class ProbeClient(fragment: Fragment) : LoginClient(fragment) {
    fun install(request: Request, handler: LoginMethodHandler, handlerIndex: Int = 0) {
      pendingRequest = request
      handlersToTry = arrayOf(handler)
      setCurrentHandlerIndex(handlerIndex)
    }
  }

  class ProbeFragment : LoginFragment() {
    override fun createLoginClient(): LoginClient = ProbeClient(this)
  }

  class Host : FacebookActivity() {
    var nativeResultAfterSave: Int? = null

    override fun onSaveInstanceState(outState: Bundle) {
      super.onSaveInstanceState(outState)
      nativeResultAfterSave?.let {
        activityResultRegistry.dispatchResult(it, Activity.RESULT_CANCELED, null)
      }
    }

    override fun getFragment(): Fragment {
      supportFragmentManager.findFragmentByTag("test-login")?.let { return it }
      val fragment = ProbeFragment()
      @Suppress("DEPRECATION")
      fragment.retainInstance = true // Match the real FacebookActivity host across recreation.
      supportFragmentManager.beginTransaction()
          .add(R.id.com_facebook_fragment_container, fragment, "test-login").commitNow()
      return fragment
    }
  }

  /** Replaces only exchange transport; the native result/token factories remain real. */
  class ControlledCodeExchangeHandler(client: LoginClient) : NativeAppLoginMethodHandler(client) {
    override val nameForLogging = "katana_proxy_auth"
    val exchangeEntered = CountDownLatch(1)
    val releaseExchange = CountDownLatch(1)
    var exchangeRedirect: String? = null

    override fun tryAuthorize(request: LoginClient.Request): Int {
      val intent = Intent().setClassName("com.facebook.katana", "com.facebook.katana.ProxyAuth")
          .putExtra("https_redirect_uri", request.redirectURI)
          .putExtra("state", getClientState(request.authId))
      return if (tryIntent(intent, LoginClient.getLoginRequestCode())) 1 else 0
    }

    override fun processCodeExchange(request: LoginClient.Request, values: Bundle): Bundle {
      exchangeRedirect = codeExchangeRedirectUri() // Real preflight before the fake transport blocks.
      exchangeEntered.countDown()
      check(releaseExchange.await(5, TimeUnit.SECONDS)) { "Synthetic exchange was not released" }
      return Bundle(values).apply {
        putString("access_token", "exchanged-synthetic")
        putString("signed_request", "x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
      }
    }

    override fun describeContents(): Int = 0
  }

  /** Replace only exchange/key transport; real claims, RSA verification and token factories run. */
  @Implements(value = GraphRequest::class, isInAndroidSdk = false)
  class CodeExchangeTransport {
    @RealObject lateinit var request: GraphRequest

    @Implementation
    fun executeAndWait(): GraphResponse = GraphResponse(request, null, response.toString(), response)

    companion object {
      lateinit var response: JSONObject
    }
  }

  @Implements(value = OidcSecurityUtil::class, isInAndroidSdk = false)
  class SigningKeyTransport {
    companion object {
      lateinit var publicKey: String
      var entered = CountDownLatch(1)
      var release = CountDownLatch(1)
      val lookupThread = AtomicReference<Thread?>()

      @JvmStatic
      @Implementation
      fun getRawKeyFromEndPoint(kid: String): String {
        check(kid == "synthetic-https-key")
        lookupThread.set(Thread.currentThread())
        entered.countDown()
        check(release.await(5, TimeUnit.SECONDS)) { "Synthetic key lookup was not released" }
        return publicKey
      }
    }
  }

  private fun signedIdToken(nonce: String): String {
    val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    SigningKeyTransport.publicKey = "-----BEGIN PUBLIC KEY-----\n" +
        Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP) + "\n-----END PUBLIC KEY-----"
    val header = Base64.encodeToString(JSONObject().put("alg", "RS256").put("typ", "JWT")
        .put("kid", "synthetic-https-key").toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    val now = System.currentTimeMillis() / 1000
    val claims = AuthenticationTokenClaims("synthetic-jti", AuthenticationTokenTestUtil.ISS,
        AuthenticationTokenTestUtil.APP_ID, nonce, now + 3600, now,
        AuthenticationTokenTestUtil.SUB).toEnCodedString()
    val data = "$header.$claims"
    val signature = Signature.getInstance("SHA256withRSA").apply {
      initSign(keyPair.private)
      update(data.toByteArray(Charsets.UTF_8))
    }.sign()
    return "$data." + Base64.encodeToString(signature, Base64.URL_SAFE or Base64.NO_WRAP)
  }

  /** Bridge-only simulated API-31 toggle; typed service calls are tested separately without Robolectric. */
  @Implements(value = HttpsLoginLinkHandling::class, isInAndroidSdk = false)
  class LinkHandlingToggle {
    @Implementation
    fun isExplicitlyDisabled(context: Context, sdkInt: Int): Boolean = disabled

    companion object {
      var disabled = false
    }
  }

  /** Simulate Chrome unavailable at launch without replacing the SDK's fallback logic. */
  @Implements(value = CustomTabsIntent::class, isInAndroidSdk = false)
  class UnavailablePinnedChrome {
    @RealObject lateinit var browserIntent: CustomTabsIntent

    @Implementation
    fun launchUrl(context: Context, url: Uri) {
      if (browserIntent.intent.`package` == AndroidLvaEligibility.CHROME_PACKAGE) {
        throw ActivityNotFoundException("Pinned Chrome unavailable in test")
      }
      context.startActivity(Intent(browserIntent.intent).setData(url))
    }
  }

  private val callback = "https://example.com/login/callback"
  private val oldFields = mutableMapOf<String, Any?>()
  private var oldInitialized = false
  private var oldPrefetch = false
  private var oldToken: AccessToken? = null
  private var oldIdToken: AuthenticationToken? = null
  private var oldUserSettingsInitialized = false
  private var oldAutoLogValue: Any? = null
  private var oldManagerLogger: Any? = null
  private val managerLoggerClass = Class.forName("com.facebook.login.LoginManager\$LoginLoggerHolder")
  private val userSettingsClass = Class.forName("com.facebook.UserSettingsManager")
  private val work = mutableListOf<Runnable>()
  private val controllers = mutableListOf<ActivityController<Host>>()
  private lateinit var host: Host
  private lateinit var fragment: ProbeFragment
  private lateinit var client: ProbeClient
  private lateinit var request: LoginClient.Request
  private lateinit var handler: LoginMethodHandler
  private lateinit var launch: Intent
  private var launchRequestCode: Int = 0
  private lateinit var generation: String

  @Before
  fun initializeSyntheticSdk() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    for ((name, value) in mapOf("applicationContext" to context,
        "applicationId" to AuthenticationTokenTestUtil.APP_ID,
        "redirectURI" to "https://sdk-default.example/authorize",
        "executor" to Executor { work.add(it) })) {
      val field = FacebookSdk::class.java.getDeclaredField(name).apply { isAccessible = true }
      oldFields[name] = field.get(null)
      field.set(null, value)
    }
    val initialized = FacebookSdk::class.java.getDeclaredField("sdkInitialized")
        .apply { isAccessible = true }.get(null) as AtomicBoolean
    oldInitialized = initialized.getAndSet(true)
    oldPrefetch = FacebookSdk.hasCustomTabsPrefetching
    FacebookSdk.hasCustomTabsPrefetching = false
    // Bypass only startup in the synthetic fixture, not token/JWT factories or grants.
    val settingsInitialized = userSettingsClass.getDeclaredField("isInitialized")
        .apply { isAccessible = true }.get(null) as AtomicBoolean
    oldUserSettingsInitialized = settingsInitialized.getAndSet(true)
    val autoLog = userSettingsClass.getDeclaredField("autoLogAppEventsEnabledLocally")
        .apply { isAccessible = true }.get(null)
    val autoLogValue = autoLog.javaClass.getDeclaredField("value").apply { isAccessible = true }
    oldAutoLogValue = autoLogValue.get(autoLog)
    autoLogValue.set(autoLog, false)
    val managerLogger = managerLoggerClass.getDeclaredField("logger").apply { isAccessible = true }
    oldManagerLogger = managerLogger.get(null)
    managerLogger.set(null, mock<LoginLogger>())
    oldToken = AccessToken.getCurrentAccessToken()
    oldIdToken = AuthenticationToken.getCurrentAuthenticationToken()
    AccessToken.setCurrentAccessToken(null)
    AuthenticationToken.setCurrentAuthenticationToken(null)
    work.clear()
    HttpsLoginAttempt.resetForTests()
    resolve(Intent(Intent.ACTION_VIEW, Uri.parse(callback))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName),
        HttpsLoginRedirectActivity::class.java.name, context.packageName)
    resolve(Intent(Intent.ACTION_VIEW, Uri.parse("fb${AuthenticationTokenTestUtil.APP_ID}://authorize/")),
        CustomTabActivity::class.java.name, context.packageName)
    resolve(Intent(Intent.ACTION_VIEW, Uri.parse("fbconnect://cct.${context.packageName}")),
        CustomTabActivity::class.java.name, context.packageName)
    resolve(Intent().setClassName("com.facebook.katana", "com.facebook.katana.ProxyAuth"),
        "com.facebook.katana.ProxyAuth", "com.facebook.katana")
  }

  private fun resolve(intent: Intent, name: String, pkg: String) {
    val context = ApplicationProvider.getApplicationContext<Context>()
    shadowOf(context.packageManager).addResolveInfoForIntent(intent, ResolveInfo().apply {
      isDefault = true
      activityInfo = ActivityInfo().apply { this.name = name; packageName = pkg; exported = true }
    })
  }

  @After
  fun restore() {
    // A cold-host test may deliberately turn this off; restore fixture mode before cache cleanup.
    (FacebookSdk::class.java.getDeclaredField("sdkInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(true)
    controllers.forEach { it.destroy() }
    HttpsLoginAttempt.resetForTests()
    AccessToken.setCurrentAccessToken(oldToken)
    AuthenticationToken.setCurrentAuthenticationToken(oldIdToken)
    managerLoggerClass.getDeclaredField("logger").apply { isAccessible = true }.set(null, oldManagerLogger)
    val autoLog = userSettingsClass.getDeclaredField("autoLogAppEventsEnabledLocally")
        .apply { isAccessible = true }.get(null)
    autoLog.javaClass.getDeclaredField("value").apply { isAccessible = true }.set(autoLog, oldAutoLogValue)
    (userSettingsClass.getDeclaredField("isInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(oldUserSettingsInitialized)
    FacebookSdk.hasCustomTabsPrefetching = oldPrefetch
    oldFields.forEach { (name, value) ->
      FacebookSdk::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, value)
    }
    (FacebookSdk::class.java.getDeclaredField("sdkInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(oldInitialized)
    work.clear() // Never execute Profile/key/token/SDK network work in these framework tests.
    LinkHandlingToggle.disabled = false
  }

  private fun prepareHost() {
    val controller = Robolectric.buildActivity(Host::class.java, Intent())
    val context = ApplicationProvider.getApplicationContext<Context>()
    shadowOf(controller.get()).setCallingActivity(ComponentName(context.packageName, "SyntheticCaller"))
    controller.create().start()
    controllers.add(controller)
    host = controller.get()
    fragment = host.currentFragment as ProbeFragment
    client = fragment.loginClient as ProbeClient
    LoginClient::class.java.getDeclaredField("loginLogger").apply { isAccessible = true }
        .set(client, mock<LoginLogger>())
  }

  private fun arm(native: Boolean = false, https: Boolean = true, controlledExchange: Boolean = false) {
    prepareHost()
    request = LoginClient.Request(LoginBehavior.NATIVE_WITH_FALLBACK, setOf("public_profile"),
        DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
        "overrideable-logger-id", nonce = UUID.randomUUID().toString(),
        redirectURI = if (https) callback else null)
    handler = when {
      controlledExchange -> ControlledCodeExchangeHandler(client)
      native -> KatanaProxyLoginMethodHandler(client)
      else -> CustomTabLoginMethodHandler(client)
    }
    client.install(request, handler)
    assertThat(handler.tryAuthorize(request)).isEqualTo(1)
    val started = shadowOf(host).nextStartedActivityForResult
    launch = started.intent
    launchRequestCode = started.requestCode
    if (https) generation = checkNotNull(client.httpsRedirectGeneration)
    work.clear() // Drop queued LVA/gatekeeper refresh; these tests never execute SDK metadata work.
  }

  private fun state(): String = if (handler is CustomTabLoginMethodHandler) {
    checkNotNull(launch.getBundleExtra(CustomTabMainActivity.EXTRA_PARAMS)?.getString("state"))
  } else checkNotNull(launch.getStringExtra("state"))

  private fun raw(fields: String = "access_token=synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9") =
      callback + "?state=" + URLEncoder.encode(state(), "UTF-8") + "&" + fields

  private fun deliver(fields: String = "access_token=synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9") {
    acceptReservedDelivery(reserveDelivery(fields))
  }

  private fun reserveDelivery(fields: String): Intent = reserveHttpsUrl(raw(fields))

  private fun reserveHttpsUrl(url: String): Intent {
    val incoming = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    val receiver = Robolectric.buildActivity(HttpsLoginRedirectActivity::class.java, incoming).create()
    try {
      val forward = shadowOf(receiver.get()).nextStartedActivity
      assertThat(forward?.component)
          .describedAs("The HTTPS receiver must forward the result to the active login host")
          .isEqualTo(host.componentName)
      assertThat(incoming.data).isNull()
      return checkNotNull(forward)
    } finally {
      receiver.destroy()
    }
  }

  private fun acceptReservedDelivery(forward: Intent) {
    controllers.last().newIntent(forward)
    assertThat(forward.extras).isNull()
  }

  @Suppress("DEPRECATION")
  private fun outcome(): LoginClient.Result =
      checkNotNull(shadowOf(host).resultIntent.getParcelableExtra(LoginFragment.RESULT_KEY))

  private fun trackCompletions(): MutableList<LoginClient.Result> {
    val results = mutableListOf<LoginClient.Result>()
    val original = checkNotNull(client.onCompletedListener)
    client.onCompletedListener = LoginClient.OnCompletedListener {
      results.add(it)
      original.onCompleted(it) // Keep the real Fragment result envelope and host finish.
    }
    return results
  }

  private fun appEvents(): List<String> {
    val events = mutableListOf<String>()
    val manager = LoginManager()
    val callbacks = CallbackManager.Factory.create()
    manager.registerCallback(callbacks, object : FacebookCallback<LoginResult> {
      override fun onSuccess(result: LoginResult) { events.add("success") }
      override fun onCancel() { events.add("cancel") }
      override fun onError(error: com.facebook.FacebookException) { events.add("error") }
    })
    callbacks.onActivityResult(LoginClient.getLoginRequestCode(),
        shadowOf(host).resultCode, shadowOf(host).resultIntent)
    return events
  }

  private fun appErrorsAfterSerialization(result: LoginClient.Result): List<FacebookException> {
    val intent = Intent().putExtra(LoginFragment.RESULT_KEY, result)
    val written = Parcel.obtain()
    val bytes = try {
      intent.writeToParcel(written, 0)
      written.marshall()
    } finally {
      written.recycle()
    }
    val read = Parcel.obtain()
    val restored = try {
      read.unmarshall(bytes, 0, bytes.size)
      read.setDataPosition(0)
      Intent.CREATOR.createFromParcel(read)
    } finally {
      read.recycle()
    }
    val errors = mutableListOf<FacebookException>()
    val callbacks = CallbackManager.Factory.create()
    LoginManager().registerCallback(callbacks, object : FacebookCallback<LoginResult> {
      override fun onSuccess(result: LoginResult) = throw AssertionError("Expected onError")
      override fun onCancel() = throw AssertionError("Expected onError")
      override fun onError(error: FacebookException) { errors.add(error) }
    })
    assertThat(callbacks.onActivityResult(LoginClient.getLoginRequestCode(), Activity.RESULT_OK, restored))
        .isTrue()
    return errors
  }

  @Test
  fun `disabled links error type depends on the serialized code not diagnostic text`() {
    prepareHost()
    request = LoginClient.Request(LoginBehavior.WEB_ONLY, setOf("public_profile"),
        DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
        "typed-error", redirectURI = callback)
    for (message in listOf("App-provided replacement diagnostic", "", null)) {
      val result = LoginClient.Result.createErrorResult(request, null, message,
          LoginClient.ERROR_CODE_APP_LINK_HANDLING_DISABLED)
      val errors = appErrorsAfterSerialization(result)
      assertThat(errors).hasSize(1)
      assertThat(errors.single()).isInstanceOf(FacebookAppLinkHandlingDisabledException::class.java)
    }
    for (code in listOf(null, "sdk_unrecognized_error", "190")) {
      val result = LoginClient.Result.createErrorResult(request, "HTTPS login unavailable",
          "Android 'Open supported links' is off for this app.", code)
      val errors = appErrorsAfterSerialization(result)
      assertThat(errors).hasSize(1)
      assertThat(errors.single().javaClass).isEqualTo(FacebookAuthorizationException::class.java)
      assertThat(errors.single().message).isEqualTo(result.errorMessage)
    }
  }

  private fun rejectHttps(url: String) {
    // Robolectric's started-activity queue is application-wide; discard the earlier login launch.
    while (shadowOf(host).nextStartedActivity != null) { }
    val incoming = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    val receiver = Robolectric.buildActivity(HttpsLoginRedirectActivity::class.java, incoming).create()
    assertThat(incoming.data).isNull()
    assertThat(incoming.extras).isNull()
    assertThat(shadowOf(receiver.get()).nextStartedActivity).isNull()
    receiver.destroy()
  }

  @Test
  @Config(shadows = [LinkHandlingToggle::class])
  fun `explicitly disabled supported links stops HTTPS native and CCT before launch prefetch or fallback`() {
    LinkHandlingToggle.disabled = true
    FacebookSdk.hasCustomTabsPrefetching = true
    for (native in listOf(false, true)) {
      prepareHost()
      request = LoginClient.Request(LoginBehavior.NATIVE_WITH_FALLBACK, setOf("public_profile"),
          DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
          "link-handling", redirectURI = callback)
      handler = if (native) spy(KatanaProxyLoginMethodHandler(client))
          else spy(CustomTabLoginMethodHandler(client))
      val fallback = mock<LoginMethodHandler>()
      whenever(fallback.nameForLogging).thenReturn("fallback")
      whenever(fallback.tryAuthorize(request)).thenReturn(1)
      client.install(request, handler, handlerIndex = -1)
      client.handlersToTry = arrayOf(handler, fallback)
      val results = trackCompletions()
      work.clear()
      client.tryNextHandler()
      verify(handler, never()).tryAuthorize(request)
      verify(fallback, never()).tryAuthorize(request)
      assertThat(shadowOf(host).nextStartedActivityForResult).isNull()
      assertThat(work).isEmpty()
      assertThat(results).hasSize(1)
      assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.ERROR)
      assertThat(outcome().request).isSameAs(request)
      assertThat(outcome().errorMessage).contains("Open supported links", "Android Settings", "retry")
          .doesNotContain(callback)
      assertThat(client.pendingRequest).isNull()
      assertThat(client.httpsRedirectGeneration).isNull()
      assertThat(appEvents()).containsExactly("error")
      assertThat(outcome().errorCode).isEqualTo(LoginClient.ERROR_CODE_APP_LINK_HANDLING_DISABLED)
      val errors = appErrorsAfterSerialization(outcome())
      assertThat(errors).hasSize(1)
      assertThat(errors.single()).isInstanceOf(FacebookAppLinkHandlingDisabledException::class.java)
          .isInstanceOf(FacebookAuthorizationException::class.java)
      assertThat(errors.single().message).isEqualTo(outcome().errorMessage)
      work.clear()
    }
  }

  @Test
  @Config(shadows = [LinkHandlingToggle::class])
  fun `supported links policy leaves allowed HTTPS legacy Instagram and GetToken delegation unchanged`() {
    for (scenario in listOf("allowed-https", "legacy", "instagram", "get-token")) {
      LinkHandlingToggle.disabled = scenario != "allowed-https"
      prepareHost()
      request = LoginClient.Request(LoginBehavior.NATIVE_WITH_FALLBACK, setOf("public_profile"),
          DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
          "link-handling", targetApp = if (scenario == "instagram") LoginTargetApp.INSTAGRAM
              else LoginTargetApp.FACEBOOK,
          redirectURI = if (scenario == "legacy") "fb123://authorize/" else callback)
      handler = if (scenario == "get-token") mock<GetTokenLoginMethodHandler>()
          else mock<CustomTabLoginMethodHandler>()
      whenever(handler.tryAuthorize(request)).thenReturn(1)
      whenever(handler.nameForLogging).thenReturn("scope-control")
      client.install(request, handler)
      val results = trackCompletions()
      assertThat(client.tryCurrentHandler()).isTrue()
      verify(handler).tryAuthorize(request)
      assertThat(results).isEmpty()
      work.clear()
    }
  }

  @Test
  @Config(shadows = [LinkHandlingToggle::class])
  fun `manifest receiver error takes precedence over disabled supported links`() {
    LinkHandlingToggle.disabled = true
    val context = ApplicationProvider.getApplicationContext<Context>()
    val receiver = Intent(Intent.ACTION_VIEW, Uri.parse(callback))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)
    shadowOf(context.packageManager).setResolveInfosForIntent(receiver, emptyList())
    prepareHost()
    request = LoginClient.Request(LoginBehavior.WEB_ONLY, setOf("public_profile"),
        DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
        "link-handling", redirectURI = callback)
    handler = CustomTabLoginMethodHandler(client)
    client.install(request, handler)
    assertThat(client.tryCurrentHandler()).isTrue()
    assertThat(outcome().errorMessage).contains("HttpsLoginRedirectActivity")
        .doesNotContain("Open supported links")
  }

  @Test
  fun `Facebook HTTPS receiver preflight does not change Instagram handler selection`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val receiverIntent = Intent(Intent.ACTION_VIEW, Uri.parse(callback))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)
    shadowOf(context.packageManager).setResolveInfosForIntent(receiverIntent, emptyList())
    prepareHost()
    request = LoginClient.Request(LoginBehavior.WEB_ONLY, setOf("public_profile"),
        DefaultAudience.FRIENDS, "rerequest", AuthenticationTokenTestUtil.APP_ID,
        "receiver-validation", targetApp = LoginTargetApp.INSTAGRAM, redirectURI = callback)
    val igHandler = mock<CustomTabLoginMethodHandler>()
    whenever(igHandler.tryAuthorize(request)).thenReturn(1)
    whenever(igHandler.nameForLogging).thenReturn("custom_tab")
    client.install(request, igHandler)
    val completions = trackCompletions()
    assertThat(client.tryCurrentHandler()).isTrue()
    verify(igHandler).tryAuthorize(request)
    assertThat(completions).isEmpty()
  }

  @Test
  fun `valid HTTPS and legacy receiver setups still launch their requested handlers`() {
    for (native in listOf(false, true)) {
      for (https in listOf(true, false)) {
        prepareHost()
        request = LoginClient.Request(
            if (native) LoginBehavior.KATANA_ONLY else LoginBehavior.WEB_ONLY,
            setOf("public_profile"), DefaultAudience.FRIENDS, "rerequest",
            AuthenticationTokenTestUtil.APP_ID, "receiver-validation",
            redirectURI = if (https) callback else null)
        handler = if (native) KatanaProxyLoginMethodHandler(client)
            else CustomTabLoginMethodHandler(client)
        client.install(request, handler)
        val completions = trackCompletions()
        assertThat(client.tryCurrentHandler()).isTrue()
        val started = shadowOf(host).nextStartedActivityForResult
        assertThat(started.intent.component?.className).isEqualTo(
            if (native) "com.facebook.katana.ProxyAuth" else CustomTabMainActivity::class.java.name)
        assertThat(client.httpsRedirectGeneration != null).isEqualTo(https)
        assertThat(completions).isEmpty()
        client.cancelCurrentHandler()
        work.clear()
      }
    }
  }

  @Test
  fun `invalid HTTPS receiver prevents CCT launch even when a legacy receiver remains`() {
    rejectInvalidReceiver(native = false)
  }

  @Test
  fun `invalid HTTPS receiver prevents native launch even when a legacy receiver remains`() {
    rejectInvalidReceiver(native = true)
  }

  private fun rejectInvalidReceiver(native: Boolean) {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pm = shadowOf(context.packageManager)
    val receiverIntent = Intent(Intent.ACTION_VIEW, Uri.parse(callback))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)
    val legacyUris = listOf("fb${AuthenticationTokenTestUtil.APP_ID}://authorize/",
        "fbconnect://cct.${context.packageName}")
    for (legacy in listOf(true, false)) {
      for (receiver in listOf("missing", "private", "wrong-path")) {
        pm.setResolveInfosForIntent(receiverIntent, emptyList())
        if (receiver == "private") {
          pm.setResolveInfosForIntent(receiverIntent, listOf(ResolveInfo().apply {
            isDefault = true
            activityInfo = ActivityInfo().apply {
              name = HttpsLoginRedirectActivity::class.java.name
              packageName = context.packageName
              exported = false
            }
          }))
        } else if (receiver == "wrong-path") {
          resolve(Intent(receiverIntent).setData(Uri.parse("https://example.com/other")),
              HttpsLoginRedirectActivity::class.java.name, context.packageName)
        }
        for (uri in legacyUris) {
          val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
          pm.setResolveInfosForIntent(intent, emptyList())
          if (legacy) resolve(intent, CustomTabActivity::class.java.name, context.packageName)
        }
        prepareHost()
        request = LoginClient.Request(
            if (native) LoginBehavior.KATANA_ONLY else LoginBehavior.WEB_ONLY,
            setOf("public_profile"), DefaultAudience.FRIENDS, "rerequest",
            AuthenticationTokenTestUtil.APP_ID, "receiver-validation", redirectURI = callback)
        handler = if (native) KatanaProxyLoginMethodHandler(client)
            else CustomTabLoginMethodHandler(client)
        client.install(request, handler, handlerIndex = -1)
        client.handlersToTry = arrayOf(handler,
            if (native) CustomTabLoginMethodHandler(client) else KatanaProxyLoginMethodHandler(client))
        val completions = trackCompletions()
        client.tryNextHandler()
        assertThat(shadowOf(host).nextStartedActivityForResult)
            .describedAs("$receiver receiver, legacy=$legacy, native=$native")
            .isNull()
        assertThat(completions).hasSize(1)
        assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.ERROR)
        assertThat(outcome().request).isSameAs(request)
        assertThat(outcome().token).isNull()
        assertThat(outcome().errorMessage).contains("HttpsLoginRedirectActivity")
        assertThat(client.httpsRedirectGeneration).isNull()
        assertThat(client.pendingRequest).isNull()
        assertThat(appEvents()).containsExactly("error")
        work.clear() // Do not execute SDK metadata/network work in the fixture.
      }
    }
  }

  @Test
  @Config(shadows = [CodeExchangeTransport::class, SigningKeyTransport::class])
  fun `HTTPS code exchange verifies real ID tokens off main and rejects cancelled or superseded results`() {
    for (native in listOf(false, true)) {
      for (transition in listOf("live", "cancel", "supersede", "invalid-signature")) {
        AccessToken.setCurrentAccessToken(null)
        AuthenticationToken.setCurrentAuthenticationToken(null)
        arm(native = native)
        val originalClient = client
        val originalHost = host
        val originalRequest = request
        val originalGeneration = generation
        val results = trackCompletions()
        val token = signedIdToken(request.nonce)
        CodeExchangeTransport.response = JSONObject().put("access_token", "exchanged-synthetic")
            .put("id_token", token)
        SigningKeyTransport.entered = CountDownLatch(1)
        SigningKeyTransport.release = CountDownLatch(1)
        SigningKeyTransport.lookupThread.set(null)
        deliver("code=synthetic-code&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
        val exchange = work.single()
        work.clear()
        val failure = AtomicReference<Throwable?>()
        val worker = Thread {
          try { exchange.run() } catch (error: Throwable) { failure.set(error) }
        }
        shadowOf(Looper.getMainLooper()).pause()
        worker.start()
        try {
          assertThat(SigningKeyTransport.entered.await(1, TimeUnit.SECONDS))
              .describedAs("key lookup stays on exchange worker: native=$native, $transition").isTrue()
          assertThat(SigningKeyTransport.lookupThread.get()).isSameAs(worker)
          var mainResponsive = false
          Handler(Looper.getMainLooper()).post { mainResponsive = true }
          ShadowLooper.idleMainLooper()
          assertThat(mainResponsive).isTrue()
          assertThat(SigningKeyTransport.release.count).isEqualTo(1L)
          assertThat(results).isEmpty()
          when (transition) {
            "cancel" -> originalClient.cancelHttpsRedirect(originalGeneration)
            "supersede" -> arm(native = native)
            "invalid-signature" -> SigningKeyTransport.publicKey = AuthenticationTokenTestUtil.PUBLIC_KEY_STRING
          }
        } finally {
          SigningKeyTransport.release.countDown()
          worker.join(5000)
        }
        assertThat(worker.isAlive).isFalse()
        assertThat(failure.get()).isNull()
        ShadowLooper.idleMainLooper()
        if (transition == "live") {
          assertThat(results).hasSize(1)
          assertThat(results.single().request).isSameAs(originalRequest)
          assertThat(results.single().authenticationToken?.token).isEqualTo(token)
          assertThat(appEvents()).containsExactly("success")
          assertThat(AuthenticationToken.getCurrentAuthenticationToken()?.token).isEqualTo(token)
        } else {
          assertThat(AccessToken.getCurrentAccessToken()).isNull()
          assertThat(AuthenticationToken.getCurrentAuthenticationToken()).isNull()
          assertThat(originalHost.getSharedPreferences(
              "com.facebook.login.AuthorizationClient.WebViewAuthHandler.TOKEN_STORE_KEY",
              Context.MODE_PRIVATE).getString("TOKEN", null)).isNull()
          if (transition == "cancel") {
            assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
          } else if (transition == "invalid-signature") {
            assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.ERROR)
            assertThat(results.single().request).isSameAs(originalRequest)
            assertThat(appEvents()).containsExactly("error")
          } else {
            assertThat(results).isEmpty()
            assertThat(originalHost.isFinishing).isFalse()
            assertThat(client.pendingRequest).isSameAs(request)
            assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
          }
        }
        originalHost.getSharedPreferences(
            "com.facebook.login.AuthorizationClient.WebViewAuthHandler.TOKEN_STORE_KEY",
            Context.MODE_PRIVATE).edit().clear().commit()
        work.clear()
      }
    }
  }

  @Test
  fun `successful exchange arriving after cancellation or supersession has no stale effects`() {
    // The live control proves that the fake transport still uses real native token/result factories.
    for (transition in listOf("live", "cancel", "supersede")) {
      AccessToken.setCurrentAccessToken(null)
      arm(controlledExchange = true)
      val originalHost = host
      val originalClient = client
      val originalRequest = request
      val originalGeneration = generation
      val originalResults = trackCompletions()
      val exchangeHandler = handler as ControlledCodeExchangeHandler
      deliver("code=synthetic-code")
      assertThat(work).hasSize(1)
      val exchange = work.single()
      work.clear()
      val failure = AtomicReference<Throwable?>()
      val worker = Thread {
        try { exchange.run() } catch (error: Throwable) { failure.set(error) }
      }
      var replacementResults: MutableList<LoginClient.Result>? = null
      worker.start()
      try {
        assertThat(exchangeHandler.exchangeEntered.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(exchangeHandler.exchangeRedirect).isEqualTo(callback)
        when (transition) {
          "cancel" -> originalClient.cancelHttpsRedirect(originalGeneration)
          "supersede" -> {
            arm(native = true)
            replacementResults = trackCompletions()
            assertThat(generation).isNotEqualTo(originalGeneration)
          }
        }
      } finally {
        exchangeHandler.releaseExchange.countDown()
        worker.join(5000)
      }
      assertThat(worker.isAlive).isFalse()
      assertThat(failure.get()).isNull()
      ShadowLooper.idleMainLooper()
      if (transition == "live") {
        assertThat(originalResults).hasSize(1)
        assertThat(outcome().request).isSameAs(originalRequest)
        assertThat(outcome().token?.token).isEqualTo("exchanged-synthetic")
        assertThat(appEvents()).containsExactly("success")
        assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo("exchanged-synthetic")
      } else {
        assertThat(AccessToken.getCurrentAccessToken()).isNull()
        if (transition == "cancel") {
          assertThat(originalResults).hasSize(1)
          assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
          assertThat(appEvents()).containsExactly("cancel")
          assertThat(HttpsLoginAttempt.read(originalGeneration)).isNull()
        } else {
          assertThat(originalResults).isEmpty()
          assertThat(originalHost.isFinishing).isFalse()
          assertThat(client.pendingRequest).isSameAs(request)
          assertThat(HttpsLoginAttempt.read(generation)?.phase)
              .isEqualTo(HttpsLoginAttempt.Phase.WAITING)
          originalClient.cancelHttpsRedirect(originalGeneration)
          assertThat(originalResults).hasSize(1)
          assertThat(HttpsLoginAttempt.read(generation)).isNotNull()
          deliver()
          assertThat(checkNotNull(replacementResults)).hasSize(1)
          assertThat(outcome().request).isSameAs(request)
          assertThat(appEvents()).containsExactly("success")
          assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo("synthetic")
        }
      }
    }
  }

  private fun recreateHost() {
    val controller = controllers.last()
    controller.resume().visible()
    val configuration = Configuration(host.resources.configuration).apply {
      val nightMode = if (uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
          Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
      uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
    }
    controller.configurationChange(configuration)
    host = controller.get()
    fragment = host.currentFragment as ProbeFragment
    client = fragment.loginClient as ProbeClient
  }

  @Test
  fun `parcelled explicit CCT callback survives host recreation and completes only a live attempt`() {
    arm()
    assertThat(request.redirectURI).isNotEqualTo(FacebookSdk.getRedirectURI())
    val parcel = android.os.Parcel.obtain()
    val restored: CustomTabLoginMethodHandler
    try {
      handler.writeToParcel(parcel, 0)
      val bytes = parcel.marshall()
      parcel.unmarshall(bytes, 0, bytes.size)
      parcel.setDataPosition(0)
      restored = CustomTabLoginMethodHandler.CREATOR.createFromParcel(parcel)
    } finally { parcel.recycle() }
    restored.loginClient = client
    client.install(request, restored)
    handler = restored
    assertThat(CustomTabLoginMethodHandler::class.java.getDeclaredMethod("getRedirectUrl")
        .apply { isAccessible = true }.invoke(restored)).isEqualTo(callback)
    val results = trackCompletions()
    recreateHost()
    deliver()
    assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.SUCCESS)
    assertThat(appEvents()).containsExactly("success")
  }

  @Test
  fun `native result in the same host view gap keeps its original registry request code`() {
    arm(native = true)
    val results = trackCompletions()
    host.supportFragmentManager.beginTransaction().detach(fragment).commitNow()
    assertThat(host.activityResultRegistry.dispatchResult(launchRequestCode, Activity.RESULT_CANCELED, null))
        .isTrue()
    assertThat(results).isEmpty()
    host.supportFragmentManager.beginTransaction().attach(fragment).commitNow()
    assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
  }

  @Test
  fun `native result after host save snapshot survives retained fragment recreation`() {
    arm(native = true)
    val originalFragment = fragment
    val results = trackCompletions()
    host.nativeResultAfterSave = launchRequestCode
    recreateHost()
    assertThat(fragment).isSameAs(originalFragment)
    assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
    assertThat(appEvents()).containsExactly("cancel")
  }

  @Test
  fun `HTTPS description-only OAuth errors already reach the normal app error callback`() {
    for (native in listOf(false, true)) {
      arm(native = native)
      val results = trackCompletions()
      deliver("error_description=synthetic-denial")
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.ERROR)
      assertThat(results.single().errorMessage).contains("synthetic-denial")
      assertThat(appEvents()).containsExactly("error")
      assertThat(work).isEmpty()
    }
  }

  @Test
  fun `bound native Back still cancels after host recreation`() {
    arm(native = true)
    val originalFragment = fragment
    val results = trackCompletions()
    recreateHost()
    assertThat(fragment).isSameAs(originalFragment)
    assertThat(host.activityResultRegistry.dispatchResult(launchRequestCode, Activity.RESULT_CANCELED, null)).isTrue()
    assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
    assertThat(appEvents()).containsExactly("cancel")
  }

  @Test
  fun `configuration recreation retains the owning client and completes on the new host`() {
    arm(native = true)
    val originalHost = host
    val originalFragment = fragment
    val originalClient = client
    val originalRequest = request
    val results = trackCompletions()
    recreateHost()
    assertThat(host).isNotSameAs(originalHost)
    assertThat(fragment).isSameAs(originalFragment)
    assertThat(client).isSameAs(originalClient)
    assertThat(client.activity).isSameAs(host)
    assertThat(client.pendingRequest).isSameAs(originalRequest)
    assertThat(host.isFinishing).isFalse()
    assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
    deliver()
    assertThat(results).hasSize(1)
    assertThat(host.isFinishing).isTrue()
    assertThat(outcome().request).isSameAs(originalRequest)
    assertThat(appEvents()).containsExactly("success")
    assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo("synthetic")
  }

  @Test
  fun `native Activity Result and HTTPS receipt produce one outcome in either order`() {
    for (httpsFirst in listOf(false, true)) {
      AccessToken.setCurrentAccessToken(null)
      arm(native = true)
      val results = trackCompletions()
      val httpsUrl = raw("access_token=https-synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
      val nativeResult = Intent().putExtra("access_token", "native-synthetic")
          .putExtra("signed_request", "x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
      if (httpsFirst) {
        deliver("access_token=https-synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
        shadowOf(host).receiveResult(launch, Activity.RESULT_OK, nativeResult)
      } else {
        shadowOf(host).receiveResult(launch, Activity.RESULT_OK, nativeResult)
        rejectHttps(httpsUrl)
      }
      assertThat(results).hasSize(1)
      assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.SUCCESS)
      val winner = if (httpsFirst) "https-synthetic" else "native-synthetic"
      assertThat(outcome().token?.token).isEqualTo(winner)
      assertThat(appEvents()).containsExactly("success")
      assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo(winner)
      assertThat(HttpsLoginAttempt.read(generation)).isNull()
    }
  }

  @Test
  fun `HTTPS denial or cancellation is terminal and a fresh retry rejects the old callback`() {
    for (error in listOf("error=access_denied", "error_code=4201")) {
      AccessToken.setCurrentAccessToken(null)
      arm()
      val cancelledGeneration = generation
      val staleUrl = raw()
      val cancellations = trackCompletions()
      deliver(error)
      assertThat(cancellations).hasSize(1)
      assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
      assertThat(appEvents()).containsExactly("cancel")
      assertThat(AccessToken.getCurrentAccessToken()).isNull()
      assertThat(HttpsLoginAttempt.read(cancelledGeneration)).isNull()
      arm()
      val retry = trackCompletions()
      rejectHttps(staleUrl)
      assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
      deliver()
      assertThat(retry).hasSize(1)
      assertThat(outcome().request).isSameAs(request)
      assertThat(appEvents()).containsExactly("success")
      assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo("synthetic")
    }
  }

  @Test
  fun `CCT uses the SDK HTTPS receiver when no compatible legacy return is available`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    resolve(Intent(Intent.ACTION_VIEW, Uri.parse("fb${AuthenticationTokenTestUtil.APP_ID}://authorize/"))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE),
        "com.other.app.CallbackActivity", "com.other.app")
    resolve(Intent(Intent.ACTION_VIEW, Uri.parse("fbconnect://cct.${context.packageName}"))
        .addCategory(Intent.CATEGORY_DEFAULT).addCategory(Intent.CATEGORY_BROWSABLE),
        "com.other.app.CallbackActivity", "com.other.app")
    assertThat(com.facebook.internal.CustomTabUtils.getValidRedirectURI(
        "fb${AuthenticationTokenTestUtil.APP_ID}://authorize/")).isEmpty()
    arm()
    assertThat(launch.getBundleExtra(CustomTabMainActivity.EXTRA_PARAMS)?.getString("redirect_uri"))
        .isEqualTo(callback)
    deliver()
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.SUCCESS)
  }

  @Test
  fun `Custom Tab back cancels once and an old result cannot cancel a fresh host`() {
    arm()
    val oldHost = host
    val oldFragment = fragment
    val oldUrl = raw()
    val cancellations = trackCompletions()
    val tab = Robolectric.buildActivity(CustomTabMainActivity::class.java, launch).create().resume()
    tab.pause().resume() // The wrapper sends an empty RESULT_CANCELED on return without a URL.
    val result = shadowOf(tab.get())
    assertThat(result.resultCode).isEqualTo(Activity.RESULT_CANCELED)
    oldFragment.onActivityResult(1, result.resultCode, result.resultIntent)
    assertThat(cancellations.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
    assertThat(appEvents()).containsExactly("cancel")
    assertThat(oldHost.isFinishing).isTrue()
    rejectHttps(oldUrl)

    arm()
    assertThat(host).isNotSameAs(oldHost)
    oldFragment.onActivityResult(1, result.resultCode, result.resultIntent)
    assertThat(cancellations).hasSize(1)
    assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
    deliver()
    assertThat(appEvents()).containsExactly("success")
    tab.destroy()
  }

  @Test
  fun `native Back cancels the bound launch once without the pending screen button`() {
    arm(native = true)
    val lateUrl = raw()
    val cancellations = trackCompletions()
    shadowOf(host).receiveResult(launch, Activity.RESULT_CANCELED, null)
    host.activityResultRegistry.dispatchResult(launchRequestCode, Activity.RESULT_CANCELED, null)
    assertThat(cancellations.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
    assertThat(appEvents()).containsExactly("cancel")
    assertThat(HttpsLoginAttempt.read(generation)).isNull()
    rejectHttps(lateUrl)
  }

  @Test
  fun `receiver reservation wins over empty child results before host dispatch`() {
    for (native in listOf(false, true)) {
      AccessToken.setCurrentAccessToken(null)
      arm(native = native)
      val results = trackCompletions()
      val forward = reserveDelivery("access_token=synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
      assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.DELIVERED)
      if (native) shadowOf(host).receiveResult(launch, Activity.RESULT_CANCELED, null)
      else fragment.onActivityResult(1, Activity.RESULT_CANCELED, null)
      assertThat(results).isEmpty()
      acceptReservedDelivery(forward)
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.SUCCESS)
      assertThat(appEvents()).containsExactly("success")
    }
  }

  @Test
  fun `late native result cannot affect same-host CCT fallback or its next handler`() {
    arm(native = true)
    val oldLaunch = launch
    val nativeCode = launchRequestCode
    val oldGeneration = generation
    val fallback = CustomTabLoginMethodHandler(client)
    val next = mock<LoginMethodHandler>()
    whenever(next.nameForLogging).thenReturn("next")
    whenever(next.tryAuthorize(request)).thenReturn(1)
    client.handlersToTry = arrayOf(handler, fallback, next)
    shadowOf(host).receiveResult(oldLaunch, Activity.RESULT_OK, Intent().putExtra("error", "logged_out"))
    handler = fallback
    launch = shadowOf(host).nextStartedActivityForResult.intent
    generation = checkNotNull(client.httpsRedirectGeneration)
    assertThat(generation).isNotEqualTo(oldGeneration)

    assertThat(host.activityResultRegistry.dispatchResult(nativeCode, Activity.RESULT_CANCELED, null)).isTrue()
    assertThat(HttpsLoginAttempt.read(generation)?.phase).isEqualTo(HttpsLoginAttempt.Phase.WAITING)
    assertThat(host.isFinishing).isFalse()

    // A bound no-browser result still skips CCT rather than cancelling the login.
    fragment.onActivityResult(1, Activity.RESULT_CANCELED,
        Intent().putExtra(CustomTabMainActivity.NO_ACTIVITY_EXCEPTION, true))
    assertThat(client.getCurrentHandler()).isSameAs(next)
    assertThat(client.httpsRedirectGeneration).isNull()
    assertThat(host.activityResultRegistry.dispatchResult(nativeCode, Activity.RESULT_CANCELED, null)).isTrue()
    assertThat(host.isFinishing).isFalse()
    assertThat(client.pendingRequest).isSameAs(request)
  }

  @Test
  fun `receipt before child teardown creates only one app callback and updates SDK token cache`() {
    arm()
    deliver()
    val result = shadowOf(host).resultIntent
    fragment.onActivityResult(1, Activity.RESULT_CANCELED, null)
    val manager = LoginManager()
    val callbacks = CallbackManager.Factory.create()
    var successes = 0
    manager.registerCallback(callbacks, object : FacebookCallback<LoginResult> {
      override fun onSuccess(result: LoginResult) { successes++ }
      override fun onCancel() { throw AssertionError("Unexpected cancel") }
      override fun onError(error: com.facebook.FacebookException) { throw AssertionError(error) }
    })
    callbacks.onActivityResult(LoginClient.getLoginRequestCode(), Activity.RESULT_OK, result)
    assertThat(successes).isEqualTo(1)
    assertThat(AccessToken.getCurrentAccessToken()?.token).isEqualTo("synthetic")
    assertThat(work).isNotEmpty() // Profile work is queued, never sent to a server.
    assertThat(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, raw(), request.applicationId)).isNull()
  }

  @Test
  fun `missing signed request and wrong ID-token nonce remain normal SDK errors`() {
    arm()
    deliver("access_token=synthetic")
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.ERROR)
    arm()
    deliver("access_token=synthetic&signed_request=x.a")
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.ERROR)
    arm(native = true)
    // Invalid nonce fails claims before any signing-key lookup; no signature/network bypass is installed.
    val jwt = URLEncoder.encode(AuthenticationTokenTestUtil.getEncodedAuthTokenStringForTest(), "UTF-8")
    deliver("access_token=synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9&id_token=$jwt")
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.ERROR)
    assertThat(AccessToken.getCurrentAccessToken()).isNull()
  }

  @Test
  fun `code response uses HTTPS exchange URI and cancellation beats queued work`() {
    for (native in listOf(false, true)) {
      arm(native = native)
      deliver("code=synthetic-code&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
      assertThat(handler.codeExchangeRedirectUri()).isEqualTo(callback)
      assertThat(host.isFinishing).isFalse()
      assertThat(work).hasSize(1) // Only the newly queued code-exchange task may be executed.
      val exchange = work.single()
      work.clear()
      client.cancelHttpsRedirect(generation)
      exchange.run() // Cancelled guard rejects before constructing/executing GraphRequest.
      ShadowLooper.idleMainLooper()
      assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
      assertThat(AccessToken.getCurrentAccessToken()).isNull()
    }
  }

  @Test
  fun `queued main-thread completion cannot act after supersession or cancellation`() {
    arm()
    val delivery = checkNotNull(HttpsLoginAttempt.receive(Intent.ACTION_VIEW, raw("code=synthetic-code"), request.applicationId))
    assertThat(HttpsLoginAttempt.startProcessing(generation, request.authId, request.applicationId,
        host.componentName, delivery.values)).isTrue()
    var effects = 0
    shadowOf(Looper.getMainLooper()).pause()
    val worker = Thread { client.withHttpsAttempt(handler, generation) { effects++ } }
    worker.start(); worker.join()
    HttpsLoginAttempt.arm("new", request.applicationId, callback, "new-state", host.componentName)
    shadowOf(Looper.getMainLooper()).idle()
    assertThat(effects).isZero()
    client.cancelHttpsRedirect(generation)
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
  }

  @Test
  fun `completion waits for owning Fragment reattachment and Cancel clears deferred success`() {
    arm()
    val delivery = checkNotNull(HttpsLoginAttempt.receive(Intent.ACTION_VIEW,
        raw("code=synthetic-code"), request.applicationId))
    assertThat(HttpsLoginAttempt.startProcessing(generation, request.authId, request.applicationId,
        host.componentName, delivery.values)).isTrue()
    host.supportFragmentManager.beginTransaction().detach(fragment).commitNow()
    assertThat(handler.codeExchangeRedirectUri()).isEqualTo(callback)
    var effects = 0
    client.withHttpsAttempt(handler, generation) { effects++ }
    assertThat(effects).isZero()
    host.supportFragmentManager.beginTransaction().attach(fragment).commitNow()
    client.resumeHttpsCompletion()
    assertThat(effects).isEqualTo(1)
    host.supportFragmentManager.beginTransaction().detach(fragment).commitNow()
    client.withHttpsAttempt(handler, generation) { effects++ }
    client.cancelHttpsRedirect(generation)
    host.supportFragmentManager.beginTransaction().attach(fragment).commitNow()
    client.resumeHttpsCompletion()
    assertThat(effects).isEqualTo(1)
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
  }

  @Test
  fun `native HTTPS challenge is independent of logger override and ordinary native state is unchanged`() {
    arm(native = true)
    val first = state()
    arm(native = true)
    assertThat(state()).isNotEqualTo(first)
    assertThat(org.json.JSONObject(state()).has(LoginLogger.EVENT_PARAM_CHALLENGE)).isTrue()
    arm(native = true, https = false)
    assertThat(org.json.JSONObject(state()).has(LoginLogger.EVENT_PARAM_CHALLENGE)).isFalse()
    shadowOf(host).receiveResult(launch, Activity.RESULT_CANCELED, null)
    assertThat(host.isFinishing).isTrue()
  }

  private fun armHttpsLva() {
    resolve(
        Intent(Intent.ACTION_VIEW, Uri.parse(AndroidLvaEligibility.HAND_OFF_URL))
            .setPackage(AndroidLvaEligibility.INSTAGRAM_PACKAGE),
        "com.instagram.android.SyntheticLvaActivity",
        AndroidLvaEligibility.INSTAGRAM_PACKAGE)
    AndroidLvaGate.onGateKeepersFetched(
        AuthenticationTokenTestUtil.APP_ID,
        JSONObject("""{"data":[{"gatekeepers":[{"key":"${AndroidLvaGate.GATE_KEY}","value":true}]}]}"""),
        hasError = false)
    try {
      arm()
    } finally {
      // Leave subsequent non-LVA probes on their original gate setting.
      AndroidLvaGate.onGateKeepersFetched(
          AuthenticationTokenTestUtil.APP_ID,
          JSONObject("""{"data":[{"gatekeepers":[]}]}"""),
          hasError = false)
      AndroidLvaGate.clearInMemoryForTesting()
    }
    assertThat(launch.getStringExtra(CustomTabMainActivity.EXTRA_ANDROID_LVA_STATE)).isEqualTo(state())
    assertThat(request.androidLvaClientArm).isEqualTo(AndroidLvaClientArm.TREATMENT)
    // Robolectric also queues the host's wrapper launch as a plain started activity.
    while (shadowOf(host).nextStartedActivity != null) { }
  }

  private fun openHttpsLvaPendingScreen(): ActivityController<CustomTabMainActivity> {
    armHttpsLva()
    // Start the parent's real timeout before simulating the child going to Chrome and returning.
    controllers.last().resume().pause().stop()
    val tab = Robolectric.buildActivity(CustomTabMainActivity::class.java, launch)
        .create().start().resume().visible()
    assertThat(shadowOf(tab.get()).nextStartedActivity).isNotNull
    tab.pause().resume()
    shadowOf(Looper.getMainLooper())
        .idleFor(CustomTabMainActivity.ANDROID_LVA_ACTIONS_DELAY_MS, TimeUnit.MILLISECONDS)
    assertThat(AndroidLvaAttemptRecord.read()?.phase).isEqualTo(AndroidLvaAttemptRecord.Phase.PENDING)
    return tab
  }

  private fun clickLvaAction(tab: ActivityController<CustomTabMainActivity>, buttonId: Int) {
    val button = checkNotNull(tab.get().findViewById<View>(buttonId))
    assertThat(button.isShown).isTrue()
    assertThat(button.performClick()).isTrue()
  }

  private fun forwardLvaTabResult(tab: ActivityController<CustomTabMainActivity>) {
    assertThat(tab.get().isFinishing).isTrue()
    val result = shadowOf(tab.get())
    assertThat(result.resultCode).isEqualTo(Activity.RESULT_CANCELED)
    fragment.onActivityResult(
        CustomTabLoginMethodHandler.CUSTOM_TAB_REQUEST_CODE, result.resultCode, result.resultIntent)
  }

  @Test
  fun `LVA Continue keeps the parent login alive past its original HTTPS deadline`() {
    val tab = openHttpsLvaPendingScreen()
    try {
      val results = trackCompletions()
      val originalDeadline = checkNotNull(HttpsLoginAttempt.read(generation)).deadline
      clickLvaAction(tab, R.id.com_facebook_android_lva_pending_continue)
      val retry = checkNotNull(shadowOf(tab.get()).nextStartedActivity?.data)
      assertThat(retry.getQueryParameter("sso")).isEqualTo("chrome_custom_tab_pkg")
      assertThat(retry.getQueryParameter("redirect_uri")).isEqualTo(callback)
      assertThat(retry.getQueryParameter("state")).isEqualTo(state())
      assertThat(checkNotNull(HttpsLoginAttempt.read(generation)).deadline).isGreaterThan(originalDeadline)
      val advance = originalDeadline - android.os.SystemClock.elapsedRealtime() + 1
      assertThat(advance).isPositive()
      shadowOf(Looper.getMainLooper()).idleFor(advance, TimeUnit.MILLISECONDS)

      assertThat(results).describedAs("The original fragment timeout must not cancel a renewed attempt")
          .isEmpty()
      deliver()
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.SUCCESS)
      assertThat(appEvents()).containsExactly("success")
    } finally {
      tab.destroy()
    }
  }

  @Test
  fun `LVA Continue without a browser result cancels once at the renewed HTTPS deadline`() {
    val tab = openHttpsLvaPendingScreen()
    try {
      val results = trackCompletions()
      val originalDeadline = checkNotNull(HttpsLoginAttempt.read(generation)).deadline
      clickLvaAction(tab, R.id.com_facebook_android_lva_pending_continue)
      assertThat(shadowOf(tab.get()).nextStartedActivity).isNotNull
      val renewedDeadline = checkNotNull(HttpsLoginAttempt.read(generation)).deadline
      assertThat(renewedDeadline).isGreaterThan(originalDeadline)

      val mainLooper = shadowOf(Looper.getMainLooper())
      // Cross the original deadline without delivering a browser result or resuming the host.
      val untilJustBeforeExpiry = renewedDeadline - android.os.SystemClock.elapsedRealtime() - 1
      assertThat(untilJustBeforeExpiry).isPositive()
      mainLooper.idleFor(untilJustBeforeExpiry, TimeUnit.MILLISECONDS)
      assertThat(results).describedAs("The login must stay pending until the renewed deadline")
          .isEmpty()

      mainLooper.idleFor(2, TimeUnit.MILLISECONDS)
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
      assertThat(appEvents()).containsExactly("cancel")

      mainLooper.idleFor(1, TimeUnit.SECONDS)
      assertThat(results).hasSize(1)
    } finally {
      tab.destroy()
    }
  }

  @Test
  @Config(shadows = [UnavailablePinnedChrome::class])
  fun `default browser fallback can complete the same HTTPS login`() {
    armHttpsLva()
    val results = trackCompletions()
    assertThat(launch.getStringExtra(CustomTabMainActivity.EXTRA_CHROME_PACKAGE))
        .isEqualTo(AndroidLvaEligibility.CHROME_PACKAGE)
    val tab = Robolectric.buildActivity(CustomTabMainActivity::class.java, launch).create()
    try {
      val retry = checkNotNull(shadowOf(tab.get()).nextStartedActivity)
      assertThat(retry.`package`).isNull()
      val retryUrl = checkNotNull(retry.data)
      assertThat(retryUrl.getQueryParameter("sso")).isEqualTo("chrome_custom_tab")
      assertThat(retryUrl.getQueryParameter("redirect_uri")).isEqualTo(callback)
      assertThat(AndroidLvaAttemptRecord.read()).isNull()

      // Echo the state the SDK actually sent in the fallback, not the original launch's state.
      val fallbackState = checkNotNull(retryUrl.getQueryParameter("state"))
      val returned = Uri.parse(callback).buildUpon()
          .appendQueryParameter("state", fallbackState)
          .appendQueryParameter("access_token", "synthetic")
          .appendQueryParameter("signed_request", "x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
          .build()
      acceptReservedDelivery(reserveHttpsUrl(returned.toString()))
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.SUCCESS)
      assertThat(appEvents()).containsExactly("success")
    } finally {
      tab.destroy()
    }
  }

  @Test
  fun `reserved HTTPS result wins over LVA pending screen actions`() {
    for (button in listOf(R.id.com_facebook_android_lva_pending_continue,
        R.id.com_facebook_android_lva_pending_cancel)) {
      AccessToken.setCurrentAccessToken(null)
      val tab = openHttpsLvaPendingScreen()
      try {
        val results = trackCompletions()
        val forward = reserveDelivery("access_token=synthetic&signed_request=x.eyJ1c2VyX2lkIjoiMTIzNCJ9")
        clickLvaAction(tab, button)
        assertThat(shadowOf(tab.get()).nextStartedActivity).isNull()
        forwardLvaTabResult(tab)
        assertThat(results).isEmpty()
        acceptReservedDelivery(forward)
        assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.SUCCESS)
        assertThat(appEvents()).containsExactly("success")
      } finally {
        tab.destroy()
      }
    }
  }

  @Test
  fun `LVA Cancel rejects a later HTTPS result and completes once`() {
    val tab = openHttpsLvaPendingScreen()
    try {
      val results = trackCompletions()
      val lateUrl = raw()
      clickLvaAction(tab, R.id.com_facebook_android_lva_pending_cancel)
      forwardLvaTabResult(tab)
      rejectHttps(lateUrl)
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
      assertThat(appEvents()).containsExactly("cancel")
    } finally {
      tab.destroy()
    }
  }

  @Test
  fun `persisted LVA state cannot recover lost process local HTTPS authorization`() {
    val tab = openHttpsLvaPendingScreen()
    try {
      val results = trackCompletions()
      val lateUrl = raw()
      HttpsLoginAttempt.resetForTests() // Model the in-memory loss without clearing LVA preferences.
      assertThat(AndroidLvaAttemptRecord.read()?.state).isEqualTo(state())
      rejectHttps(lateUrl)
      assertThat(results).isEmpty()
      clickLvaAction(tab, R.id.com_facebook_android_lva_pending_continue)
      assertThat(shadowOf(tab.get()).nextStartedActivity).isNull()
      forwardLvaTabResult(tab)
      assertThat(results.map { it.code }).containsExactly(LoginClient.Result.Code.CANCEL)
      assertThat(appEvents()).containsExactly("cancel")
    } finally {
      tab.destroy()
    }
  }

  @Test
  fun `callback-only cold host cannot initialize SDK recreate authorization or keep credentials`() {
    val generation = checkNotNull(HttpsLoginAttempt.arm("logger", "123", callback, "state",
        android.content.ComponentName("com.example", "com.example.LoginHost")))
    (FacebookSdk::class.java.getDeclaredField("sdkInitialized").apply { isAccessible = true }
        .get(null) as AtomicBoolean).set(false)
    val intent = Intent().setAction(HttpsLoginAttempt.ACTION)
        .putExtra(HttpsLoginAttempt.EXTRA_GENERATION, generation)
        .putExtra("credential", "synthetic")
    val controller = Robolectric.buildActivity(FacebookActivity::class.java, intent).create()
    assertThat(controller.get().isFinishing).isTrue()
    assertThat(controller.get().intent.action).isNull()
    assertThat(controller.get().intent.data).isNull()
    assertThat(controller.get().intent.extras).isNull()
    assertThat(controller.get().currentFragment).isNull()
    assertThat(FacebookSdk.isInitialized()).isFalse()
    assertThat(HttpsLoginAttempt.read(generation)).isNull()
    controller.destroy()
  }

  @Test
  fun `expired or lost process metadata cannot complete and ordinary CCT cancellation stays ordinary`() {
    arm()
    HttpsLoginAttempt.resetForTests() // Only a live process may own the ingress.
    fragment.onActivityResult(1, Activity.RESULT_CANCELED, null)
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
    arm(https = false)
    assertThat(client.httpsRedirectGeneration).isNull()
    fragment.onActivityResult(1, Activity.RESULT_CANCELED, null)
    assertThat(outcome().code).isEqualTo(LoginClient.Result.Code.CANCEL)
  }
}
