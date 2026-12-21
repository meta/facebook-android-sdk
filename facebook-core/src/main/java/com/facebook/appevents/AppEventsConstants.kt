/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.appevents

/**
 * Predefined event and parameter names for logging events common to many apps. Logging occurs
 * through the [AppEventsLogger.logEvent] family of methods.
 */
object AppEventsConstants {
    // Event names
    // General purpose
    /** Log this event when an app is being activated. */
    const val EVENT_NAME_ACTIVATED_APP = "fb_mobile_activate_app"
    const val EVENT_NAME_DEACTIVATED_APP = "fb_mobile_deactivate_app"
    const val EVENT_NAME_SESSION_INTERRUPTIONS = "fb_mobile_app_interruptions"
    const val EVENT_NAME_TIME_BETWEEN_SESSIONS = "fb_mobile_time_between_sessions"

    /** Log this event when the user has completed registration with the app. */
    const val EVENT_NAME_COMPLETED_REGISTRATION = "fb_mobile_complete_registration"

    /** Log this event when the user has viewed a form of content in the app. */
    const val EVENT_NAME_VIEWED_CONTENT = "fb_mobile_content_view"

    /** Log this event when the user has performed a search within the app. */
    const val EVENT_NAME_SEARCHED = "fb_mobile_search"

    /**
     * Log this event when the user has rated an item in the app. The valueToSum passed to logEvent
     * should be the numeric rating.
     */
    const val EVENT_NAME_RATED = "fb_mobile_rate"

    /** Log this event when the user has completed a tutorial in the app. */
    const val EVENT_NAME_COMPLETED_TUTORIAL = "fb_mobile_tutorial_completion"

    /** Log this event when the app obtained a push registration token from FCM. */
    const val EVENT_NAME_PUSH_TOKEN_OBTAINED = "fb_mobile_obtain_push_token"
    // Ecommerce related
    /**
     * Log this event when the user has added an item to their cart. The valueToSum passed to logEvent
     * should be the item's price.
     */
    const val EVENT_NAME_ADDED_TO_CART = "fb_mobile_add_to_cart"

    /**
     * Log this event when the user has added an item to their wishlist. The valueToSum passed to
     * logEvent should be the item's price.
     */
    const val EVENT_NAME_ADDED_TO_WISHLIST = "fb_mobile_add_to_wishlist"

    /**
     * Log this event when the user has entered the checkout process. The valueToSum passed to
     * logEvent should be the total price in the cart.
     */
    const val EVENT_NAME_INITIATED_CHECKOUT = "fb_mobile_initiated_checkout"

    /** Log this event when the user has entered their payment info. */
    const val EVENT_NAME_ADDED_PAYMENT_INFO = "fb_mobile_add_payment_info"

    @Deprecated(
        """Use {@link AppEventsLogger#logPurchase(java.math.BigDecimal, java.util.Currency)}
        instead. Log this event when the user has completed a purchase. The {@link
   *     AppEventsLogger#logPurchase(java.math.BigDecimal, java.util.Currency)} method is a shortcut
        for logging this event."""
    )
    const val EVENT_NAME_PURCHASED = "fb_mobile_purchase"
    // Gaming related
    /** Log this event when the user has achieved a level in the app. */
    const val EVENT_NAME_ACHIEVED_LEVEL = "fb_mobile_level_achieved"

    /** Log this event when the user has unlocked an achievement in the app. */
    const val EVENT_NAME_UNLOCKED_ACHIEVEMENT = "fb_mobile_achievement_unlocked"

    /**
     * Log this event when the user has spent app credits. The valueToSum passed to logEvent should be
     * the number of credits spent.
     */
    const val EVENT_NAME_SPENT_CREDITS = "fb_mobile_spent_credits"

    /** Log this event after the app accepts a reaction, follow, or comment. */
    const val EVENT_NAME_SOCIAL_ACTION = "fb_mobile_social_action"

    /** Log this event when the user adds an item to saved items or a wishlist. */
    const val EVENT_NAME_SAVE_ITEM = "fb_mobile_save_item"

    /** Log this event when the user starts an attempt at a level or stage. */
    const val EVENT_NAME_LEVEL_START = "fb_mobile_level_start"

    /** Log this event when a level attempt succeeds, fails, or is abandoned. */
    const val EVENT_NAME_LEVEL_END = "fb_mobile_level_end"

    /** Log this event when the user completes a quest, mission, or challenge. */
    const val EVENT_NAME_QUEST_COMPLETE = "fb_mobile_quest_complete"

    /** Log this event when the user records or submits a meaningful numeric score. */
    const val EVENT_NAME_POST_SCORE = "fb_mobile_post_score"

    /** Log this event when the user's competitive, league, or leaderboard rank changes. */
    const val EVENT_NAME_RANK_CHANGE = "fb_mobile_rank_change"

