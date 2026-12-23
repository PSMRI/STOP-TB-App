package org.piramalswasthya.stoptb.configuration

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.InputType
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache

/** The X-ray section is hidden for a pregnant beneficiary, but a recorded result stays visible. */
@RunWith(AndroidJUnit4::class)
class TBSuspectedQuickDatasetPregnancyTest {

    private val benId = 1L
    private val pregnantScreening = TBScreeningCache(benId = benId, keyPopulationRiskFactors = listOf(TbReferralRules.PREGNANCY))

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val xrayReferralTitle = context.getString(R.string.tb_referred_for_digital_chest_xray)

    private fun dataset() = TBSuspectedQuickDataset(context, Languages.ENGLISH)

    @Test
    fun aRecordedXrayResultIsShownReadOnly() = runBlocking {
        val ds = dataset()
        val saved = TBDiagnosticsCache(
            benId = benId, isReferredForDigitalChestXray = true, isChestXRayDone = true,
            xrayOrderId = "ext-1", xrayOrderStatus = "COMPLETED", chestXRayResult = "Normal"
        )

        ds.setUpPage(ben = null, screening = pregnantScreening, saved = saved)

        val result = ds.listFlow.value.single { it.id == ds.digitalChestXrayResult.id }
        assertEquals("Normal", result.value)
        assertEquals(InputType.TEXT_VIEW, result.inputType)
        assertFalse(result.isEnabled)
        assertFalse(ds.listFlow.value.any { it.title == xrayReferralTitle })
    }

    @Test
    fun noRecordedResultHidesTheWholeSection() = runBlocking {
        val ds = dataset()

        ds.setUpPage(ben = null, screening = pregnantScreening, saved = TBDiagnosticsCache(benId = benId))

        assertFalse(ds.listFlow.value.any { it.id == ds.digitalChestXrayResult.id })
        assertFalse(ds.listFlow.value.any { it.title == xrayReferralTitle })
    }
}
