package org.piramalswasthya.stoptb.configuration

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TbHistoryTest {

    // --- TB Care alert ---

    @Test
    fun `any one of the three answers yes shows TB Care`() {
        assertThat(TbHistory.isTbCare(true, false, false)).isTrue()
        assertThat(TbHistory.isTbCare(false, true, false)).isTrue()
        assertThat(TbHistory.isTbCare(false, false, true)).isTrue()
        assertThat(TbHistory.isTbCare(true, true, true)).isTrue()
    }

    @Test
    fun `all three answers no does not show TB Care`() {
        assertThat(TbHistory.isTbCare(false, false, false)).isFalse()
    }

    @Test
    fun `unanswered questions do not show TB Care until one is yes`() {
        assertThat(TbHistory.isTbCare(null, null, null)).isFalse()
        assertThat(TbHistory.isTbCare(null, false, null)).isFalse()
        assertThat(TbHistory.isTbCare(null, null, true)).isTrue()
    }

    // --- treatment completion duration ---

    @Test
    fun `duration is saved only when history of TB is yes`() {
        assertThat(TbHistory.durationToSave(true, "6")).isEqualTo(6)
        assertThat(TbHistory.durationToSave(false, "6")).isNull()
        assertThat(TbHistory.durationToSave(null, "6")).isNull()
    }

    @Test
    fun `duration must be between 1 and 99`() {
        assertThat(TbHistory.durationToSave(true, "1")).isEqualTo(1)
        assertThat(TbHistory.durationToSave(true, "99")).isEqualTo(99)
        assertThat(TbHistory.durationToSave(true, "0")).isNull()
        assertThat(TbHistory.durationToSave(true, "100")).isNull()
    }

    @Test
    fun `blank or non-numeric duration is not saved`() {
        assertThat(TbHistory.durationToSave(true, null)).isNull()
        assertThat(TbHistory.durationToSave(true, "")).isNull()
        assertThat(TbHistory.durationToSave(true, "abc")).isNull()
        assertThat(TbHistory.durationToSave(true, " 12 ")).isEqualTo(12)
    }

    // --- unit ---

    @Test
    fun `unit options are months then years`() {
        assertThat(TbHistory.UNITS).containsExactly("Months", "Years").inOrder()
    }

    @Test
    fun `unit is saved in English from the selected option, only when history of TB is yes`() {
        assertThat(TbHistory.unitToSave(true, 0)).isEqualTo("Months")
        assertThat(TbHistory.unitToSave(true, 1)).isEqualTo("Years")
        assertThat(TbHistory.unitToSave(true, -1)).isNull()
        assertThat(TbHistory.unitToSave(false, 1)).isNull()
    }

    @Test
    fun `saved or pulled unit finds its option, ignoring case and plural`() {
        assertThat(TbHistory.unitIndex("Months")).isEqualTo(0)
        assertThat(TbHistory.unitIndex("month")).isEqualTo(0)
        assertThat(TbHistory.unitIndex(" YEARS ")).isEqualTo(1)
        assertThat(TbHistory.unitIndex("Year")).isEqualTo(1)
        assertThat(TbHistory.unitIndex("Weeks")).isEqualTo(-1)
        assertThat(TbHistory.unitIndex(null)).isEqualTo(-1)
    }

    // --- pull ---

    @Test
    fun `server that sends the field decides the value`() {
        assertThat(TbHistory.fromServer(true, 3, true, 6)).isEqualTo(3)
        assertThat(TbHistory.fromServer<Int>(true, null, true, 6)).isNull()
    }

    @Test
    fun `server without the field keeps the device value unless history of TB is no`() {
        assertThat(TbHistory.fromServer<Int>(false, null, true, 6)).isEqualTo(6)
        assertThat(TbHistory.fromServer<Int>(false, null, null, 6)).isEqualTo(6)
        assertThat(TbHistory.fromServer<Int>(false, null, false, 6)).isNull()
    }
}