    /** Log this event when a game-content object becomes available for the first time. */
    const val EVENT_NAME_CONTENT_UNLOCK = "fb_mobile_content_unlock"

    /** Log this event when the user begins an instructional tutorial. */
    const val EVENT_NAME_TUTORIAL_START = "fb_mobile_tutorial_start"

    /** Log this event for a meaningful, repeatable unit of gameplay. */
    const val EVENT_NAME_ROUND_ACTION = "fb_mobile_round_action"

    /** Log this event when a combat encounter starts, pauses, or ends. */
    const val EVENT_NAME_COMBAT = "fb_mobile_combat"

    /** Log this event when a gating energy or life balance prevents further play. */
    const val EVENT_NAME_ENERGY_DEPLETED = "fb_mobile_energy_depleted"

    /** Log this event when the user consumes a prop, booster, hint, or similar item. */
    const val EVENT_NAME_USE_PROP = "fb_mobile_use_prop"

    /** Log this event when the app produces a predicted lifetime value for the user. */
    const val EVENT_NAME_PREDICTED_LTV = "fb_mobile_predicted_ltv"

    /** Log this event when the app observes a subscription cancellation. */
    const val EVENT_NAME_SUBSCRIPTION_CANCEL = "fb_mobile_subscription_cancel"

    /** Log this event when the app observes a paid subscription renewal. */
    const val EVENT_NAME_SUBSCRIPTION_RENEW = "fb_mobile_subscription_renew"

    /** Log this event when the app displays an in-app purchase paywall. */
    const val EVENT_NAME_PAYWALL_VIEW = "fb_mobile_paywall_view"

    /** Log this event when the user earns virtual currency. */
    const val EVENT_NAME_EARN_VIRTUAL_CURRENCY = "fb_mobile_earn_virtual_currency"

    /** Log this event when an earlier real-money transaction is refunded. */
    const val EVENT_NAME_REFUND = "fb_mobile_refund"

    /** Log this event when the user enters the in-game shop. */
    const val EVENT_NAME_GAME_SHOP_ENTER = "fb_mobile_game_shop_enter"

    /** Log this event when the app presents an opportunity to watch a rewarded ad. */
    const val EVENT_NAME_REWARDED_AD_OPPORTUNITY = "fb_mobile_rewarded_ad_opportunity"

    /** Log this event when an ad reaches the app's watched threshold. */
    const val EVENT_NAME_AD_WATCHED = "fb_mobile_ad_watched"

    /** Log this event when a rewarded ad is interrupted before completion. */
    const val EVENT_NAME_REWARDED_AD_INTERRUPTED = "fb_mobile_rewarded_ad_interrupted"

    /** Log this event once for a user's daily return or daily-login reward. */
    const val EVENT_NAME_DAILY_LOGIN = "fb_mobile_daily_login"

    /** Log this event when the user joins an in-game group, guild, team, or community. */
    const val EVENT_NAME_GROUP_JOINED = "fb_mobile_group_joined"

    /** Log this event when the user views a social post or user-generated content. */
    const val EVENT_NAME_POST_VIEW = "fb_mobile_post_view"

    /** Log this event when the user creates or uploads a social post. */
    const val EVENT_NAME_POST_CREATED = "fb_mobile_post_created"

    /** Log this event when the user links a third-party or platform account. */
    const val EVENT_NAME_ACCOUNT_LINKED = "fb_mobile_account_linked"

    /** Log this event when the user shares game content. */
    const val EVENT_NAME_SHARE = "fb_mobile_share"

    /** Log this event when the user sends an invitation to another person. */
    const val EVENT_NAME_FRIEND_INVITE = "fb_mobile_friend_invite"

    /** Log this event when the user sends an in-app chat message. */
    const val EVENT_NAME_CHAT_SENT = "fb_mobile_chat_sent"

    /** Log this event when the user sends or receives an in-game gift. */
    const val EVENT_NAME_GIFT_TRANSACTION = "fb_mobile_gift_transaction"

    /** Log this event when the app receives a configured attribution callback. */
    const val EVENT_NAME_CAMPAIGN_ATTRIBUTION = "fb_mobile_campaign_attribution"

    /** Log this event when an account-verification attempt reaches a reportable state. */
    const val EVENT_NAME_ACCOUNT_VERIFICATION = "fb_mobile_account_verification"

