/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.appevents

import android.os.Bundle
import com.facebook.FacebookPowerMockTestCase
import com.facebook.FacebookSdk
import com.facebook.appevents.cloudbridge.AppEventsConversionsAPITransformer
import com.facebook.appevents.internal.Constants
import org.assertj.core.api.Assertions.assertThat
import org.json.JSONArray
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.whenever
import org.powermock.api.mockito.PowerMockito.mockStatic
import org.powermock.core.classloader.annotations.PrepareForTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

@PrepareForTest(FacebookSdk::class)
class AppEventTest : FacebookPowerMockTestCase() {
    @Before
    fun init() {
        mockStatic(FacebookSdk::class.java)
        whenever(FacebookSdk.getApplicationId()).thenReturn("123456789")
        whenever(FacebookSdk.isInitialized()).thenReturn(true)
    }

    @Test
    fun testOperationalParameters() {
        val appEvent = AppEventTestUtilities.getTestAppEvent()
        val json = appEvent.getOperationalJSONObject(OperationalDataEnum.IAPParameters)
        assertThat(json?.getString("key3")).isEqualTo("value3")
        assertThat(json?.getString("key4")).isEqualTo("value4")
    }

    @Test
    fun testAppEventSerializedChecksum() {
        val appEvent1 = AppEventTestUtilities.getTestAppEvent()
        val byteArrayOutputStream = ByteArrayOutputStream()
        val objectOutputStream = ObjectOutputStream(byteArrayOutputStream)
        objectOutputStream.writeObject(appEvent1)
        val byteArrayInputStream = ByteArrayInputStream(byteArrayOutputStream.toByteArray())
        val objectInputStream = ObjectInputStream(byteArrayInputStream)
        val appEvent2 = objectInputStream.readObject() as AppEvent

        // A secondary validation ensure that the json string matches the original
        assertThat(
            appEvent1.getJSONObject().toString() == appEvent2.getJSONObject().toString()
        ).isTrue
    }

    @Test
    fun testInboundUrlIsAddedToEvent() {
        val inboundUrl = "fb123://applinks/product?id=42"

        val appEvent = createAppEvent(inboundUrl = inboundUrl)

        assertThat(appEvent.getJSONObject().getString(Constants.EVENT_PARAM_INBOUND_URL))
            .isEqualTo(inboundUrl)
    }

    @Test
    fun testEmptyInboundUrlIsNotAddedToEvent() {
        val appEvent = createAppEvent(inboundUrl = "")

        assertThat(appEvent.getJSONObject().has(Constants.EVENT_PARAM_INBOUND_URL)).isFalse()
    }

    @Test
    fun testGameParameterValueConstantsSurviveSerialization() {
        val cases = mapOf(
            AppEventsConstants.EVENT_NAME_ROUND_ACTION to listOf(
                Triple(AppEventsConstants.EVENT_PARAM_ACTION_TYPE,
                    AppEventsConstants.EVENT_PARAM_VALUE_ACTION_TYPE_SPIN, "spin")
            ),
            AppEventsConstants.EVENT_NAME_COMBAT to listOf(
                Triple(AppEventsConstants.EVENT_PARAM_PHASE,
                    AppEventsConstants.EVENT_PARAM_VALUE_PHASE_START, "start"),
                Triple(AppEventsConstants.EVENT_PARAM_RESULT,
                    AppEventsConstants.EVENT_PARAM_VALUE_RESULT_WIN, "win")
            ),
            AppEventsConstants.EVENT_NAME_PREDICTED_LTV to listOf(
                Triple(AppEventsConstants.EVENT_PARAM_LTV_TYPE,
                    AppEventsConstants.EVENT_PARAM_VALUE_LTV_TYPE_IAP, "IAP")
            ),
            AppEventsConstants.EVENT_NAME_EARN_VIRTUAL_CURRENCY to listOf(
                Triple(AppEventsConstants.EVENT_PARAM_RESOURCE_TYPE,
                    AppEventsConstants.EVENT_PARAM_VALUE_RESOURCE_TYPE_COINS, "COINS")
            ),
            AppEventsConstants.EVENT_NAME_GIFT_TRANSACTION to listOf(
                Triple(AppEventsConstants.EVENT_PARAM_GIFT_DIRECTION,
                    AppEventsConstants.EVENT_PARAM_VALUE_GIFT_DIRECTION_SENT, "sent")
            )
        )

        for ((eventName, fields) in cases) {
            val parameters = Bundle().apply {
                fields.forEach { (key, value, _) -> putString(key, value) }
            }
            val event = AppEvent(
                contextName = "test-context",
                eventName = eventName,
                valueToSum = null,
                parameters = parameters,
                isImplicitlyLogged = false,
                isInBackground = false,
                currentSessionId = null
            )

            fields.forEach { (key, _, expected) ->
                assertThat(event.getJSONObject().getString(key)).isEqualTo(expected)
            }
        }
    }

