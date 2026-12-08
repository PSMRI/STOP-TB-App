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

    /** A BENEFICIARY table whose PRAGMA table_info lists [columns]. */
    private fun dbWithBeneficiaryColumns(vararg columns: String): SupportSQLiteDatabase {
        val cursor = mock(Cursor::class.java)
        var row = -1
        `when`(cursor.moveToNext()).thenAnswer { ++row < columns.size }
        `when`(cursor.getColumnIndexOrThrow("name")).thenReturn(0)
        `when`(cursor.getString(0)).thenAnswer { columns[row] }
        val db = mock(SupportSQLiteDatabase::class.java)
        `when`(db.query("PRAGMA table_info(BENEFICIARY)")).thenReturn(cursor)
        return db
    }

    @Test
    fun migration79To80AddsNullableTokenId() {
        val db = dbWithBeneficiaryColumns("beneficiaryId", "benRegId")
        InAppDb.MIGRATION_79_80.migrate(db)
        verify(db).execSQL("ALTER TABLE BENEFICIARY ADD COLUMN tokenId INTEGER")
    }

    @Test
    fun migration79To80SkipsAnExistingTokenId() {
        val db = dbWithBeneficiaryColumns("beneficiaryId", "tokenId")
        InAppDb.MIGRATION_79_80.migrate(db)
        verify(db, never()).execSQL(anyString())
    }
}