    internal val GAME_STANDARD_EVENT_NAMES =
        setOf(
            EVENT_NAME_SOCIAL_ACTION,
            EVENT_NAME_SAVE_ITEM,
            EVENT_NAME_LEVEL_START,
            EVENT_NAME_LEVEL_END,
            EVENT_NAME_QUEST_COMPLETE,
            EVENT_NAME_POST_SCORE,
            EVENT_NAME_RANK_CHANGE,
            EVENT_NAME_CONTENT_UNLOCK,
            EVENT_NAME_TUTORIAL_START,
            EVENT_NAME_ROUND_ACTION,
            EVENT_NAME_COMBAT,
            EVENT_NAME_ENERGY_DEPLETED,
            EVENT_NAME_USE_PROP,
            EVENT_NAME_PREDICTED_LTV,
            EVENT_NAME_SUBSCRIPTION_CANCEL,
            EVENT_NAME_SUBSCRIPTION_RENEW,
            EVENT_NAME_PAYWALL_VIEW,
            EVENT_NAME_EARN_VIRTUAL_CURRENCY,
            EVENT_NAME_REFUND,
            EVENT_NAME_GAME_SHOP_ENTER,
            EVENT_NAME_REWARDED_AD_OPPORTUNITY,
            EVENT_NAME_AD_WATCHED,
            EVENT_NAME_REWARDED_AD_INTERRUPTED,
            EVENT_NAME_DAILY_LOGIN,
            EVENT_NAME_GROUP_JOINED,
            EVENT_NAME_POST_VIEW,
            EVENT_NAME_POST_CREATED,
            EVENT_NAME_ACCOUNT_LINKED,
            EVENT_NAME_SHARE,
            EVENT_NAME_FRIEND_INVITE,
            EVENT_NAME_CHAT_SENT,
            EVENT_NAME_GIFT_TRANSACTION,
            EVENT_NAME_CAMPAIGN_ATTRIBUTION,
            EVENT_NAME_ACCOUNT_VERIFICATION,
        )

    /** A telephone/SMS, email, chat or other type of contact between a customer and your business. */
    const val EVENT_NAME_CONTACT = "Contact"

    /**
     * The customization of products through a configuration tool or other application your business
     * owns.
     */
    const val EVENT_NAME_CUSTOMIZE_PRODUCT = "CustomizeProduct"

    /** The donation of funds to your organization or cause. */
    const val EVENT_NAME_DONATE = "Donate"

    /**
     * When a person finds one of your locations via web or application, with an intention to visit
     * (example: find product at a local store).
     */
    const val EVENT_NAME_FIND_LOCATION = "FindLocation"

    /** The booking of an appointment to visit one of your locations. */
    const val EVENT_NAME_SCHEDULE = "Schedule"

    /** The start of a free trial of a product or service you offer (example: trial subscription). */
    const val EVENT_NAME_START_TRIAL = "StartTrial"

    /**
     * The submission of an application for a product, service or program you offer (example: credit
     * card, educational program or job).
     */
    const val EVENT_NAME_SUBMIT_APPLICATION = "SubmitApplication"

    /** The start of a paid subscription for a product or service you offer. */
    const val EVENT_NAME_SUBSCRIBE = "Subscribe"

    /** Log this event when the user views an ad. */
    const val EVENT_NAME_AD_IMPRESSION = "AdImpression"

    /** Log this event when the user clicks an ad. */
    const val EVENT_NAME_AD_CLICK = "AdClick"

    /** Log the live streaming events from sdk */
    const val EVENT_NAME_LIVE_STREAMING_START = "fb_sdk_live_streaming_start"
    const val EVENT_NAME_LIVE_STREAMING_STOP = "fb_sdk_live_streaming_stop"
    const val EVENT_NAME_LIVE_STREAMING_PAUSE = "fb_sdk_live_streaming_pause"
    const val EVENT_NAME_LIVE_STREAMING_RESUME = "fb_sdk_live_streaming_resume"
    const val EVENT_NAME_LIVE_STREAMING_ERROR = "fb_sdk_live_streaming_error"
    const val EVENT_NAME_LIVE_STREAMING_UPDATE_STATUS = "fb_sdk_live_streaming_update_status"

    /** Product Catalog related events */
    const val EVENT_NAME_PRODUCT_CATALOG_UPDATE = "fb_mobile_catalog_update"
    // Event parameters
    /** Paramete keys for live streaming events */
    const val EVENT_PARAM_LIVE_STREAMING_PREV_STATUS = "live_streaming_prev_status"
    const val EVENT_PARAM_LIVE_STREAMING_STATUS = "live_streaming_status"
    const val EVENT_PARAM_LIVE_STREAMING_ERROR = "live_streaming_error"

    /**
     * Parameter key used to specify currency used with logged event. E.g. "USD", "EUR", "GBP". See
     * [ISO-4217](http://en.wikipedia.org/wiki/ISO_4217) for specific values.
     */
    const val EVENT_PARAM_CURRENCY = "fb_currency"

    /**
     * Parameter key used to specify the method the user has used to register for the app, e.g.,
     * "Facebook", "email", "Twitter", etc.
     */
    const val EVENT_PARAM_REGISTRATION_METHOD = "fb_registration_method"

    /**
     * Parameter key used to specify a generic content type/family for the logged event, e.g. "music",
     * "photo", "video". Options to use will vary depending on the nature of the app.
     */
    const val EVENT_PARAM_CONTENT_TYPE = "fb_content_type"

