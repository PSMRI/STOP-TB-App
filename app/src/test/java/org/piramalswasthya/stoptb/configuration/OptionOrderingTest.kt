package org.piramalswasthya.stoptb.configuration

import org.junit.Assert.assertEquals
import org.junit.Test
import org.piramalswasthya.stoptb.utils.CommonConstants
import java.util.Locale

class OptionOrderingTest {

    private data class Option(val id: Int, val code: String, val label: String)

    private val riskFactorLabels = listOf(
        "Pregnancy", "Lactating mother", "Anti-TNF treatment", "Bronchial Asthma", "Cancer",
        "Cardiovascular Disorder", "Contact of Known TB Patients", "COPD", "COVID recovered patients",
        "Diabetes", "Dialysis", "Health Care Worker", "Hypertensive", "Liver Impairment", "Migrant",
        "Miner", "Palliative Care", "Patient on immunosuppressants", "Prison", "Illegal Immigrant",
        "Renal Impairment", "Transplantation", "Urban Slum", "H/o Adult BCG Vaccination",
        "Undernourished / Malnourished (BMI <18.5 kg/m2)", "Elderly (age >=60 years)",
        "Workplace settings (coal/sandblasting/brick kiln)", "Tea garden worker",
        "Construction site worker", "Congregate settings", "Attendees of de-addiction centers",
        "Person exposed to indoor air pollution", "Marginalized populations at risk of HIV",
        "LGBTQAI++", "Substance abuse (alcoholic/intravenous drug users)", "Tobacco/smoker",
        "Silica exposure/silicosis", "Other", "Not Applicable"
    )

    private fun riskFactorOptions() = riskFactorLabels.mapIndexed { index, label ->
        Option(index + 1, CommonConstants.RISK_FACTOR_CODES[index], label)
    }

    private fun sortRiskFactors(options: List<Option>) = OptionOrdering.sortAlphabetically(
        items = options,
        locale = Locale.ENGLISH,
        label = { option -> option.label },
        pinnedLastRank = { option -> OptionOrdering.RISK_FACTOR_LAST_CODES.indexOf(option.code) },
    )

    @Test
    fun riskFactorsAreAlphabeticalWithOtherAndNotApplicableLast() {
        val sorted = sortRiskFactors(riskFactorOptions())
        val body = sorted.dropLast(2).map { option -> option.label }

        assertEquals(body.sortedWith(String.CASE_INSENSITIVE_ORDER), body)
        assertEquals(listOf("OTHER", "NOT_APPLICABLE"), sorted.takeLast(2).map { option -> option.code })
        assertEquals("Anti-TNF treatment", sorted.first().label)
    }

    @Test
    fun riskFactorSortKeepsIdsAndCodes() {
        val original = riskFactorOptions()
        val sorted = sortRiskFactors(original)

        assertEquals(original.toSet(), sorted.toSet())
        assertEquals(39, sorted.single { option -> option.code == "NOT_APPLICABLE" }.id)
        assertEquals(38, sorted.single { option -> option.code == "OTHER" }.id)
        assertEquals(1, sorted.single { option -> option.code == "PREGNANCY" }.id)
    }

    @Test
    fun maleFilteredRiskFactorsStayAlphabetical() {
        val sorted = sortRiskFactors(
            riskFactorOptions().filter { option -> option.code != "PREGNANCY" && option.code != "LACTATING_MOTHER" }
        )
        val body = sorted.dropLast(2).map { option -> option.label }

        assertEquals(body.sortedWith(String.CASE_INSENSITIVE_ORDER), body)
    }

    @Test
    fun chiefComplaintsAreAlphabeticalWithOthersLast() {
        val bundled = listOf(
            "Fever", "Headache", "Body aches", "Runny nose", "Sneezing", "Nasal congestion", "Itching",
            "Sore throat", "Cough", "Loose stools", "Vomiting", "Abdominal pain", "Epigastric pain",
            "Burning sensation in chest", "Indigestion", "Bloating", "Nausea", "Weakness/fatigue",
            "Loss of appetite", "Regurgitation of food", "Others"
        )

        val sorted = OptionOrdering.sortChiefComplaints(bundled, Locale.ENGLISH)

        assertEquals(
            listOf(
                "Abdominal pain", "Bloating", "Body aches", "Burning sensation in chest", "Cough",
                "Epigastric pain", "Fever", "Headache", "Indigestion", "Itching", "Loose stools",
                "Loss of appetite", "Nasal congestion", "Nausea", "Regurgitation of food", "Runny nose",
                "Sneezing", "Sore throat", "Vomiting", "Weakness/fatigue", "Others"
            ),
            sorted
        )
    }

    @Test
    fun chiefComplaintSortIgnoresCaseAndKeepsUnknownSavedNames() {
        val sorted = OptionOrdering.sortChiefComplaints(
            listOf("others", "fever", "Cough", "abdominal pain", "Zoster"), Locale.ENGLISH
        )

        assertEquals(listOf("abdominal pain", "Cough", "fever", "Zoster", "others"), sorted)
    }
}
