package org.piramalswasthya.stoptb.database.room.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord

/** A household is marked synced only if it was not edited while its upload was in flight. */
@RunWith(AndroidJUnit4::class)
class HouseholdSyncMarkTest {

    private lateinit var db: InAppDb
    private lateinit var householdDao: HouseholdDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, InAppDb::class.java).allowMainThreadQueries().build()
        householdDao = db.householdDao
    }

    @After
    fun closeDb() = db.close()

    private fun household(id: Long, updatedTimeStamp: Long?) = HouseholdCache(
        householdId = id, ashaId = 1,
        locationRecord = LocationRecord(
            country = LocationEntity(1, "India"), state = LocationEntity(2, "State"),
            district = LocationEntity(3, "District"), block = LocationEntity(4, "Block"),
            village = LocationEntity(101, "Village")
        ),
        updatedTimeStamp = updatedTimeStamp, processed = "U", isDraft = false
    )

    @Test
    fun unchangedHousehold_isMarkedSynced() = runBlocking {
        householdDao.upsert(household(1L, 1_000L))
        assertEquals(1, householdDao.householdSyncedWithServer(1L, 1_000L))
        assertEquals("P", householdDao.getHousehold(1L)?.processed)
    }

    @Test
    fun householdEditedDuringUpload_staysPending() = runBlocking {
        householdDao.upsert(household(2L, 1_000L))
        // Uploaded at 1_000, then saved again before the response arrived.
        householdDao.upsert(household(2L, 2_000L))
        assertEquals(0, householdDao.householdSyncedWithServer(2L, 1_000L))
        assertEquals("U", householdDao.getHousehold(2L)?.processed)
    }

    @Test
    fun householdWithoutTimestamp_isMarkedSyncedWhenUnchanged() = runBlocking {
        householdDao.upsert(household(3L, null))
        assertEquals(1, householdDao.householdSyncedWithServer(3L, null))
        assertEquals("P", householdDao.getHousehold(3L)?.processed)
    }

    @Test
    fun householdGivenTimestampDuringUpload_staysPending() = runBlocking {
        householdDao.upsert(household(4L, null))
        householdDao.upsert(household(4L, 3_000L))
        assertEquals(0, householdDao.householdSyncedWithServer(4L, null))
        assertEquals("U", householdDao.getHousehold(4L)?.processed)
    }
}
