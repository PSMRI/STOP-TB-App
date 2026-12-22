package org.piramalswasthya.stoptb.utils

class CommonConstants {

    companion object {

        val RISK_FACTOR_CODES = listOf(
            "PREGNANCY",
            "LACTATING_MOTHER",
            "ANTI_TNF_TREATMENT",
            "BRONCHIAL_ASTHMA",
            "CANCER",
            "CARDIOVASCULAR_DISORDER",
            "CONTACT_OF_KNOWN_TB_PATIENTS",
            "COPD",
            "COVID_RECOVERED_PATIENTS",
            "DIABETES",
            "DIALYSIS",
            "HEALTH_CARE_WORKER",
            "HYPERTENSIVE",
            "LIVER_IMPAIRMENT",
            "MIGRANT",
            "MINER",
            "PALLIATIVE_CARE",
            "PATIENT_ON_IMMUNOSUPPRESSANTS",
            "PRISON",
            "ILLEGAL_IMMIGRANT",
            "RENAL_IMPAIRMENT",
            "TRANSPLANTATION",
            "URBAN_SLUM",
            "HISTORY_OF_ADULT_BCG_VACCINATION",
            "UNDERNOURISHED_MALNOURISHED",
            "ELDERLY",
            "WORKPLACE_SETTINGS",
            "TEA_GARDEN_WORKER",
            "CONSTRUCTION_SITE_WORKER",
            "CONGREGATE_SETTINGS",
            "ATTENDEES_OF_DE_ADDICTION_CENTERS",
            "INDOOR_AIR_POLLUTION_EXPOSURE",
            "MARGINALIZED_POPULATIONS_AT_RISK_OF_HIV",
            "LGBTQAI_PLUS_PLUS",
            "SUBSTANCE_ABUSE",
            "TOBACCO_SMOKER",
            "SILICA_EXPOSURE_SILICOSIS",
            "OTHER",
            "NOT_APPLICABLE"
        )

        /** Risk factor ID as used by the forms: position in [RISK_FACTOR_CODES] + 1, or -1 if unknown. */
        fun riskFactorId(code: String): Int =
            RISK_FACTOR_CODES.indexOf(code).let { index -> if (index >= 0) index + 1 else -1 }
    }
}