    /**
     * Parameter key used to specify data for the one or more pieces of content being logged about.
     * Data should be a JSON encoded string. Example: "[{\"id\": \"1234\", \"quantity\": 2,
     * \"item_price\": 5.99}, {\"id\": \"5678\", \"quantity\": 1, \"item_price\": 9.99}]"
     */
    const val EVENT_PARAM_CONTENT = "fb_content"

    /**
     * Parameter key used to specify an ID for the specific piece of content being logged about. This
     * could be an EAN, article identifier, etc., depending on the nature of the app.
     */
    const val EVENT_PARAM_CONTENT_ID = "fb_content_id"

    /** Parameter key used to specify the string provided by the user for a search operation. */
    const val EVENT_PARAM_SEARCH_STRING = "fb_search_string"

    /**
     * Parameter key used to specify whether the activity being logged about was successful or not.
     * EVENT_PARAM_VALUE_YES and EVENT_PARAM_VALUE_NO are good canonical values to use for this
     * parameter.
     */
    const val EVENT_PARAM_SUCCESS = "fb_success"

    /**
     * Parameter key used to specify the maximum rating available for the EVENT_NAME_RATE event. E.g.,
     * "5" or "10".
     */
    const val EVENT_PARAM_MAX_RATING_VALUE = "fb_max_rating_value"

    /**
     * Parameter key used to specify whether payment info is available for the
     * EVENT_NAME_INITIATED_CHECKOUT event. EVENT_PARAM_VALUE_YES and EVENT_PARAM_VALUE_NO are good
     * canonical values to use for this parameter.
     */
    const val EVENT_PARAM_PAYMENT_INFO_AVAILABLE = "fb_payment_info_available"

    /**
     * Parameter key used to specify how many items are being processed for an
     * EVENT_NAME_INITIATED_CHECKOUT or EVENT_NAME_PURCHASE event.
     */
    const val EVENT_PARAM_NUM_ITEMS = "fb_num_items"

    /** Parameter key used to specify the level achieved in an EVENT_NAME_LEVEL_ACHIEVED event. */
    const val EVENT_PARAM_LEVEL = "fb_level"

    /**
     * Parameter key used to specify a description appropriate to the event being logged. E.g., the
     * name of the achievement unlocked in the EVENT_NAME_ACHIEVEMENT_UNLOCKED event.
     */
    const val EVENT_PARAM_DESCRIPTION = "fb_description"

    /** Parameter key used to specify source application package. */
    const val EVENT_PARAM_SOURCE_APPLICATION = "fb_mobile_launch_source"

    // Parameter values
    /** Yes-valued parameter value to be used with parameter keys that need a Yes/No value */
    const val EVENT_PARAM_VALUE_YES = "1"

    /** No-valued parameter value to be used with parameter keys that need a Yes/No value */
    const val EVENT_PARAM_VALUE_NO = "0"

    const val EVENT_PARAM_VALUE_ACTION_TYPE_SPIN = "spin"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_CARD_HAND = "card_hand"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_DICE_ROLL = "dice_roll"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_TURN = "turn"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_MOVE = "move"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_TAP = "tap"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_OTHER = "other"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_REACTION = "reaction"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_FOLLOW = "follow"
    const val EVENT_PARAM_VALUE_ACTION_TYPE_COMMENT = "comment"
    const val EVENT_PARAM_VALUE_PHASE_START = "start"
    const val EVENT_PARAM_VALUE_PHASE_PAUSED = "paused"
    const val EVENT_PARAM_VALUE_PHASE_END = "end"
    const val EVENT_PARAM_VALUE_RESULT_WIN = "win"
    const val EVENT_PARAM_VALUE_RESULT_LOSS = "loss"
    const val EVENT_PARAM_VALUE_RESULT_DRAW = "draw"
    const val EVENT_PARAM_VALUE_RESULT_ABANDONED = "abandoned"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_MODE = "mode"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_CHAPTER = "chapter"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_CHARACTER = "character"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_ITEM = "item"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_AREA = "area"
    const val EVENT_PARAM_VALUE_CONTENT_SEMANTICS_OTHER = "other"
    const val EVENT_PARAM_VALUE_PREDICTION_SCOPE_GLOBAL = "global"
    const val EVENT_PARAM_VALUE_PREDICTION_SCOPE_REGIONAL = "regional"
    const val EVENT_PARAM_VALUE_PREDICTION_SCOPE_TIER = "tier"
    const val EVENT_PARAM_VALUE_LTV_TYPE_IAP = "IAP"
    const val EVENT_PARAM_VALUE_LTV_TYPE_ADS = "ADS"
    const val EVENT_PARAM_VALUE_LTV_TYPE_COMBINED = "COMBINED"
    const val EVENT_PARAM_VALUE_LTV_TYPE_SUBSCRIPTION = "SUBSCRIPTION"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_COINS = "COINS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_GEMS = "GEMS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_ENERGY = "ENERGY"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_HEARTS = "HEARTS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_XP = "XP"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_TOKENS = "TOKENS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_KEYS = "KEYS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_MATERIALS = "MATERIALS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_TICKETS = "TICKETS"
    const val EVENT_PARAM_VALUE_RESOURCE_TYPE_OTHER = "OTHER"
    const val EVENT_PARAM_VALUE_AD_TYPE_REWARDED_VIDEO = "rewarded_video"
    const val EVENT_PARAM_VALUE_AD_TYPE_INTERSTITIAL_VIDEO = "interstitial_video"
    const val EVENT_PARAM_VALUE_INTERRUPTION_REASON_USER_CLOSED = "user_closed"
    const val EVENT_PARAM_VALUE_INTERRUPTION_REASON_APP_BACKGROUNDED = "app_backgrounded"
    const val EVENT_PARAM_VALUE_INTERRUPTION_REASON_PLAYBACK_ERROR = "playback_error"
    const val EVENT_PARAM_VALUE_INTERRUPTION_REASON_NETWORK_ERROR = "network_error"
    const val EVENT_PARAM_VALUE_INTERRUPTION_REASON_OTHER = "other"
    const val EVENT_PARAM_VALUE_GIFT_DIRECTION_SENT = "sent"
    const val EVENT_PARAM_VALUE_GIFT_DIRECTION_RECEIVED = "received"

