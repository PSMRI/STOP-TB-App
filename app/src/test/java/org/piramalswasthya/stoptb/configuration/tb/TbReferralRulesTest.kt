package org.piramalswasthya.stoptb.configuration.tb

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TbReferralRulesTest {

    private fun pregnant(
        isMale: Boolean = false,
        statusId: Int? = 0,
        status: String? = null,
        vitals: List<String>? = null,
        screening: List<String>? = null
    ) = TbReferralRules.isPregnant(isMale, statusId, status, vitals, screening)

    @Test
    fun noSourceIsNotPregnant() {
        assertThat(pregnant()).isFalse()
        assertThat(pregnant(statusId = null, vitals = emptyList(), screening = listOf("ELDERLY"))).isFalse()
    }

    @Test
    fun registrationStatusIdOrYesIsPregnant() {
        assertThat(pregnant(statusId = 1)).isTrue()
        assertThat(pregnant(status = "Yes")).isTrue()
        assertThat(pregnant(status = "yes")).isTrue()
        assertThat(pregnant(statusId = 2, status = "No")).isFalse()
    }

    @Test
    fun vitalsPregnancyIsPregnant() {
        assertThat(pregnant(vitals = listOf("DIABETES", "PREGNANCY"))).isTrue()
        assertThat(pregnant(vitals = listOf("pregnancy"))).isTrue()
    }

    @Test
    fun screeningPregnancyIsPregnant() {
        assertThat(pregnant(screening = listOf("PREGNANCY"))).isTrue()
    }

    @Test
    fun maleIsNeverPregnant() {
        assertThat(pregnant(isMale = true)).isFalse()
        assertThat(pregnant(isMale = true, statusId = 1, status = "Yes",
            vitals = listOf("PREGNANCY"), screening = listOf("PREGNANCY"))).isFalse()
    }

    @Test
    fun notPregnantGetsXrayAndTrueNatOnlyWhenPresumptive() {
        assertThat(TbReferralRules.referrals(isPresumptive = true, isPregnant = false))
            .isEqualTo(TbReferralRules.Referrals(xray = true, trueNat = true))
        assertThat(TbReferralRules.referrals(isPresumptive = false, isPregnant = false))
            .isEqualTo(TbReferralRules.Referrals(xray = true, trueNat = false))
    }

    @Test
    fun pregnantGetsTrueNatOnly() {
        assertThat(TbReferralRules.referrals(isPresumptive = true, isPregnant = true))
            .isEqualTo(TbReferralRules.Referrals(xray = false, trueNat = true))
        assertThat(TbReferralRules.referrals(isPresumptive = false, isPregnant = true))
            .isEqualTo(TbReferralRules.Referrals(xray = false, trueNat = true))
    }
}