    @Test
    fun testManualGameEventKeepsLegacyParameterWireTypes() {
        val parameters = Bundle().apply {
            putString(AppEventsConstants.EVENT_PARAM_LEVEL, "chapter_03")
            putString(AppEventsConstants.EVENT_PARAM_DIFFICULTY, "normal")
            putInt(AppEventsConstants.EVENT_PARAM_SUCCESS, 1)
        }
        val event = AppEvent(
            contextName = "test-context",
            eventName = AppEventsConstants.EVENT_NAME_LEVEL_END,
            valueToSum = 4.99,
            parameters = parameters,
            isImplicitlyLogged = false,
            isInBackground = false,
            currentSessionId = null
        )
        val json = event.getJSONObject()

        assertThat(json.getString(Constants.EVENT_NAME_EVENT_KEY))
            .isEqualTo("fb_mobile_level_end")
        assertThat(json.get(AppEventsConstants.EVENT_PARAM_LEVEL)).isEqualTo("chapter_03")
        assertThat(json.get(AppEventsConstants.EVENT_PARAM_DIFFICULTY)).isEqualTo("normal")
        assertThat(json.get(AppEventsConstants.EVENT_PARAM_SUCCESS)).isEqualTo("1")
        assertThat(json.get(AppEventsConstants.EVENT_PARAM_VALUE_TO_SUM)).isEqualTo(4.99)
        assertThat(json.has("_implicitlyLogged")).isFalse()
    }

    @Test
    fun testGameContentIdsSurviveGatewaySerialization() {
        val cases = listOf(
            Triple(AppEventsConstants.EVENT_NAME_TUTORIAL_START, "first_battle", listOf("first_battle")),
            Triple(AppEventsConstants.EVENT_NAME_CONTENT_UNLOCK, "character_mage", listOf("character_mage")),
            Triple(AppEventsConstants.EVENT_NAME_SUBSCRIPTION_RENEW, "monthly_pass", listOf("monthly_pass")),
            Triple(
                AppEventsConstants.EVENT_NAME_PAYWALL_VIEW,
                "[\"monthly_pass\",\"annual_pass\"]",
                listOf("monthly_pass", "annual_pass")
            )
        )

        for ((eventName, contentId, expectedIds) in cases) {
            val parameters = Bundle().apply {
                putString(AppEventsConstants.EVENT_PARAM_CONTENT_ID, contentId)
            }
            val event = AppEvent(
                contextName = "test-context",
                eventName = eventName,
                valueToSum = null,
                parameters = parameters,
                isImplicitlyLogged = false,
                isInBackground = false,
                currentSessionId = null
            )
            val transformed = checkNotNull(
                AppEventsConversionsAPITransformer.transformEvents(
                    JSONArray().put(event.getJSONObject()).toString()
                )
            )
            val gatewayEvent = JSONArray(transformed).getJSONObject(0)
            val contentIds = gatewayEvent.getJSONObject("custom_data").getJSONArray("content_ids")

            assertThat(gatewayEvent.getString("event_name")).isEqualTo(eventName)
            assertThat((0 until contentIds.length()).map { contentIds.getString(it) })
                .isEqualTo(expectedIds)
        }
    }

