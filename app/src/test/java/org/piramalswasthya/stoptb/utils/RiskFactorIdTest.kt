package org.piramalswasthya.stoptb.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class RiskFactorIdTest {

    @Test
    fun notApplicableIdIsItsOwnNotOthers() {
        assertEquals(39, CommonConstants.riskFactorId("NOT_APPLICABLE"))
        assertEquals(38, CommonConstants.riskFactorId("OTHER"))
    }

    @Test
    fun idIsPositionPlusOne() {
        CommonConstants.RISK_FACTOR_CODES.forEachIndexed { index, code ->
            assertEquals(index + 1, CommonConstants.riskFactorId(code))
        }
    }

    @Test
    fun unknownCodeHasNoId() {
        assertEquals(-1, CommonConstants.riskFactorId("NOT_A_RISK_FACTOR"))
    }
}
