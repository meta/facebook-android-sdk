/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.facebook.appevents.internal

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AutomaticAnalyticsLoggerPriceMicrosTest {

    @Test
    fun `common fractional prices convert without IEEE 754 floating point drift`() {
        assertEquals("3.990000", priceMicrosToBigDecimal(3_990_000L).toPlainString())
        assertEquals("4.990000", priceMicrosToBigDecimal(4_990_000L).toPlainString())
        assertEquals("9.990000", priceMicrosToBigDecimal(9_990_000L).toPlainString())
        assertEquals("19.990000", priceMicrosToBigDecimal(19_990_000L).toPlainString())
        assertEquals("0.100000", priceMicrosToBigDecimal(100_000L).toPlainString())
        assertEquals("0.290000", priceMicrosToBigDecimal(290_000L).toPlainString())

        // Regression guard against BigDecimal(micros / 1_000_000.0) binary drift
        assertNotEquals("3.990000", BigDecimal(3_990_000L / 1_000_000.0).toPlainString())
    }

    @Test
    fun `zero, single micro, and whole currency amounts preserve exact scale`() {
        assertEquals("0.000000", priceMicrosToBigDecimal(0L).toPlainString())
        assertEquals("0.000001", priceMicrosToBigDecimal(1L).toPlainString())
        assertEquals("12.000000", priceMicrosToBigDecimal(12_000_000L).toPlainString())
        assertEquals("1.234567", priceMicrosToBigDecimal(1_234_567L).toPlainString())
    }

    @Test
    fun `large micros exceeding 53-bit double precision stay exact`() {
        // 2^53 + 1 cannot be represented accurately as a 64-bit IEEE 754 Double
        val beyondDoubleExactRange = 9_007_199_254_740_993L
        assertEquals(
            "9007199254.740993",
            priceMicrosToBigDecimal(beyondDoubleExactRange).toPlainString()
        )
        assertEquals(0, BigDecimal("9007199254.740993").compareTo(priceMicrosToBigDecimal(beyondDoubleExactRange)))
    }
}
