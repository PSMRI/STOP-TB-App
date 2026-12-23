package org.piramalswasthya.stoptb.configuration.tb

import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.Gender

/**
 * Who is pregnant and which tests a TB screening refers for. Pure: no database or Android access.
 *
 * Pregnant = registration reproductive status (id 1 or "Yes"), or PREGNANCY in the vitals key
 * population risk factors, or PREGNANCY selected in the TB screening's key population. Never male.
 * A pregnant beneficiary is referred for TrueNat only, never X-ray; anyone else for X-ray, plus
 * TrueNat when presumptive.
 */
object TbReferralRules {

    /** Key population code for pregnancy (stored as the code, so language-independent). */
    const val PREGNANCY = "PREGNANCY"

    data class Referrals(val xray: Boolean, val trueNat: Boolean)

    fun isPregnant(
        isMale: Boolean,
        reproductiveStatusId: Int?,
        reproductiveStatus: String?,
        vitalRiskFactors: Collection<String>?,
        screeningRiskFactors: Collection<String>?
    ): Boolean {
        if (isMale) return false
        val byRegistration = reproductiveStatusId == 1 || reproductiveStatus.equals("Yes", ignoreCase = true)
        return byRegistration || vitalRiskFactors.hasPregnancy() || screeningRiskFactors.hasPregnancy()
    }

    fun isPregnant(
        ben: BenRegCache?,
        vitalRiskFactors: Collection<String>?,
        screeningRiskFactors: Collection<String>?
    ): Boolean = isPregnant(
        isMale = ben?.gender == Gender.MALE,
        reproductiveStatusId = ben?.genDetails?.reproductiveStatusId,
        reproductiveStatus = ben?.genDetails?.reproductiveStatus,
        vitalRiskFactors = vitalRiskFactors,
        screeningRiskFactors = screeningRiskFactors
    )

    fun referrals(isPresumptive: Boolean, isPregnant: Boolean): Referrals =
        Referrals(xray = !isPregnant, trueNat = isPregnant || isPresumptive)

    private fun Collection<String>?.hasPregnancy(): Boolean =
        this?.any { code -> code.equals(PREGNANCY, ignoreCase = true) } == true
}