    /**
     * Parameter key used to specify the type of ad in an EVENT_NAME_AD_IMPRESSION or
     * EVENT_NAME_AD_CLICK event. E.g. "banner", "interstitial", "rewarded_video", "native"
     */
    const val EVENT_PARAM_AD_TYPE = "ad_type"

    /**
     * Parameter key used to specify the unique ID for all events within a subscription in an
     * EVENT_NAME_SUBSCRIBE or EVENT_NAME_START_TRIAL event.
     */
    const val EVENT_PARAM_ORDER_ID = "fb_order_id"
    const val EVENT_PARAM_VALUE_TO_SUM = "_valueToSum"

    // Gaming standard event parameters
    const val EVENT_PARAM_ACTION_TYPE = "action_type"
    const val EVENT_PARAM_ENTITY_TYPE = "entity_type"
    const val EVENT_PARAM_CONTENT_NAME = "content_name"
    const val EVENT_PARAM_DIFFICULTY = "difficulty"
    const val EVENT_PARAM_QUEST_ID = "quest_id"
    const val EVENT_PARAM_QUEST_TYPE = "quest_type"
    const val EVENT_PARAM_TIME_TAKEN_SEC = "time_taken_sec"
    const val EVENT_PARAM_REWARD_CLAIMED = "reward_claimed"
    const val EVENT_PARAM_REWARD_VALUE = "reward_value"
    const val EVENT_PARAM_TARGET_ID = "target_id"
    const val EVENT_PARAM_SCORE = "score"
    const val EVENT_PARAM_IS_HIGH_SCORE = "is_high_score"
    const val EVENT_PARAM_GAME_MODE = "game_mode"
    const val EVENT_PARAM_LEADERBOARD_ID = "leaderboard_id"
    const val EVENT_PARAM_CHARACTER = "character"
    const val EVENT_PARAM_PREVIOUS_RANK = "previous_rank"
    const val EVENT_PARAM_NEW_RANK = "new_rank"
    const val EVENT_PARAM_LEADERBOARD_NAME = "leaderboard_name"
    const val EVENT_PARAM_CONTENT_SEMANTICS = "content_semantics"
    const val EVENT_PARAM_CONTENT_IMPORTANCE = "content_importance"
    const val EVENT_PARAM_TUTORIAL_VERSION = "tutorial_version"
    const val EVENT_PARAM_IS_REPLAYING = "is_replaying"
    const val EVENT_PARAM_CONTEXT = "context"
    const val EVENT_PARAM_PHASE = "phase"
    const val EVENT_PARAM_RESULT = "result"
    const val EVENT_PARAM_ENEMY_TYPE = "enemy_type"
    const val EVENT_PARAM_BATTLE_ID = "battle_id"
    const val EVENT_PARAM_CURRENT_ENERGY = "current_energy"
    const val EVENT_PARAM_MAX_ENERGY = "max_energy"
    const val EVENT_PARAM_TIME_TO_FULL_REGEN_SEC = "time_to_full_regen_sec"
    const val EVENT_PARAM_PROMPT_SHOWN = "prompt_shown"
    const val EVENT_PARAM_PROP_ID = "prop_id"
    const val EVENT_PARAM_PROP_TYPE = "prop_type"
    const val EVENT_PARAM_QUANTITY_REMAINING = "quantity_remaining"
    const val EVENT_PARAM_PREDICTED_LTV = "predicted_ltv"
    const val EVENT_PARAM_OBSERVATION_DAY = "observation_day"
    const val EVENT_PARAM_PREDICTION_DAY = "prediction_day"
    const val EVENT_PARAM_PREDICTION_SCOPE = "prediction_scope"
    const val EVENT_PARAM_PREDICTION_REGION = "prediction_region"
    const val EVENT_PARAM_MODEL_VERSION = "model_version"
    const val EVENT_PARAM_LTV_TYPE = "ltv_type"
    const val EVENT_PARAM_PLTV_SCORE = "pltv_score"
    const val EVENT_PARAM_PREDICTED_TIER = "predicted_tier"
    const val EVENT_PARAM_CONFIDENCE_SCORE = "confidence_score"
    const val EVENT_PARAM_DAYS_SINCE_INSTALL = "days_since_install"
    const val EVENT_PARAM_CANCELLATION_REASON = "cancellation_reason"
    const val EVENT_PARAM_SUBSCRIPTION_PERIOD_DAYS = "subscription_period_days"
    const val EVENT_PARAM_TRIAL_TYPE = "trial_type"
    const val EVENT_PARAM_RENEWAL_COUNT = "renewal_count"
    const val EVENT_PARAM_PAYWALL_ID = "paywall_id"
    const val EVENT_PARAM_PLACEMENT_ID = "placement_id"
    const val EVENT_PARAM_VIRTUAL_CURRENCY_NAME = "virtual_currency_name"
    const val EVENT_PARAM_RESOURCE_TYPE = "resource_type"
    const val EVENT_PARAM_TRANSACTION_ID = "transaction_id"
    const val EVENT_PARAM_REFUND_VALUE = "value"
    const val EVENT_PARAM_REFUND_CURRENCY = "currency"
    const val EVENT_PARAM_REASON_CATEGORY = "reason_category"
    const val EVENT_PARAM_COUPON = "coupon"
    const val EVENT_PARAM_SHIPPING = "shipping"
    const val EVENT_PARAM_TAX = "tax"
    const val EVENT_PARAM_ENTRY_POINT = "entry_point"
    const val EVENT_PARAM_CURRENCY_BALANCES = "currency_balances"
    const val EVENT_PARAM_SHOP_PAGE = "shop_page"
    const val EVENT_PARAM_TRIGGER_SOURCE = "trigger_source"
    const val EVENT_PARAM_USER_VIRTUAL_CURRENCY_BALANCE = "user_virtual_currency_balance"
    const val EVENT_PARAM_CREATIVE_ID = "creative_id"
    const val EVENT_PARAM_WATCH_DURATION_SEC = "watch_duration_sec"
    const val EVENT_PARAM_VIDEO_LENGTH_SEC = "video_length_sec"
    const val EVENT_PARAM_COMPLETION_RATE = "completion_rate"
    const val EVENT_PARAM_IS_COMPLETED = "is_completed"
    const val EVENT_PARAM_INTERRUPTION_REASON = "interruption_reason"
    const val EVENT_PARAM_WATCHED_DURATION_SEC = "watched_duration_sec"
    const val EVENT_PARAM_VIDEO_DURATION_SEC = "video_duration_sec"
    const val EVENT_PARAM_STREAK_DAYS = "streak_days"
    const val EVENT_PARAM_LOGIN_REWARD_DAY = "login_reward_day"
    const val EVENT_PARAM_DAYS_SINCE_LAST_SESSION = "days_since_last_session"
    const val EVENT_PARAM_GROUP_ID = "group_id"
    const val EVENT_PARAM_GROUP_NAME = "group_name"
    const val EVENT_PARAM_GROUP_TYPE = "group_type"
    const val EVENT_PARAM_MEMBER_COUNT = "member_count"
    const val EVENT_PARAM_POST_ID = "post_id"
    const val EVENT_PARAM_AUTHOR_ID = "author_id"
    const val EVENT_PARAM_VIEW_DURATION_SEC = "view_duration_sec"
    const val EVENT_PARAM_ACCOUNT_PLATFORM = "account_platform"
    const val EVENT_PARAM_ACCOUNT_ID_HASH = "account_id_hash"
    const val EVENT_PARAM_IS_PRIMARY_ACCOUNT = "is_primary_account"
    const val EVENT_PARAM_DESTINATION = "destination"
    const val EVENT_PARAM_ITEM_ID = "item_id"
    const val EVENT_PARAM_CHANNEL_TYPE = "channel_type"
    const val EVENT_PARAM_INVITE_CODE = "invite_code"
    const val EVENT_PARAM_SENDER_LEVEL = "sender_level"
    const val EVENT_PARAM_MESSAGE_LENGTH = "message_length"
    const val EVENT_PARAM_HAS_ATTACHMENT = "has_attachment"
    const val EVENT_PARAM_GIFT_ID = "gift_id"
    const val EVENT_PARAM_GIFT_TYPE = "gift_type"
    const val EVENT_PARAM_RECIPIENT_ID = "recipient_id"
    const val EVENT_PARAM_GIFT_DIRECTION = "gift_direction"
    const val EVENT_PARAM_CAMPAIGN_SOURCE = "campaign_source"
    const val EVENT_PARAM_CAMPAIGN_MEDIUM = "campaign_medium"
    const val EVENT_PARAM_CAMPAIGN_NAME = "campaign_name"
    const val EVENT_PARAM_CAMPAIGN_TERM = "campaign_term"
    const val EVENT_PARAM_CAMPAIGN_CONTENT = "campaign_content"
    const val EVENT_PARAM_VERIFICATION_STATUS = "verification_status"
    const val EVENT_PARAM_VERIFICATION_METHOD = "verification_method"
    const val EVENT_PARAM_ATTEMPT_COUNT = "attempt_count"

