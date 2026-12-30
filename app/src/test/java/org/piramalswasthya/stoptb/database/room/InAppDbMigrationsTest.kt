package org.piramalswasthya.stoptb.database.room

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

/**
 * InAppDb no longer wipes the database when a migration is missing, so a missing
 * migration must be caught here rather than on field devices.
 */
class InAppDbMigrationsTest {

    @Test
    fun everyVersionHasAMigrationToTheNext() {
        val nextVersionByStart = InAppDb.MIGRATIONS.associate { it.startVersion to it.endVersion }
        for (version in InAppDb.OLDEST_MIGRATABLE_VERSION until InAppDb.DB_VERSION) {
            assertEquals(
                "No migration from version $version; add MIGRATION_${version}_${version + 1} to InAppDb.MIGRATIONS",
                version + 1,
                nextVersionByStart[version]
            )
        }
    }

    @Test
    fun noVersionHasTwoMigrations() {
        val starts = InAppDb.MIGRATIONS.map { it.startVersion }
        assertEquals("Duplicate start versions: $starts", starts.size, starts.toSet().size)
    }

    @Test
    fun lastMigrationReachesTheCurrentVersion() {
        assertTrue(InAppDb.MIGRATIONS.any { it.endVersion == InAppDb.DB_VERSION })
    }

    /** A cursor over PRAGMA table_info rows listing [columns]. */
    private fun tableInfoCursor(vararg columns: String): Cursor {
        val cursor = mock(Cursor::class.java)
        var row = -1
        `when`(cursor.moveToNext()).thenAnswer { ++row < columns.size }
        `when`(cursor.getColumnIndexOrThrow("name")).thenReturn(0)
        `when`(cursor.getString(0)).thenAnswer { columns[row] }
        return cursor
    }

    /**
     * BENEFICIARY lists [columns]; TB_SCREENING already has visitCode, which MIGRATION_81_82
     * also checks.
     */
    private fun dbWithBeneficiaryColumns(vararg columns: String): SupportSQLiteDatabase {
        val db = mock(SupportSQLiteDatabase::class.java)
        // Built first: Mockito can't stub a cursor inside another stubbing's thenReturn.
        val beneficiary = tableInfoCursor(*columns)
        val screening = tableInfoCursor("id", "visitCode")
        `when`(db.query("PRAGMA table_info(BENEFICIARY)")).thenReturn(beneficiary)
        `when`(db.query("PRAGMA table_info(TB_SCREENING)")).thenReturn(screening)
        return db
    }

    @Test
    fun migration81To82AddsNullableTokenId() {
        val db = dbWithBeneficiaryColumns("beneficiaryId", "benRegId")
        InAppDb.MIGRATION_81_82.migrate(db)
        verify(db).execSQL("ALTER TABLE BENEFICIARY ADD COLUMN tokenId INTEGER")
    }

    @Test
    fun migration81To82SkipsAnExistingTokenId() {
        val db = dbWithBeneficiaryColumns("beneficiaryId", "tokenId")
        InAppDb.MIGRATION_81_82.migrate(db)
        verify(db, never()).execSQL(anyString())
    }

    private fun dbWithVitalColumns(vararg columns: String): SupportSQLiteDatabase {
        val db = mock(SupportSQLiteDatabase::class.java)
        val vitals = tableInfoCursor(*columns)
        `when`(db.query("PRAGMA table_info(BEN_VITALS)")).thenReturn(vitals)
        return db
    }

    @Test
    fun migration82To83AddsNullableHaemoglobin() {
        val db = dbWithVitalColumns("benId", "spo2")
        InAppDb.MIGRATION_82_83.migrate(db)
        verify(db).execSQL("ALTER TABLE BEN_VITALS ADD COLUMN haemoglobin REAL")
    }

    @Test
    fun migration82To83SkipsAnExistingHaemoglobin() {
        val db = dbWithVitalColumns("benId", "spo2", "haemoglobin")
        InAppDb.MIGRATION_82_83.migrate(db)
        verify(db, never()).execSQL(anyString())
    }

    /** FILL uses the current rules, which read haemoglobin, so the column must be added first. */
    @Test
    fun migration80To81AddsHaemoglobinBeforeFillingTheSummary() {
        val db = dbWithVitalColumns("benId", "spo2")
        val noTriggers = tableInfoCursor()
        `when`(db.query(org.mockito.Mockito.contains("sqlite_master"))).thenReturn(noTriggers)
        InAppDb.MIGRATION_80_81.migrate(db)
        val order = org.mockito.Mockito.inOrder(db)
        order.verify(db).execSQL("ALTER TABLE BEN_VITALS ADD COLUMN haemoglobin REAL")
        order.verify(db).execSQL(TbBenSummarySql.FILL)
    }
}
