package org.piramalswasthya.stoptb.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.repositories.tb.acceptedDiagnosticsRow
import org.piramalswasthya.stoptb.repositories.tb.diagnosticsRowAfterUpload

/** isSputumCollected false makes the server clear its collection date, so it is sent only without a date. */
class TBDiagnosticsSaveRequestTest {

    // Same Moshi setup as AppModule.provideMoshiInstance.
    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        .adapter(TBDiagnosticsSaveRequest::class.java)

    private fun jsonFor(row: TBDiagnosticsCache) = adapter.toJson(
        TBDiagnosticsSaveRequest.from(row, benRegID = 9064978, providerServiceMapID = 1738, createdBy = "nurse1")
    )

    private fun jsonFor(collected: Boolean?, date: Long?) =
        jsonFor(TBDiagnosticsCache(benId = 1, isSputumCollected = collected, sputumCollectionDate = date))

    @Test
    fun `no sample yet sends isSputumCollected false without a date`() {
        val json = jsonFor(collected = false, date = null)

        assertTrue(json, json.contains("\"isSputumCollected\":false"))
        assertFalse(json, json.contains("sputumCollectionDate"))
    }

    @Test
    fun `a row with a date never asks the server to clear it`() {
        listOf(true, false, null).forEach { collected ->
            val json = jsonFor(collected, date = 1789324200000L)

            assertTrue(json, json.contains("\"sputumCollectionDate\":1789324200000"))
            assertFalse(json, json.contains("isSputumCollected"))
        }
    }

    @Test
    fun `an unanswered row sends neither field`() {
        val json = jsonFor(collected = null, date = null)

        assertFalse(json, json.contains("isSputumCollected"))
        assertFalse(json, json.contains("sputumCollectionDate"))
    }

    // ── After the server accepted the row ───────────────────────────────────

    private val marked = TBDiagnosticsCache(
        benId = 1, trueNatOrderId = "new-mtb", trueNatOrderStatus = "PENDING", isReferredForSputum = true,
        isSputumCollected = false, sputumSubmittedAt = "TB Screening Camp", syncState = SyncState.UNSYNCED
    )

    /** Sent again, the marker would clear a date entered on another tablet. */
    @Test
    fun `an accepted no sample yet marker is not sent again`() {
        val accepted = acceptedDiagnosticsRow(marked)

        assertEquals(marked.copy(isSputumCollected = null, syncState = SyncState.SYNCED), accepted)
        assertEquals("unchanged during the upload", accepted, diagnosticsRowAfterUpload(marked, marked))
        // A later upload of the same row, for another test.
        val json = jsonFor(accepted.copy(chestXRayResult = "Normal", syncState = SyncState.UNSYNCED))
        assertTrue(json, json.contains("\"digitalChestXrayResult\":\"Normal\""))
        assertFalse(json, json.contains("isSputumCollected"))
        assertFalse(json, json.contains("sputumCollectionDate"))
    }

    @Test
    fun `an accepted not collected answer with a reason stays and is sent again`() {
        val refused = TBDiagnosticsCache(
            benId = 1, isSputumCollected = false, reasonForDenialSputum = "Patient refused", syncState = SyncState.UNSYNCED
        )

        val accepted = acceptedDiagnosticsRow(refused)

        assertEquals(refused.copy(syncState = SyncState.SYNCED), accepted)
        val json = jsonFor(accepted)
        assertTrue(json, json.contains("\"isSputumCollected\":false"))
    }

    @Test
    fun `other accepted rows only become synced`() {
        listOf(false to 1789324200000L, true to 1789324200000L, true to null, null to null).forEach { (collected, date) ->
            val row = TBDiagnosticsCache(
                benId = 1, isSputumCollected = collected, sputumCollectionDate = date, syncState = SyncState.UNSYNCED
            )

            assertEquals(row.copy(syncState = SyncState.SYNCED), acceptedDiagnosticsRow(row))
        }
    }

    @Test
    fun `a row changed during the upload loses the accepted marker and stays queued`() {
        val changed = marked.copy(chestXRayResult = "Normal")

        val row = diagnosticsRowAfterUpload(pushed = marked, fresh = changed)!!

        assertEquals(changed.copy(isSputumCollected = null, syncState = SyncState.UNSYNCED), row)
        val json = jsonFor(row)
        assertTrue(json, json.contains("\"digitalChestXrayResult\":\"Normal\""))
        assertFalse(json, json.contains("isSputumCollected"))
    }

    @Test
    fun `other rows changed during the upload are left alone`() {
        val noMarker = marked.copy(isSputumCollected = null)
        listOf(
            "marker of a newer order" to (marked to marked.copy(trueNatOrderId = "newer-mtb")),
            "marker set during the upload" to (noMarker to marked),
            "no marker" to (noMarker to noMarker.copy(chestXRayResult = "Normal")),
            "date entered" to (marked to marked.copy(isSputumCollected = true, sputumCollectionDate = 1789324200000L))
        ).forEach { (name, rows) ->
            assertNull(name, diagnosticsRowAfterUpload(pushed = rows.first, fresh = rows.second))
        }
    }
}