    internal val GAME_STANDARD_EVENT_PARAMETER_NAMES =
        setOf(
            EVENT_PARAM_ACTION_TYPE,
            EVENT_PARAM_ENTITY_TYPE,
            EVENT_PARAM_CONTENT_NAME,
            EVENT_PARAM_DIFFICULTY,
            EVENT_PARAM_QUEST_ID,
            EVENT_PARAM_QUEST_TYPE,
            EVENT_PARAM_TIME_TAKEN_SEC,
            EVENT_PARAM_REWARD_CLAIMED,
            EVENT_PARAM_REWARD_VALUE,
            EVENT_PARAM_TARGET_ID,
            EVENT_PARAM_SCORE,
            EVENT_PARAM_IS_HIGH_SCORE,
            EVENT_PARAM_GAME_MODE,
            EVENT_PARAM_LEADERBOARD_ID,
            EVENT_PARAM_CHARACTER,
            EVENT_PARAM_PREVIOUS_RANK,
            EVENT_PARAM_NEW_RANK,
            EVENT_PARAM_LEADERBOARD_NAME,
            EVENT_PARAM_CONTENT_SEMANTICS,
            EVENT_PARAM_CONTENT_IMPORTANCE,
            EVENT_PARAM_TUTORIAL_VERSION,
            EVENT_PARAM_IS_REPLAYING,
            EVENT_PARAM_CONTEXT,
            EVENT_PARAM_PHASE,
            EVENT_PARAM_RESULT,
            EVENT_PARAM_ENEMY_TYPE,
            EVENT_PARAM_BATTLE_ID,
            EVENT_PARAM_CURRENT_ENERGY,
            EVENT_PARAM_MAX_ENERGY,
            EVENT_PARAM_TIME_TO_FULL_REGEN_SEC,
            EVENT_PARAM_PROMPT_SHOWN,
            EVENT_PARAM_PROP_ID,
            EVENT_PARAM_PROP_TYPE,
            EVENT_PARAM_QUANTITY_REMAINING,
            EVENT_PARAM_PREDICTED_LTV,
            EVENT_PARAM_OBSERVATION_DAY,
            EVENT_PARAM_PREDICTION_DAY,
            EVENT_PARAM_PREDICTION_SCOPE,
            EVENT_PARAM_PREDICTION_REGION,
            EVENT_PARAM_MODEL_VERSION,
            EVENT_PARAM_LTV_TYPE,
            EVENT_PARAM_PLTV_SCORE,
            EVENT_PARAM_PREDICTED_TIER,
            EVENT_PARAM_CONFIDENCE_SCORE,
            EVENT_PARAM_DAYS_SINCE_INSTALL,
            EVENT_PARAM_CANCELLATION_REASON,
            EVENT_PARAM_SUBSCRIPTION_PERIOD_DAYS,
            EVENT_PARAM_TRIAL_TYPE,
            EVENT_PARAM_RENEWAL_COUNT,
            EVENT_PARAM_PAYWALL_ID,
            EVENT_PARAM_PLACEMENT_ID,
            EVENT_PARAM_VIRTUAL_CURRENCY_NAME,
            EVENT_PARAM_RESOURCE_TYPE,
            EVENT_PARAM_TRANSACTION_ID,
            EVENT_PARAM_REFUND_VALUE,
            EVENT_PARAM_REFUND_CURRENCY,
            EVENT_PARAM_REASON_CATEGORY,
            EVENT_PARAM_COUPON,
            EVENT_PARAM_SHIPPING,
            EVENT_PARAM_TAX,
            EVENT_PARAM_ENTRY_POINT,
            EVENT_PARAM_CURRENCY_BALANCES,
            EVENT_PARAM_SHOP_PAGE,
            EVENT_PARAM_TRIGGER_SOURCE,
            EVENT_PARAM_USER_VIRTUAL_CURRENCY_BALANCE,
            EVENT_PARAM_CREATIVE_ID,
            EVENT_PARAM_WATCH_DURATION_SEC,
            EVENT_PARAM_VIDEO_LENGTH_SEC,
            EVENT_PARAM_COMPLETION_RATE,
            EVENT_PARAM_IS_COMPLETED,
            EVENT_PARAM_INTERRUPTION_REASON,
            EVENT_PARAM_WATCHED_DURATION_SEC,
            EVENT_PARAM_VIDEO_DURATION_SEC,
            EVENT_PARAM_STREAK_DAYS,
            EVENT_PARAM_LOGIN_REWARD_DAY,
            EVENT_PARAM_DAYS_SINCE_LAST_SESSION,
            EVENT_PARAM_GROUP_ID,
            EVENT_PARAM_GROUP_NAME,
            EVENT_PARAM_GROUP_TYPE,
            EVENT_PARAM_MEMBER_COUNT,
            EVENT_PARAM_POST_ID,
            EVENT_PARAM_AUTHOR_ID,
            EVENT_PARAM_VIEW_DURATION_SEC,
            EVENT_PARAM_ACCOUNT_PLATFORM,
            EVENT_PARAM_ACCOUNT_ID_HASH,
            EVENT_PARAM_IS_PRIMARY_ACCOUNT,
            EVENT_PARAM_DESTINATION,
            EVENT_PARAM_ITEM_ID,
            EVENT_PARAM_CHANNEL_TYPE,
            EVENT_PARAM_INVITE_CODE,
            EVENT_PARAM_SENDER_LEVEL,
            EVENT_PARAM_MESSAGE_LENGTH,
            EVENT_PARAM_HAS_ATTACHMENT,
            EVENT_PARAM_GIFT_ID,
            EVENT_PARAM_GIFT_TYPE,
            EVENT_PARAM_RECIPIENT_ID,
            EVENT_PARAM_GIFT_DIRECTION,
            EVENT_PARAM_CAMPAIGN_SOURCE,
            EVENT_PARAM_CAMPAIGN_MEDIUM,
            EVENT_PARAM_CAMPAIGN_NAME,
            EVENT_PARAM_CAMPAIGN_TERM,
            EVENT_PARAM_CAMPAIGN_CONTENT,
            EVENT_PARAM_VERIFICATION_STATUS,
            EVENT_PARAM_VERIFICATION_METHOD,
            EVENT_PARAM_ATTEMPT_COUNT,
        )