    @Test
    fun testSdkInboundUrlOverridesDeveloperParameter() {
        val parameters = Bundle().apply {
            putString(Constants.EVENT_PARAM_INBOUND_URL, "developer-value")
        }
        val inboundUrl = "fb123://applinks/sdk-value"

        val appEvent = createAppEvent(parameters, inboundUrl)

        assertThat(appEvent.getJSONObject().getString(Constants.EVENT_PARAM_INBOUND_URL))
            .isEqualTo(inboundUrl)
    }

    @Test
    fun testInboundUrlSurvivesSerialization() {
        val inboundUrl = "fb123://applinks/persisted"
        val original = createAppEvent(inboundUrl = inboundUrl)
        val output = ByteArrayOutputStream()
        ObjectOutputStream(output).use { it.writeObject(original) }

        val restored =
            ObjectInputStream(ByteArrayInputStream(output.toByteArray())).use {
                it.readObject() as AppEvent
            }

        assertThat(restored.getJSONObject().getString(Constants.EVENT_PARAM_INBOUND_URL))
            .isEqualTo(inboundUrl)
    }

    private fun createAppEvent(
        parameters: Bundle? = null,
        inboundUrl: String? = null,
    ): AppEvent =
        AppEvent(
            contextName = "test-context",
            eventName = "test-event",
            valueToSum = null,
            parameters = parameters,
            isImplicitlyLogged = false,
            isInBackground = false,
            currentSessionId = null,
            inboundUrl = inboundUrl,
        )

    @Test
    fun testActivityLabelWrittenToJson() {
        val appEvent =
            AppEvent(
                "contextName",
                "eventName",
                null,
                null,
                false,
                false,
                null,
                activityLabel = "My Screen"
            )
        assertThat(appEvent.getJSONObject().getString(Constants.EVENT_PARAM_ACTIVITY_LABEL))
            .isEqualTo("My Screen")
    }

    @Test
    fun testActivityLabelOmittedWhenNull() {
        val appEvent = AppEvent("contextName", "eventName", null, null, false, false, null)
        assertThat(appEvent.getJSONObject().has(Constants.EVENT_PARAM_ACTIVITY_LABEL)).isFalse()
    }

    @Test
    fun testActivityLabelOmittedWhenEmpty() {
        val appEvent =
            AppEvent("contextName", "eventName", null, null, false, false, null, activityLabel = "")
        assertThat(appEvent.getJSONObject().has(Constants.EVENT_PARAM_ACTIVITY_LABEL)).isFalse()
    }

    @Test
    fun testActivityLabelOverridesDeveloperParam() {
        val parameters =
            Bundle().apply { putString(Constants.EVENT_PARAM_ACTIVITY_LABEL, "developer_value") }
        val appEvent =
            AppEvent(
                "contextName",
                "eventName",
                null,
                parameters,
                false,
                false,
                null,
                activityLabel = "Resolved Label"
            )
        assertThat(appEvent.getJSONObject().getString(Constants.EVENT_PARAM_ACTIVITY_LABEL))
            .isEqualTo("Resolved Label")
    }

    @Test
    fun testActivityLabelSerializationRoundTrip() {
        val appEvent =
            AppEvent(
                "contextName",
                "eventName",
                null,
                null,
                false,
                false,
                null,
                activityLabel = "Settings"
            )
        val output = ByteArrayOutputStream()
        ObjectOutputStream(output).use { it.writeObject(appEvent) }
        val restored =
            ObjectInputStream(ByteArrayInputStream(output.toByteArray())).use {
                it.readObject() as AppEvent
            }
        assertThat(restored.getJSONObject().getString(Constants.EVENT_PARAM_ACTIVITY_LABEL))
            .isEqualTo("Settings")
    }
}