    /**
     * Parameter keys used to specify additional information about item for
     * EVENT_NAME_PRODUCT_CATALOG_UPDATE event.
     */
    const val EVENT_PARAM_PRODUCT_CUSTOM_LABEL_0 = "fb_product_custom_label_0"
    const val EVENT_PARAM_PRODUCT_CUSTOM_LABEL_1 = "fb_product_custom_label_1"
    const val EVENT_PARAM_PRODUCT_CUSTOM_LABEL_2 = "fb_product_custom_label_2"
    const val EVENT_PARAM_PRODUCT_CUSTOM_LABEL_3 = "fb_product_custom_label_3"
    const val EVENT_PARAM_PRODUCT_CUSTOM_LABEL_4 = "fb_product_custom_label_4"

    // Optional field "google_product_category"
    const val EVENT_PARAM_PRODUCT_CATEGORY = "fb_product_category"

    /**
     * Parameter keys used to specify the product deep links for EVENT_NAME_PRODUCT_CATALOG_UPDATE
     * event.
     */
    const val EVENT_PARAM_PRODUCT_APPLINK_IOS_URL = "fb_product_applink_ios_url"
    const val EVENT_PARAM_PRODUCT_APPLINK_IOS_APP_STORE_ID = "fb_product_applink_ios_app_store_id"
    const val EVENT_PARAM_PRODUCT_APPLINK_IOS_APP_NAME = "fb_product_applink_ios_app_name"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPHONE_URL = "fb_product_applink_iphone_url"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPHONE_APP_STORE_ID =
        "fb_product_applink_iphone_app_store_id"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPHONE_APP_NAME = "fb_product_applink_iphone_app_name"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPAD_URL = "fb_product_applink_ipad_url"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPAD_APP_STORE_ID = "fb_product_applink_ipad_app_store_id"
    const val EVENT_PARAM_PRODUCT_APPLINK_IPAD_APP_NAME = "fb_product_applink_ipad_app_name"
    const val EVENT_PARAM_PRODUCT_APPLINK_ANDROID_URL = "fb_product_applink_android_url"
    const val EVENT_PARAM_PRODUCT_APPLINK_ANDROID_PACKAGE = "fb_product_applink_android_package"
    const val EVENT_PARAM_PRODUCT_APPLINK_ANDROID_APP_NAME = "fb_product_applink_android_app_name"
    const val EVENT_PARAM_PRODUCT_APPLINK_WINDOWS_PHONE_URL = "fb_product_applink_windows_phone_url"
    const val EVENT_PARAM_PRODUCT_APPLINK_WINDOWS_PHONE_APP_ID =
        "fb_product_applink_windows_phone_app_id"
    const val EVENT_PARAM_PRODUCT_APPLINK_WINDOWS_PHONE_APP_NAME =
        "fb_product_applink_windows_phone_app_name"
}
