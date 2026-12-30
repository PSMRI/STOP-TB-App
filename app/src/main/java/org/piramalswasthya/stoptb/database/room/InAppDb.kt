package org.piramalswasthya.stoptb.database.room

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.piramalswasthya.stoptb.database.converters.GenderConverter
import org.piramalswasthya.stoptb.database.converters.LocationEntityListConverter
import org.piramalswasthya.stoptb.database.converters.ScreeningStatusConverter
import org.piramalswasthya.stoptb.database.converters.StringListConverter
import org.piramalswasthya.stoptb.database.converters.SyncStateConverter
import org.piramalswasthya.stoptb.database.room.dao.ABHAGenratedDao
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.BeneficiaryIdsAvailDao
import org.piramalswasthya.stoptb.database.room.dao.ChiefComplaintMasterDao
import org.piramalswasthya.stoptb.database.room.dao.ClinicalAssessmentDao
import org.piramalswasthya.stoptb.database.room.dao.CxrRetestDao
import org.piramalswasthya.stoptb.database.room.dao.DataMissingBenInfoDao
import org.piramalswasthya.stoptb.database.room.dao.DrugMasterDao
import org.piramalswasthya.stoptb.database.room.dao.HouseholdDao
import org.piramalswasthya.stoptb.database.room.dao.SyncDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.room.dao.VitalDao
import org.piramalswasthya.stoptb.model.ABHAModel
import org.piramalswasthya.stoptb.helpers.DatabaseKeyManager
import org.piramalswasthya.stoptb.helpers.RoomDbEncryptionHelper
import org.piramalswasthya.stoptb.model.BenBasicCache
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.ChiefComplaintMasterCache
import org.piramalswasthya.stoptb.model.DrugItemMasterCache
import org.piramalswasthya.stoptb.model.DrugFormMasterCache
import org.piramalswasthya.stoptb.model.DrugFrequencyMasterCache
import org.piramalswasthya.stoptb.model.DrugDurationUnitMasterCache
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.GeneralOpdPrescription
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.VitalCache
import org.piramalswasthya.stoptb.model.VisitCategoryMasterCache
import org.piramalswasthya.stoptb.model.dynamicEntity.DynamicFormEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.FormVersionEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.FormSectionEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.SectionQuestionEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.QuestionOptionEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.QuestionValidationEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.OptionConditionEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingFormResponseView
import org.piramalswasthya.stoptb.model.dynamicEntity.FormResponseEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.SectionResponseEntity
import org.piramalswasthya.stoptb.model.dynamicEntity.QuestionResponseEntity
import org.piramalswasthya.stoptb.database.room.dao.dynamicSchemaDao.DynamicFormMetadataDao
import org.piramalswasthya.stoptb.database.room.dao.dynamicSchemaDao.CounsellingFormResponseDao
import org.piramalswasthya.stoptb.model.ClinicalAssessmentBen
import org.piramalswasthya.stoptb.model.CxrRetestRequest
import org.piramalswasthya.stoptb.model.DataMissingBenInfo
import org.piramalswasthya.stoptb.model.TbBenSummary
import org.piramalswasthya.stoptb.model.BenSearchFts
import org.piramalswasthya.stoptb.model.MissingDataInfoStatusConverter


@Database(
    entities = [
        HouseholdCache::class,
        BenRegCache::class,
        BeneficiaryIdsAvail::class,
        TBScreeningCache::class,
        TBSuspectedCache::class,
        ABHAModel::class,
        TBConfirmedTreatmentCache::class,
        VitalCache::class,
        VisitCategoryMasterCache::class,
        ChiefComplaintMasterCache::class,
        DrugItemMasterCache::class,
        DrugFormMasterCache::class,
        DrugFrequencyMasterCache::class,
        DrugDurationUnitMasterCache::class,
        GeneralOpdCache::class,
        GeneralOpdPrescription::class,
        TBDiagnosticsCache::class,
        DynamicFormEntity::class,
        FormVersionEntity::class,
        FormSectionEntity::class,
        SectionQuestionEntity::class,
        QuestionOptionEntity::class,
        QuestionValidationEntity::class,
        OptionConditionEntity::class,
        FormResponseEntity::class,
        SectionResponseEntity::class,
        QuestionResponseEntity::class,
        DataMissingBenInfo::class,
        TbBenSummary::class,
        BenSearchFts::class,
        CxrRetestRequest::class,
        ClinicalAssessmentBen::class
    ],
    views = [BenBasicCache::class, CounsellingFormResponseView::class],
    version = InAppDb.DB_VERSION, exportSchema = true
)
@TypeConverters(
    LocationEntityListConverter::class,
    SyncStateConverter::class,
    StringListConverter::class,
    GenderConverter::class,
    ScreeningStatusConverter::class,
    MissingDataInfoStatusConverter::class
)
abstract class InAppDb : RoomDatabase() {
    abstract fun syncVillageCountsDao(): org.piramalswasthya.stoptb.database.room.dao.SyncVillageCountsDao

    abstract val benIdGenDao: BeneficiaryIdsAvailDao
    abstract val householdDao: HouseholdDao
    abstract val benDao: BenDao
    abstract val dataMissingBenInfoDao: DataMissingBenInfoDao
    abstract val chiefComplaintMasterDao: ChiefComplaintMasterDao
    abstract val drugMasterDao: DrugMasterDao
    abstract val tbDao: TBDao
    abstract val abhaGenratedDao: ABHAGenratedDao
    abstract fun dynamicFormMetadataDao(): DynamicFormMetadataDao
    abstract fun counsellingFormResponseDao(): CounsellingFormResponseDao
    abstract val syncDao: SyncDao
    abstract val vitalDao: VitalDao
    abstract val cxrRetestDao: CxrRetestDao
    abstract val clinicalAssessmentDao: ClinicalAssessmentDao

    companion object {
        @Volatile
        private var INSTANCE: InAppDb? = null

        /**
         * Reads, and every suspend DAO call outside a transaction, run here.
         * Sized above the pull's write concurrency so a pull in progress can never consume
         * every thread and leave UI queries - Paging's load() in particular - unscheduled.
         */
        private val queryExecutor: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newFixedThreadPool(8) { runnable ->
                Thread(runnable, "stoptb-room-query").apply { isDaemon = true }
            }

        /**
         * withTransaction blocks run here, on their own pool, so a page-long write transaction
         * blocks only other transactions and never a read. Must stay above 1: Room can deadlock
         * on a single-threaded transaction executor if a transaction ever awaits another.
         */
        private val transactionExecutor: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newFixedThreadPool(4) { runnable ->
                Thread(runnable, "stoptb-room-txn").apply { isDaemon = true }
            }

        fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
            val cursor = db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(tableName)
            )
            val exists = cursor.count > 0
            cursor.close()
            return exists
        }

        fun columnExists(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String
        ): Boolean {
            val cursor = db.query("PRAGMA table_info($tableName)")
            while (cursor.moveToNext()) {
                if (cursor.getString(cursor.getColumnIndexOrThrow("name")) == columnName) {
                    cursor.close()
                    return true
                }
            }
            cursor.close()
            return false
        }

        // SQLite's CREATE TABLE grammar forbids a column-def after any table-constraint
        // (PRIMARY KEY/FOREIGN KEY/UNIQUE/CHECK/CONSTRAINT), so new column defs must be
        // inserted before the first one. The stored sqlite_master SQL for a table can have
        // arbitrary whitespace (including newlines) between the preceding comma and the
        // constraint keyword depending on how the table was originally created, so a plain
        // ", PRIMARY KEY(" substring search is not reliable — use a whitespace-tolerant regex.
        private val TABLE_CONSTRAINT_REGEX =
            Regex(",\\s*(PRIMARY KEY|FOREIGN KEY|UNIQUE|CHECK|CONSTRAINT)\\b", RegexOption.IGNORE_CASE)

        fun insertColumnDefsBeforeTableConstraints(sql: String, columnDefs: String): String {
            val match = TABLE_CONSTRAINT_REGEX.find(sql)
            return if (match != null) {
                sql.substring(0, match.range.first) + ", $columnDefs" + sql.substring(match.range.first)
            } else {
                val lastParen = sql.lastIndexOf(')')
                sql.substring(0, lastParen) + ", $columnDefs" + sql.substring(lastParen)
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `BEN_VITALS` (
                        `benId` INTEGER NOT NULL,
                        `benRegId` INTEGER NOT NULL DEFAULT 0,
                        `capturedAt` INTEGER NOT NULL,
                        `temperature` REAL,
                        `pulseRate` INTEGER,
                        `bpSystolic` INTEGER,
                        `bpDiastolic` INTEGER,
                        `respiratoryRate` INTEGER,
                        `spo2` INTEGER,
                        `height` REAL,
                        `weight` REAL,
                        `bmi` REAL,
                        `rbs` REAL,
                        `pallorId` INTEGER,
                        `pallor` TEXT,
                        `icterusId` INTEGER,
                        `icterus` TEXT,
                        `cyanosisId` INTEGER,
                        `cyanosis` TEXT,
                        `clubbingId` INTEGER,
                        `clubbing` TEXT,
                        `lymphadenopathyId` INTEGER,
                        `lymphadenopathy` TEXT,
                        `oedemaId` INTEGER,
                        `oedema` TEXT,
                        `keyPopulationRiskFactorIds` TEXT,
                        `keyPopulationRiskFactors` TEXT,
                        `hivStatusId` INTEGER,
                        `hivStatus` TEXT,
                        `referralToHwcNeeded` INTEGER,
                        `referralTriggers` TEXT,
                        `syncState` INTEGER NOT NULL,
                        PRIMARY KEY(`benId`),
                        FOREIGN KEY(`benId`) REFERENCES `BENEFICIARY`(`beneficiaryId`) ON UPDATE CASCADE ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `ind_vitals_ben` ON `BEN_VITALS` (`benId`)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_SUSPECTED", "isLiquidCultureConducted")) {
                    database.execSQL(
                        "ALTER TABLE TB_SUSPECTED ADD COLUMN isLiquidCultureConducted INTEGER DEFAULT NULL"
                    )
                }
                if (!columnExists(database, "TB_SUSPECTED", "liquidCultureResult")) {
                    database.execSQL(
                        "ALTER TABLE TB_SUSPECTED ADD COLUMN liquidCultureResult TEXT DEFAULT NULL"
                    )
                }
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addLocationRecordExtraColumns(database, "BENEFICIARY")
                addLocationRecordExtraColumns(database, "HOUSEHOLD")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addVitalGeneralExaminationColumns(database)
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addVitalGeneralExaminationIdColumns(database)
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addTBScreeningReferralColumns(database)
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP TABLE IF EXISTS `GENERAL_OPD`")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `GENERAL_OPD` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `benId` INTEGER NOT NULL,
                        `visitDate` INTEGER NOT NULL,
                        `chiefComplaints` TEXT,
                        `medications` TEXT,
                        `dosage` TEXT,
                        `frequency` TEXT,
                        `duration` TEXT,
                        `notes` TEXT,
                        `syncState` INTEGER NOT NULL,
                        FOREIGN KEY(`benId`) REFERENCES `BENEFICIARY`(`beneficiaryId`) ON UPDATE CASCADE ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `ind_general_opd_ben` ON `GENERAL_OPD` (`benId`)"
                )
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_SUSPECTED", "recommendedForLiquidCultureTest")) {
                    database.execSQL(
                        "ALTER TABLE TB_SUSPECTED ADD COLUMN recommendedForLiquidCultureTest INTEGER DEFAULT NULL"
                    )
                }
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `TB_DIAGNOSTICS` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `benId` INTEGER NOT NULL,
                        `visitDate` INTEGER NOT NULL,
                        `nikshayId` TEXT,
                        `isChestXRayDone` INTEGER,
                        `chestXRayResult` TEXT,
                        `isSputumCollected` INTEGER,
                        `sputumSubmittedAt` TEXT,
                        `isNaatConducted` INTEGER,
                        `naatResult` TEXT,
                        `recommendedForLiquidCultureTest` INTEGER,
                        `isLiquidCultureConducted` INTEGER,
                        `liquidCultureResult` TEXT,
                        `isTBConfirmed` INTEGER,
                        `isConfirmed` INTEGER NOT NULL,
                        `latitude` REAL,
                        `longitude` REAL,
                        `address` TEXT,
                        `syncState` INTEGER NOT NULL,
                        FOREIGN KEY(`benId`) REFERENCES `BENEFICIARY`(`beneficiaryId`) ON UPDATE CASCADE ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `ind_tb_diagnostics_ben` ON `TB_DIAGNOSTICS` (`benId`)"
                )
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "personFrom TEXT DEFAULT NULL",
                    "personFromId INTEGER DEFAULT NULL",
                    "typeOfCaseFinding TEXT DEFAULT NULL",
                    "typeOfCaseFindingId INTEGER DEFAULT NULL",
                    "mobileNumberAvailable INTEGER DEFAULT NULL",
                    "address TEXT DEFAULT NULL",
                    "height REAL DEFAULT NULL",
                    "weight REAL DEFAULT NULL",
                    "bmi REAL DEFAULT NULL",
                    "temperature REAL DEFAULT NULL"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "BENEFICIARY", columnName)) {
                        database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "BENEFICIARY", "nikshayId")) {
                    database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN nikshayId TEXT DEFAULT NULL")
                }
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "BENEFICIARY", "serverUpdatedDate")) {
                    database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN serverUpdatedDate INTEGER DEFAULT NULL")
                }
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val tables = listOf(
                    "TB_SCREENING",
                    "TB_SUSPECTED",
                    "TB_DIAGNOSTICS",
                    "GENERAL_OPD",
                    "BEN_VITALS",
                    "TB_CONFIRMED_TREATMENT",
                    "MALARIA_CONFIRMED",
                    "USER"
                )
                tables.forEach { tableName ->
                    if (tableExists(database, tableName) && !columnExists(database, tableName, "serverUpdatedDate")) {
                        database.execSQL("ALTER TABLE $tableName ADD COLUMN serverUpdatedDate INTEGER DEFAULT NULL")
                    }
                }
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val benColumns = listOf(
                    "gpsLatitude REAL DEFAULT NULL",
                    "gpsLongitude REAL DEFAULT NULL",
                    "digipin TEXT DEFAULT NULL",
                    "gpsTimestamp TEXT DEFAULT NULL",
                    "isGpsUnavailable INTEGER NOT NULL DEFAULT 0",
                    "gpsUnavailableReason TEXT DEFAULT NULL"
                )
                benColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "BENEFICIARY", columnName)) {
                        database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val householdColumns = listOf(
                    "gpsLatitude REAL DEFAULT NULL",
                    "gpsLongitude REAL DEFAULT NULL",
                    "digipin TEXT DEFAULT NULL",
                    "gpsTimestamp TEXT DEFAULT NULL",
                    "isGpsUnavailable INTEGER NOT NULL DEFAULT 0",
                    "gpsUnavailableReason TEXT DEFAULT NULL"
                )
                householdColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "HOUSEHOLD", columnName)) {
                        database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val newColumns = listOf(
                    "isReferredForDigitalChestXray INTEGER DEFAULT NULL",
                    "reasonForDenialChestXray TEXT DEFAULT NULL",
                    "reasonForDenialChestXrayOther TEXT DEFAULT NULL",
                    "reasonNotConductedChestXray TEXT DEFAULT NULL",
                    "reasonNotConductedChestXrayOther TEXT DEFAULT NULL",
                    "reasonForDenialSputum TEXT DEFAULT NULL",
                    "reasonForDenialSputumOther TEXT DEFAULT NULL",
                    "reasonNotConductedNaat TEXT DEFAULT NULL",
                    "reasonNotConductedNaatOther TEXT DEFAULT NULL"
                )
                newColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_DIAGNOSTICS", columnName)) {
                        database.execSQL(
                            "ALTER TABLE TB_DIAGNOSTICS ADD COLUMN $columnDefinition"
                        )
                    }
                }
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(database: SupportSQLiteDatabase) {

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_dynamic_form` (
                        `formId` INTEGER NOT NULL, 
                        `formUuid` TEXT NOT NULL, 
                        `formName` TEXT NOT NULL, 
                        `formType` TEXT NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`formId`)
                    )
                """.trimIndent())

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_form_version` (
                        `versionId` INTEGER NOT NULL, 
                        `formId` INTEGER NOT NULL, 
                        `versionNumber` INTEGER NOT NULL, 
                        `isActive` INTEGER NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`versionId`), 
                        FOREIGN KEY(`formId`) REFERENCES `t_dynamic_form`(`formId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_form_version_formId` ON `t_form_version` (`formId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_form_section` (
                        `sectionId` INTEGER NOT NULL, 
                        `versionId` INTEGER NOT NULL, 
                        `sectionName` TEXT NOT NULL, 
                        `sectionOrder` INTEGER NOT NULL, 
                        `sectionPhase` TEXT NOT NULL, 
                        `sectionUuid` TEXT, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`sectionId`), 
                        FOREIGN KEY(`versionId`) REFERENCES `t_form_version`(`versionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_form_section_versionId` ON `t_form_section` (`versionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_section_question` (
                        `questionId` INTEGER NOT NULL, 
                        `sectionId` INTEGER NOT NULL, 
                        `questionText` TEXT NOT NULL, 
                        `questionType` TEXT NOT NULL, 
                        `questionOrder` INTEGER NOT NULL, 
                        `isRequired` INTEGER NOT NULL, 
                        `questionUuid` TEXT, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`questionId`), 
                        FOREIGN KEY(`sectionId`) REFERENCES `t_form_section`(`sectionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_section_question_sectionId` ON `t_section_question` (`sectionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_question_option` (
                        `optionId` INTEGER NOT NULL, 
                        `questionId` INTEGER NOT NULL, 
                        `optionText` TEXT NOT NULL, 
                        `optionValue` TEXT NOT NULL, 
                        `optionOrder` INTEGER NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`optionId`), 
                        FOREIGN KEY(`questionId`) REFERENCES `t_section_question`(`questionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_question_option_questionId` ON `t_question_option` (`questionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_question_validation` (
                        `validationId` INTEGER NOT NULL, 
                        `questionId` INTEGER NOT NULL, 
                        `validationType` TEXT NOT NULL, 
                        `validationValue` TEXT, 
                        `errorMessage` TEXT NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`validationId`), 
                        FOREIGN KEY(`questionId`) REFERENCES `t_section_question`(`questionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_question_validation_questionId` ON `t_question_validation` (`questionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_option_condition` (
                        `conditionId` INTEGER NOT NULL, 
                        `optionId` INTEGER NOT NULL, 
                        `targetQuestionId` INTEGER NOT NULL, 
                        `actionType` TEXT NOT NULL, 
                        `isFulfilledValue` INTEGER NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`conditionId`), 
                        FOREIGN KEY(`optionId`) REFERENCES `t_question_option`(`optionId`) ON UPDATE NO ACTION ON DELETE CASCADE, 
                        FOREIGN KEY(`targetQuestionId`) REFERENCES `t_section_question`(`questionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_option_condition_optionId` ON `t_option_condition` (`optionId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_option_condition_targetQuestionId` ON `t_option_condition` (`targetQuestionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_form_response` (
                        `responseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `beneficiaryId` INTEGER NOT NULL, 
                        `formVersionId` INTEGER NOT NULL, 
                        `status` TEXT NOT NULL, 
                        `lastVisitedSectionId` INTEGER, 
                        `syncStatus` TEXT NOT NULL DEFAULT 'UNSYNCED', 
                        `syncedAt` INTEGER, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        FOREIGN KEY(`formVersionId`) REFERENCES `t_form_version`(`versionId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                """.trimIndent())
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_t_form_response_beneficiaryId` ON `t_form_response` (`beneficiaryId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_form_response_formVersionId` ON `t_form_response` (`formVersionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_section_response` (
                        `sectionResponseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `formResponseId` INTEGER NOT NULL, 
                        `sectionId` INTEGER NOT NULL, 
                        `completedAt` INTEGER, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        FOREIGN KEY(`formResponseId`) REFERENCES `t_form_response`(`responseId`) ON UPDATE NO ACTION ON DELETE CASCADE, 
                        FOREIGN KEY(`sectionId`) REFERENCES `t_form_section`(`sectionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_section_response_formResponseId` ON `t_section_response` (`formResponseId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_section_response_sectionId` ON `t_section_response` (`sectionId`)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_t_section_response_formResponseId_sectionId` ON `t_section_response` (`formResponseId`, `sectionId`)")

                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `t_question_response` (
                        `questionResponseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `sectionResponseId` INTEGER NOT NULL, 
                        `questionId` INTEGER NOT NULL, 
                        `optionId` INTEGER, 
                        `answerText` TEXT, 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        FOREIGN KEY(`sectionResponseId`) REFERENCES `t_section_response`(`sectionResponseId`) ON UPDATE NO ACTION ON DELETE CASCADE, 
                        FOREIGN KEY(`questionId`) REFERENCES `t_section_question`(`questionId`) ON UPDATE NO ACTION ON DELETE CASCADE, 
                        FOREIGN KEY(`optionId`) REFERENCES `t_question_option`(`optionId`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_question_response_sectionResponseId` ON `t_question_response` (`sectionResponseId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_question_response_questionId` ON `t_question_response` (`questionId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_t_question_response_optionId` ON `t_question_response` (`optionId`)")
                if (!columnExists(database, "t_form_section", "sectionUuid")) {
                    database.execSQL("ALTER TABLE t_form_section ADD COLUMN sectionUuid TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "t_section_question", "questionUuid")) {
                    database.execSQL("ALTER TABLE t_section_question ADD COLUMN questionUuid TEXT DEFAULT NULL")
                }
                val householdColumns =  listOf(
                    "gpsLatitude REAL DEFAULT NULL",
                    "gpsLongitude REAL DEFAULT NULL",
                    "digipin TEXT DEFAULT NULL",
                    "gpsTimestamp TEXT DEFAULT NULL",
                    "isGpsUnavailable INTEGER NOT NULL DEFAULT 0",
                    "gpsUnavailableReason TEXT DEFAULT NULL"
                )
                householdColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "HOUSEHOLD", columnName)) {
                        database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                    }
                }


                val benColumns = listOf(
                    "gpsLatitude REAL DEFAULT NULL",
                    "gpsLongitude REAL DEFAULT NULL",
                    "digipin TEXT DEFAULT NULL",
                    "gpsTimestamp TEXT DEFAULT NULL",
                    "isGpsUnavailable INTEGER NOT NULL DEFAULT 0",
                    "gpsUnavailableReason TEXT DEFAULT NULL"
                )
                benColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "BENEFICIARY", columnName)) {
                        database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "t_dynamic_form", "followUpDelayDays")) {
                    database.execSQL(
                        """
                        ALTER TABLE t_dynamic_form
                        ADD COLUMN followUpDelayDays INTEGER NOT NULL DEFAULT -1
                        """.trimIndent()
                    )
                }
                if (!columnExists(database, "t_section_question", "serverQuestionId")) {
                    database.execSQL("ALTER TABLE t_section_question ADD COLUMN serverQuestionId INTEGER DEFAULT NULL")
                }
                if (!columnExists(database, "t_question_option", "serverOptionId")) {
                    database.execSQL("ALTER TABLE t_question_option ADD COLUMN serverOptionId INTEGER DEFAULT NULL")
                }
                // Delete child tables first to satisfy FK constraints (t_form_response
                // references t_form_version with ON DELETE RESTRICT).
                database.execSQL("DELETE FROM t_question_response")
                database.execSQL("DELETE FROM t_section_response")
                database.execSQL("DELETE FROM t_form_response")
                database.execSQL("DELETE FROM t_question_option")
                database.execSQL("DELETE FROM t_section_question")
                database.execSQL("DELETE FROM t_form_section")
                database.execSQL("DELETE FROM t_form_version")
                database.execSQL("DELETE FROM t_dynamic_form")
            }
        }


        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "t_form_section", "sectionNameHindi")) {
                    database.execSQL("ALTER TABLE t_form_section ADD COLUMN sectionNameHindi TEXT")
                }
                if (!columnExists(database, "t_section_question", "questionTextHindi")) {
                    database.execSQL("ALTER TABLE t_section_question ADD COLUMN questionTextHindi TEXT")
                }
                if (!columnExists(database, "t_question_option", "optionTextHindi")) {
                    database.execSQL("ALTER TABLE t_question_option ADD COLUMN optionTextHindi TEXT")
                }
            }
        }

        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "t_form_response", "sectionsFilled")) {
                    database.execSQL("ALTER TABLE t_form_response ADD COLUMN sectionsFilled INTEGER DEFAULT NULL")
                }
                if (!columnExists(database, "t_form_response", "totalSections")) {
                    database.execSQL("ALTER TABLE t_form_response ADD COLUMN totalSections INTEGER DEFAULT NULL")
                }

                if (!columnExists(database, "BENEFICIARY", "pinCode")) {
                    database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN pinCode TEXT")
                }


                if (!columnExists(database, "t_form_section", "isEditable")) {
                    database.execSQL("ALTER TABLE t_form_section ADD COLUMN isEditable INTEGER NOT NULL DEFAULT 0")
                }
            }
        }
        /*   private val MIGRATION_23_24 = object : Migration(23, 24) {
               override fun migrate(database: SupportSQLiteDatabase) {
                   val householdFamilyColumns = listOf(
                       "fam_totalHhMembers INTEGER DEFAULT NULL",
                       "fam_isRegisteredAtCampSite TEXT DEFAULT NULL",
                       "fam_isRegisteredAtCampSiteId INTEGER NOT NULL DEFAULT 0"
                   )
                   householdFamilyColumns.forEach { columnDefinition ->
                       val columnName = columnDefinition.substringBefore(" ")
                       if (!columnExists(database, "HOUSEHOLD", columnName)) {
                           database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                       }
                   }
               }
           }
   */

        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(database: SupportSQLiteDatabase) {
                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='BENEFICIARY'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }

                if (originalSql.isNotEmpty()) {
                    var newSql = originalSql.replace("CREATE TABLE `BENEFICIARY`", "CREATE TABLE `BENEFICIARY_new`")
                    newSql = newSql.replace("CREATE TABLE BENEFICIARY", "CREATE TABLE BENEFICIARY_new")
                    newSql = newSql.replace("`householdId` INTEGER NOT NULL", "`householdId` INTEGER")
                    newSql = newSql.replace("householdId INTEGER NOT NULL", "householdId INTEGER")

                    database.execSQL(newSql)

                    database.execSQL("ALTER TABLE `BENEFICIARY_new` ADD COLUMN `isNonHH` INTEGER NOT NULL DEFAULT 0")
                    database.execSQL("ALTER TABLE `BENEFICIARY_new` ADD COLUMN `placeOfCurrentLiving` INTEGER DEFAULT NULL")
                    database.execSQL("ALTER TABLE `BENEFICIARY_new` ADD COLUMN `otherPlaceOfCurrentLiving` TEXT DEFAULT NULL")
                    database.execSQL("ALTER TABLE `BENEFICIARY_new` ADD COLUMN `institutionName` TEXT DEFAULT NULL")

                    val columns = ArrayList<String>()
                    database.query("PRAGMA table_info(`BENEFICIARY`)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        while (cursor.moveToNext()) {
                            columns.add(cursor.getString(nameIndex))
                        }
                    }
                    val columnsCsv = columns.joinToString(", ") { "`$it`" }

                    database.execSQL("INSERT INTO `BENEFICIARY_new` ($columnsCsv) SELECT $columnsCsv FROM `BENEFICIARY`")

                    val indexSqls = ArrayList<String>()
                    database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='BENEFICIARY' AND sql IS NOT NULL").use { cursor ->
                        while (cursor.moveToNext()) {
                            indexSqls.add(cursor.getString(0))
                        }
                    }

                    database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                    database.execSQL("DROP TABLE `BENEFICIARY`")
                    database.execSQL("ALTER TABLE `BENEFICIARY_new` RENAME TO `BENEFICIARY`")

                    for (indexSql in indexSqls) {
                        try {
                            database.execSQL(indexSql)
                        } catch (e: Exception) {
                            // in case the index already got created, ignore
                        }
                    }
                }
                recreateBenBasicCacheView(database)
            }
        }


        /*private val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP INDEX IF EXISTS `index_t_form_response_beneficiaryId`")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_t_form_response_beneficiaryId_formVersionId` " +
                        "ON `t_form_response` (`beneficiaryId`, `formVersionId`)"
                )

                database.execSQL("DROP TABLE IF EXISTS `t_ct_question_response`")
                database.execSQL("DROP TABLE IF EXISTS `t_ct_section_response`")
                database.execSQL("DROP TABLE IF EXISTS `t_ct_response`")
            }
        }*/

        // TPT Follow-up's PRE_SUBMIT/POST_SUBMIT split needs the backend's own responseId
        // captured per response row, and its History feature caches read-only snapshot rows
        // directly in t_form_response (isHistorySnapshot = true) rather than a separate table —
        // which needs the prior unique (beneficiaryId, formVersionId) index relaxed, since a
        // beneficiary can now have any number of historical rows for the same form/version
        // alongside their one live row. Purely additive: no data loss, existing rows default to
        // backendResponseId = NULL, isHistorySnapshot = 0 (i.e. classified as live, correct for
        // every row that exists today).
        private val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addTBScreeningRiskFactorColumns(database)

                if (!columnExists(database, "t_form_response", "backendResponseId")) {
                    database.execSQL("ALTER TABLE t_form_response ADD COLUMN backendResponseId INTEGER DEFAULT NULL")
                }
                if (!columnExists(database, "t_form_response", "isHistorySnapshot")) {
                    database.execSQL("ALTER TABLE t_form_response ADD COLUMN isHistorySnapshot INTEGER NOT NULL DEFAULT 0")
                }

                database.execSQL("DROP INDEX IF EXISTS `index_t_form_response_beneficiaryId_formVersionId`")
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_t_form_response_beneficiaryId_formVersionId_isHistorySnapshot` " +
                            "ON `t_form_response` (`beneficiaryId`, `formVersionId`, `isHistorySnapshot`)"
                )
            }
        }

        // Tracks the backend's own sectionResponseId on each locally-stored section response, so
        // ContactTracingRepositoryImpl.fetchAndRefreshTptHistory can detect a section already
        // bootstrapped from a previous API fetch and skip re-inserting it as a duplicate row.
        private val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "t_section_response", "backendSectionResponseId")) {
                    database.execSQL("ALTER TABLE t_section_response ADD COLUMN backendSectionResponseId INTEGER DEFAULT NULL")
                }
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_t_section_response_backendSectionResponseId` " +
                            "ON `t_section_response` (`backendSectionResponseId`)"
                )
            }
        }

        private val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(database: SupportSQLiteDatabase) {
                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='HOUSEHOLD'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }

                if (originalSql.isNotEmpty()) {
                    var newSql = originalSql.replace("CREATE TABLE `HOUSEHOLD`", "CREATE TABLE `HOUSEHOLD_new`")
                    newSql = newSql.replace("CREATE TABLE HOUSEHOLD", "CREATE TABLE HOUSEHOLD_new")
                    newSql = newSql.replace("fam_totalHhMembers INTEGER DEFAULT NULL", "fam_totalHhMembers INTEGER")
                    newSql = newSql.replace("fam_isRegisteredAtCampSite TEXT DEFAULT NULL", "fam_isRegisteredAtCampSite TEXT")
                    newSql = newSql.replace("fam_isRegisteredAtCampSiteId INTEGER DEFAULT 0", "fam_isRegisteredAtCampSiteId INTEGER")

                    database.execSQL(newSql)

                    val columns = ArrayList<String>()
                    database.query("PRAGMA table_info(`HOUSEHOLD`)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        while (cursor.moveToNext()) {
                            columns.add(cursor.getString(nameIndex))
                        }
                    }
                    val columnsCsv = columns.joinToString(", ") { "`$it`" }

                    database.execSQL("INSERT INTO `HOUSEHOLD_new` ($columnsCsv) SELECT $columnsCsv FROM `HOUSEHOLD`")

                    val indexSqls = ArrayList<String>()
                    database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='HOUSEHOLD' AND sql IS NOT NULL").use { cursor ->
                        while (cursor.moveToNext()) {
                            indexSqls.add(cursor.getString(0))
                        }
                    }

                    database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                    database.execSQL("DROP TABLE `HOUSEHOLD`")
                    database.execSQL("ALTER TABLE `HOUSEHOLD_new` RENAME TO `HOUSEHOLD`")

                    for (indexSql in indexSqls) {
                        try {
                            database.execSQL(indexSql)
                        } catch (e: Exception) {
                            // in case the index already got created, ignore
                        }
                    }
                }
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val householdFamilyColumns = listOf(
                    "fam_address TEXT",
                    "fam_pinCode TEXT"
                )
                householdFamilyColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "HOUSEHOLD", columnName)) {
                        database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val existingColumns = ArrayList<String>()
                database.query("PRAGMA table_info(`BENEFICIARY`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        existingColumns.add(cursor.getString(nameIndex))
                    }
                }

                var householdIdNotNull = false
                database.query("PRAGMA table_info(`BENEFICIARY`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    val notNullIndex = cursor.getColumnIndex("notnull")
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameIndex) == "householdId") {
                            householdIdNotNull = cursor.getInt(notNullIndex) == 1
                        }
                    }
                }

                val missingNullableColumns = listOf(
                    "placeOfCurrentLiving" to "INTEGER",
                    "otherPlaceOfCurrentLiving" to "TEXT",
                    "institutionName" to "TEXT"
                ).filter { !existingColumns.contains(it.first) }

                missingNullableColumns.forEach { (name, type) ->
                    database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN $name $type")
                    existingColumns.add(name)
                }

                val needsIsNonHH = !existingColumns.contains("isNonHH")
                if (!needsIsNonHH && !householdIdNotNull) {
                    return
                }

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='BENEFICIARY'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }

                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `BENEFICIARY`", "CREATE TABLE `BENEFICIARY_new`")
                newSql = newSql.replace("CREATE TABLE BENEFICIARY", "CREATE TABLE BENEFICIARY_new")
                newSql = newSql.replace("`householdId` INTEGER NOT NULL", "`householdId` INTEGER")
                newSql = newSql.replace("householdId INTEGER NOT NULL", "householdId INTEGER")

                if (needsIsNonHH) {
                    newSql = insertColumnDefsBeforeTableConstraints(newSql, "`isNonHH` INTEGER NOT NULL")
                }

                database.execSQL(newSql)

                val columnsCsv = existingColumns.joinToString(", ") { "`$it`" }
                val selectCsv = if (needsIsNonHH) "$columnsCsv, 0" else columnsCsv
                val insertCsv = if (needsIsNonHH) "$columnsCsv, `isNonHH`" else columnsCsv

                database.execSQL("INSERT INTO `BENEFICIARY_new` ($insertCsv) SELECT $selectCsv FROM `BENEFICIARY`")

                val indexSqls = ArrayList<String>()
                database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='BENEFICIARY' AND sql IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                database.execSQL("DROP TABLE `BENEFICIARY`")
                database.execSQL("ALTER TABLE `BENEFICIARY_new` RENAME TO `BENEFICIARY`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val dynamicFormColumns = listOf(
                    "definition TEXT",
                    "triggerRuleJson TEXT",
                    "globalRuleJson TEXT",
                    "enabledIfJson TEXT"
                )
                dynamicFormColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "t_dynamic_form", columnName)) {
                        database.execSQL("ALTER TABLE t_dynamic_form ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (columnExists(database, "t_form_section", "hasSubmitButton")) {
                    return
                }

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='t_form_section'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }
                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `t_form_section`", "CREATE TABLE `t_form_section_new`")
                newSql = newSql.replace("CREATE TABLE t_form_section", "CREATE TABLE t_form_section_new")

                newSql = insertColumnDefsBeforeTableConstraints(newSql, "`hasSubmitButton` INTEGER NOT NULL")

                database.execSQL(newSql)

                val columns = ArrayList<String>()
                database.query("PRAGMA table_info(`t_form_section`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(nameIndex))
                    }
                }
                val columnsCsv = columns.joinToString(", ") { "`$it`" }

                database.execSQL("INSERT INTO `t_form_section_new` ($columnsCsv, `hasSubmitButton`) SELECT $columnsCsv, 0 FROM `t_form_section`")

                val indexSqls = ArrayList<String>()
                database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='t_form_section' AND sql IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP TABLE `t_form_section`")
                database.execSQL("ALTER TABLE `t_form_section_new` RENAME TO `t_form_section`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
            }
        }

        private val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val tbScreeningColumns = listOf(
                    "referralRequired INTEGER",
                    "referralFor TEXT",
                    "latitude REAL",
                    "longitude REAL",
                    "familyContactScreeningRequired INTEGER"
                )
                tbScreeningColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_SCREENING", columnName)) {
                        database.execSQL("ALTER TABLE TB_SCREENING ADD COLUMN $columnDefinition")
                    }
                }

                val tbSuspectedColumns = listOf(
                    "isAICoughAssessmentDone INTEGER",
                    "aiCoughAssessmentResult TEXT",
                    "otherReasonForSuspicion TEXT",
                    "latitude REAL",
                    "longitude REAL",
                    "address TEXT"
                )
                tbSuspectedColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_SUSPECTED", columnName)) {
                        database.execSQL("ALTER TABLE TB_SUSPECTED ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val nullableColumns = listOf(
                    "maxLength INTEGER",
                    "enabledIfJson TEXT",
                    "disabledIfJson TEXT",
                    "mandatoryIfJson TEXT",
                    "autoPopulateLogic TEXT",
                    "autoPopulateNote TEXT",
                    "unit TEXT",
                    "exampleValuesJson TEXT",
                    "note TEXT",
                    "displayFormat TEXT"
                )
                nullableColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "t_section_question", columnName)) {
                        database.execSQL("ALTER TABLE t_section_question ADD COLUMN $columnDefinition")
                    }
                }

                val notNullDefaults = listOf(
                    Triple("allowMultiple", "INTEGER NOT NULL", "0"),
                    Triple("containsPii", "INTEGER NOT NULL", "0"),
                    Triple("visibleByDefault", "INTEGER NOT NULL", "1"),
                    Triple("autoPopulated", "INTEGER NOT NULL", "0")
                ).filter { (name, _, _) -> !columnExists(database, "t_section_question", name) }

                if (notNullDefaults.isEmpty()) return

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='t_section_question'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }
                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `t_section_question`", "CREATE TABLE `t_section_question_new`")
                newSql = newSql.replace("CREATE TABLE t_section_question", "CREATE TABLE t_section_question_new")

                val newColumnDefs = notNullDefaults.joinToString(", ") { (name, type, _) -> "`$name` $type" }
                newSql = insertColumnDefsBeforeTableConstraints(newSql, newColumnDefs)

                database.execSQL(newSql)

                val columns = ArrayList<String>()
                database.query("PRAGMA table_info(`t_section_question`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(nameIndex))
                    }
                }
                val columnsCsv = columns.joinToString(", ") { "`$it`" }
                val newColumnsCsv = notNullDefaults.joinToString(", ") { "`${it.first}`" }
                val newValuesCsv = notNullDefaults.joinToString(", ") { it.third }

                database.execSQL(
                    "INSERT INTO `t_section_question_new` ($columnsCsv, $newColumnsCsv) SELECT $columnsCsv, $newValuesCsv FROM `t_section_question`"
                )

                val indexSqls = ArrayList<String>()
                database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='t_section_question' AND sql IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP TABLE `t_section_question`")
                database.execSQL("ALTER TABLE `t_section_question_new` RENAME TO `t_section_question`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
            }
        }

        private val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (columnExists(database, "t_question_option", "isExclusive")) {
                    return
                }

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='t_question_option'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }
                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `t_question_option`", "CREATE TABLE `t_question_option_new`")
                newSql = newSql.replace("CREATE TABLE t_question_option", "CREATE TABLE t_question_option_new")

                newSql = insertColumnDefsBeforeTableConstraints(newSql, "`isExclusive` INTEGER NOT NULL")

                database.execSQL(newSql)

                val columns = ArrayList<String>()
                database.query("PRAGMA table_info(`t_question_option`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(nameIndex))
                    }
                }
                val columnsCsv = columns.joinToString(", ") { "`$it`" }

                database.execSQL("INSERT INTO `t_question_option_new` ($columnsCsv, `isExclusive`) SELECT $columnsCsv, 0 FROM `t_question_option`")

                val indexSqls = ArrayList<String>()
                database.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='t_question_option' AND sql IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP TABLE `t_question_option`")
                database.execSQL("ALTER TABLE `t_question_option_new` RENAME TO `t_question_option`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
            }
        }

        private val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "targetFormUuid TEXT",
                    "alertMessage TEXT",
                    "targetList TEXT",
                    "actionValue TEXT",
                    "note TEXT",
                    "reEnableCondition TEXT"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "t_option_condition", columnName)) {
                        database.execSQL("ALTER TABLE t_option_condition ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP INDEX IF EXISTS `index_t_form_response_beneficiaryId`")

                var backendResponseIdHasDefault = false
                var isHistorySnapshotHasDefault = false
                database.query("PRAGMA table_info(`t_form_response`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    val dfltIndex = cursor.getColumnIndex("dflt_value")
                    while (cursor.moveToNext()) {
                        when (cursor.getString(nameIndex)) {
                            "backendResponseId" -> backendResponseIdHasDefault = cursor.getString(dfltIndex) != null
                            "isHistorySnapshot" -> isHistorySnapshotHasDefault = cursor.getString(dfltIndex) != null
                        }
                    }
                }

                if (!backendResponseIdHasDefault && !isHistorySnapshotHasDefault) {
                    return
                }

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='t_form_response'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }
                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `t_form_response`", "CREATE TABLE `t_form_response_new`")
                newSql = newSql.replace("CREATE TABLE t_form_response", "CREATE TABLE t_form_response_new")
                newSql = newSql.replace("`backendResponseId` INTEGER DEFAULT NULL", "`backendResponseId` INTEGER")
                newSql = newSql.replace("backendResponseId INTEGER DEFAULT NULL", "backendResponseId INTEGER")
                newSql = newSql.replace("`isHistorySnapshot` INTEGER NOT NULL DEFAULT 0", "`isHistorySnapshot` INTEGER NOT NULL")
                newSql = newSql.replace("isHistorySnapshot INTEGER NOT NULL DEFAULT 0", "isHistorySnapshot INTEGER NOT NULL")

                database.execSQL(newSql)

                val columns = ArrayList<String>()
                database.query("PRAGMA table_info(`t_form_response`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(nameIndex))
                    }
                }
                val columnsCsv = columns.joinToString(", ") { "`$it`" }

                database.execSQL("INSERT INTO `t_form_response_new` ($columnsCsv) SELECT $columnsCsv FROM `t_form_response`")

                val indexSqls = ArrayList<String>()
                database.query(
                    "SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='t_form_response' AND sql IS NOT NULL " +
                            "AND name != 'index_t_form_response_beneficiaryId'"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP TABLE `t_form_response`")
                database.execSQL("ALTER TABLE `t_form_response_new` RENAME TO `t_form_response`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
            }
        }

        private val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(database: SupportSQLiteDatabase) {
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP VIEW IF EXISTS `COUNSELLING_FORM_RESPONSE`")
                database.execSQL(
                    "CREATE VIEW `COUNSELLING_FORM_RESPONSE` AS " + """
        SELECT r.beneficiaryId AS beneficiaryId, r.status AS status,
               r.sectionsFilled AS sectionsFilled, r.totalSections AS totalSections
        FROM t_form_response r
        JOIN t_form_version v ON r.formVersionId = v.versionId
        JOIN t_dynamic_form f ON v.formId = f.formId
        WHERE f.formType IN ('TB_COUNSELLING', 'TB_COUNSELLING_V2')
        GROUP BY r.beneficiaryId
    """.trim()
                )
            }
        }
        private val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "fam_totalHhMembers INTEGER",
                    "fam_isRegisteredAtCampSite TEXT",
                    "fam_isRegisteredAtCampSiteId INTEGER"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "HOUSEHOLD", columnName)) {
                        database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        private val MIGRATION_40_41 = object : Migration(40,41){
            override fun migrate(db: SupportSQLiteDatabase) {
                addLocationRecordExtraColumns(db, "BENEFICIARY")
                addLocationRecordExtraColumns(db, "HOUSEHOLD")
            }
        }

        private val MIGRATION_41_42 = object : Migration(41, 42) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "xrayOrderId TEXT",
                    "xrayOrderStatus TEXT",
                    "trueNatOrderId TEXT",
                    "trueNatOrderStatus TEXT",
                    "trueNatRifResult TEXT"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_DIAGNOSTICS", columnName)) {
                        database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN $columnDefinition")
                    }
                }

                var rifOrderIdHasDefault = false
                var rifOrderStatusHasDefault = false
                database.query("PRAGMA table_info(`TB_DIAGNOSTICS`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    val dfltIndex = cursor.getColumnIndex("dflt_value")
                    while (cursor.moveToNext()) {
                        when (cursor.getString(nameIndex)) {
                            "rifOrderId" -> rifOrderIdHasDefault = cursor.getString(dfltIndex) != null
                            "rifOrderStatus" -> rifOrderStatusHasDefault = cursor.getString(dfltIndex) != null
                        }
                    }
                }

                if (!rifOrderIdHasDefault && !rifOrderStatusHasDefault) {
                    return
                }

                var originalSql = ""
                database.query("SELECT sql FROM sqlite_master WHERE type='table' AND name='TB_DIAGNOSTICS'").use { cursor ->
                    if (cursor.moveToFirst()) {
                        originalSql = cursor.getString(0)
                    }
                }
                if (originalSql.isEmpty()) return

                var newSql = originalSql.replace("CREATE TABLE `TB_DIAGNOSTICS`", "CREATE TABLE `TB_DIAGNOSTICS_new`")
                newSql = newSql.replace("CREATE TABLE TB_DIAGNOSTICS", "CREATE TABLE TB_DIAGNOSTICS_new")
                newSql = newSql.replace("`rifOrderId` TEXT DEFAULT NULL", "`rifOrderId` TEXT")
                newSql = newSql.replace("rifOrderId TEXT DEFAULT NULL", "rifOrderId TEXT")
                newSql = newSql.replace("`rifOrderStatus` TEXT DEFAULT NULL", "`rifOrderStatus` TEXT")
                newSql = newSql.replace("rifOrderStatus TEXT DEFAULT NULL", "rifOrderStatus TEXT")

                database.execSQL(newSql)

                val columnsList = ArrayList<String>()
                database.query("PRAGMA table_info(`TB_DIAGNOSTICS`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        columnsList.add(cursor.getString(nameIndex))
                    }
                }
                val columnsCsv = columnsList.joinToString(", ") { "`$it`" }

                database.execSQL("INSERT INTO `TB_DIAGNOSTICS_new` ($columnsCsv) SELECT $columnsCsv FROM `TB_DIAGNOSTICS`")

                val indexSqls = ArrayList<String>()
                database.query(
                    "SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name='TB_DIAGNOSTICS' AND sql IS NOT NULL"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        indexSqls.add(cursor.getString(0))
                    }
                }

                database.execSQL("DROP TABLE `TB_DIAGNOSTICS`")
                database.execSQL("ALTER TABLE `TB_DIAGNOSTICS_new` RENAME TO `TB_DIAGNOSTICS`")

                for (indexSql in indexSqls) {
                    try {
                        database.execSQL(indexSql)
                    } catch (e: Exception) {
                        // in case the index already got created, ignore
                    }
                }
            }
        }

        private val MIGRATION_42_43 = object : Migration(42, 43) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "reasonForRefusalXray TEXT",
                    "reasonForRefusalMTB TEXT",
                    "reasonForRefusalMDRRIF TEXT",
                    "reasonForRefusalSputum TEXT",
                    "mdrRifResult TEXT"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_SUSPECTED", columnName)) {
                        database.execSQL("ALTER TABLE TB_SUSPECTED ADD COLUMN $columnDefinition")
                    }
                }
            }
        }

        // Adds diagnostic error message columns to TB_DIAGNOSTICS.
        private val MIGRATION_43_44 = object : Migration(43, 44) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "errorMsgXray TEXT",
                    "errorMsgTrueNat TEXT",
                    "errorMsgRif TEXT"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_DIAGNOSTICS", columnName)) {
                        database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN $columnDefinition")
                    }
                }
            }
        }
        private val MIGRATION_44_45 = object : Migration(44, 45) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val tbScreeningColumns = listOf(
                    "chestPain INTEGER DEFAULT NULL",
                    "shortnessOfBreath INTEGER DEFAULT NULL",
                    "fatigue INTEGER DEFAULT NULL",
                    "failureToGainWeightInChildren INTEGER DEFAULT NULL",
                    "decreasedActivityOrPlayfulnessInChildren INTEGER DEFAULT NULL",
                    "otherSymptoms INTEGER DEFAULT NULL"
                )
                tbScreeningColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_SCREENING", columnName)) {
                        database.execSQL("ALTER TABLE TB_SCREENING ADD COLUMN $columnDefinition")
                    }
                }
                recreateBenBasicCacheView(database)
            }
        }
        private val MIGRATION_45_46 = object : Migration(45, 46) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val beneficiaryColumns = listOf(
                    "isAvailableForCamp INTEGER NOT NULL DEFAULT 1",
                    "reasonForNotAttendingCamp TEXT DEFAULT NULL",
                    "otherReasonForNotAttendingCamp TEXT DEFAULT NULL",
                    "screeningStatus TEXT NOT NULL DEFAULT 'UNSCREENED'",
                    "symptomsScreenedDate INTEGER DEFAULT NULL",
                    "chestXrayDoneDate INTEGER DEFAULT NULL",
                    "trunatTestDoneDate INTEGER DEFAULT NULL"
                )
                beneficiaryColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "BENEFICIARY", columnName)) {
                        database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN $columnDefinition")
                    }
                }
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_46_47 = object : Migration(46, 47) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `VISIT_CATEGORY_MASTER` (`visitCategoryId` INTEGER NOT NULL, `visitCategory` TEXT NOT NULL, PRIMARY KEY(`visitCategoryId`))"
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `CHIEF_COMPLAINT_MASTER` (`chiefComplaintId` INTEGER NOT NULL, `chiefComplaint` TEXT NOT NULL, PRIMARY KEY(`chiefComplaintId`))"
                )
            }
        }

        // TrueNat (MTB) & RIF order lifecycle redesign: "Confirmed DR-TB Case" must be
        // distinguishable from the generic isConfirmed/isTBConfirmed flags (isDrTbConfirmed, set
        // only for RIF DR-TB results), and RIF's own "Not Conducted" flow needs its own reason
        // columns distinct from NAAT's reasonNotConductedNaat/Other (which stay MTB-only).
        private val MIGRATION_47_48 = object : Migration(47, 48) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "isDrTbConfirmed INTEGER",
                    "reasonNotConductedRif TEXT",
                    "reasonNotConductedRifOther TEXT"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_DIAGNOSTICS", columnName)) {
                        database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN $columnDefinition")
                    }
                }
            }
        }


        private val MIGRATION_48_49 = object : Migration(48, 49) {
            override fun migrate(database: SupportSQLiteDatabase) {
                listOf("xrayOrderStatus", "trueNatOrderStatus", "rifOrderStatus").forEach { column ->
                    database.execSQL(
                        "UPDATE TB_DIAGNOSTICS SET $column = 'PENDING' WHERE UPPER($column) = 'AWAITING_TEST_COMPLETION'"
                    )
                    database.execSQL(
                        "UPDATE TB_DIAGNOSTICS SET $column = 'CLOSED' WHERE UPPER($column) IN ('POLLING_TIMEOUT', 'REFUSED')"
                    )
                }
            }
        }

        private val MIGRATION_49_50 = object : Migration(49, 50) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = listOf(
                    "xrayManualResultPendingSync INTEGER",
                    "trueNatManualResultPendingSync INTEGER",
                    "rifManualResultPendingSync INTEGER"
                )
                columns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "TB_DIAGNOSTICS", columnName)) {
                        database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN $columnDefinition")
                    }
                }

                // Data-only cleanup, no schema change: the order lifecycle redesign collapsed
                // IN_PROGRESS/AWAITING_PROVIDER_RESULT into PENDING (see
                // OrderResultMerger.reducedOrderStatus) so new writes never produce them, but a row already
                // holding one of those legacy values from before this upgrade would silently fail
                // DiagnosticResultPollWorker's exact-PENDING pending-order filter and never get
                // polled again.
                val legacyInProgressStatuses = "('IN_PROGRESS', 'AWAITING_PROVIDER_RESULT')"
                listOf("xrayOrderStatus", "trueNatOrderStatus", "rifOrderStatus").forEach { column ->
                    database.execSQL(
                        "UPDATE TB_DIAGNOSTICS SET $column = 'PENDING' WHERE UPPER($column) IN $legacyInProgressStatuses"
                    )
                }
            }
        }
        private val MIGRATION_50_51 = object : Migration(50, 51) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `ind_ben_draft_created` ON `BENEFICIARY` (`isDraft`, `createdDate`)"
                )
                recreateBenBasicCacheView(database)
            }
        }

        // TrueNat flow redesign: isSputumCollected used to store the referral answer (misnamed —
        // it never tracked whether a sample was actually collected). Split it: isReferredForSputum
        // is the new home for the referral answer, backfilled from the old isSputumCollected
        // values; isSputumCollected now holds the answer to the new "Is sputum collected?" question.
        private val MIGRATION_51_52 = object : Migration(51, 52) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Backfill only when the column is added here. A DB that already ran the former
                // 50->51 (same change, before renumbering) holds real, distinct referral answers;
                // re-copying isSputumCollected would overwrite them.
                if (!columnExists(database, "TB_DIAGNOSTICS", "isReferredForSputum")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN isReferredForSputum INTEGER")
                    database.execSQL("UPDATE TB_DIAGNOSTICS SET isReferredForSputum = isSputumCollected")
                }
            }
        }

        // Repair: release-2.3 builds at v45-v47 (before the 2.2 merge) never ran the TB_SCREENING
        // symptom columns step that 2.2 shipped in 44->45, and the renumbered 44_45/45_46 are
        // skipped for DBs already past those versions. Re-apply both idempotently.
        private val MIGRATION_52_53 = object : Migration(52, 53) {
            override fun migrate(database: SupportSQLiteDatabase) {
                MIGRATION_44_45.migrate(database)
                MIGRATION_45_46.migrate(database)
            }
        }

        val MIGRATION_53_54 = object : Migration(53, 54) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `GENERAL_OPD_PRESCRIPTION` (
                        `opdId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `medicine` TEXT NOT NULL,
                        `frequency` TEXT NOT NULL,
                        `durationCount` INTEGER NOT NULL,
                        `durationUnit` TEXT NOT NULL,
                        `instruction` TEXT NOT NULL,
                        PRIMARY KEY(`opdId`, `position`),
                        FOREIGN KEY(`opdId`) REFERENCES `GENERAL_OPD`(`id`) ON UPDATE CASCADE ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_GENERAL_OPD_PRESCRIPTION_opdId` ON `GENERAL_OPD_PRESCRIPTION` (`opdId`)")
            }
        }

        val MIGRATION_54_55 = object : Migration(54, 55) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `DRUG_ITEM_MASTER` (
                        `scope` TEXT NOT NULL, `id` INTEGER NOT NULL, `itemId` INTEGER NOT NULL,
                        `itemName` TEXT NOT NULL, `strength` TEXT, `unitOfMeasurement` TEXT,
                        `quantityInHand` REAL, `itemFormId` INTEGER, `routeId` INTEGER,
                        `facilityId` INTEGER, PRIMARY KEY(`scope`, `id`)
                    )
                """.trimIndent())
                database.execSQL("CREATE TABLE IF NOT EXISTS `DRUG_FORM_MASTER` (`scope` TEXT NOT NULL, `itemFormId` INTEGER NOT NULL, `itemFormName` TEXT NOT NULL, PRIMARY KEY(`scope`, `itemFormId`))")
                database.execSQL("CREATE TABLE IF NOT EXISTS `DRUG_FREQUENCY_MASTER` (`scope` TEXT NOT NULL, `drugFrequencyId` INTEGER NOT NULL, `frequency` TEXT NOT NULL, PRIMARY KEY(`scope`, `drugFrequencyId`))")
                database.execSQL("CREATE TABLE IF NOT EXISTS `DRUG_DURATION_UNIT_MASTER` (`scope` TEXT NOT NULL, `drugDurationId` INTEGER NOT NULL, `drugDuration` TEXT NOT NULL, PRIMARY KEY(`scope`, `drugDurationId`))")
            }
        }

        val MIGRATION_55_56 = object : Migration(55, 56) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `GENERAL_OPD` ADD COLUMN `submissionId` TEXT")
                database.execSQL("ALTER TABLE `GENERAL_OPD` ADD COLUMN `chiefComplaintIds` TEXT")
                database.execSQL("CREATE UNIQUE INDEX `index_GENERAL_OPD_submissionId` ON `GENERAL_OPD` (`submissionId`)")
                database.execSQL("ALTER TABLE `GENERAL_OPD_PRESCRIPTION` ADD COLUMN `drugId` INTEGER")
                database.execSQL("ALTER TABLE `GENERAL_OPD_PRESCRIPTION` ADD COLUMN `drugName` TEXT")
            }
        }

        val MIGRATION_56_57 = object : Migration(56, 57) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `GENERAL_OPD_PRESCRIPTION` ADD COLUMN `itemFormId` INTEGER")
                database.execSQL("ALTER TABLE `GENERAL_OPD_PRESCRIPTION` ADD COLUMN `drugForm` TEXT")
            }
        }

        val MIGRATION_57_58 = object : Migration(57, 58) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                database.execSQL(
                    "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId, b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod, b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus, b.loc_village_id as villageId, b.abha_healthIdNumber as abhaId, b.isNewAbha, (SELECT COUNT(*) > 0 FROM CBAC c2 WHERE c2.benId = b.beneficiaryId) as cbacFilled, (SELECT c2.syncState FROM CBAC c2 WHERE c2.benId = b.beneficiaryId ORDER BY c2.id DESC LIMIT 1) as cbacSyncState, 0 as cdrFilled, NULL as cdrSyncState, 0 as mdsrFilled, NULL as mdsrSyncState, NULL as pmsmaSyncState, 0 as pmsmaFilled, 0 as hbncFilled, 0 as hbycFilled, 0 as pwrFilled, NULL as pwrSyncState, NULL as doSyncState, NULL as irSyncState, NULL as crSyncState, 0 as ecrFilled, 0 as ectFilled, 0 as isMdsr, (SELECT COUNT(*) > 0 FROM TB_SCREENING s2 WHERE s2.benId = b.beneficiaryId) as tbsnFilled, (SELECT s2.syncState FROM TB_SCREENING s2 WHERE s2.benId = b.beneficiaryId ORDER BY s2.id DESC LIMIT 1) as tbsnSyncState, (SELECT COUNT(*) > 0 FROM TB_SUSPECTED p2 WHERE p2.benId = b.beneficiaryId) as tbspFilled, (SELECT p2.syncState FROM TB_SUSPECTED p2 WHERE p2.benId = b.beneficiaryId ORDER BY p2.id DESC LIMIT 1) as tbspSyncState, 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled, 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled, NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState, 0 as isDelivered, 0 as pwHrp, 0 as irFilled, 0 as crFilled, 0 as doFilled, b.isNonHH, b.isAvailableForCamp, b.reasonForNotAttendingCamp, b.otherReasonForNotAttendingCamp, b.screeningStatus, b.symptomsScreenedDate, b.chestXrayDoneDate, b.trunatTestDoneDate, b.placeOfCurrentLiving, b.otherPlaceOfCurrentLiving, b.institutionName FROM BENEFICIARY b LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId WHERE b.isDraft = 0"
                )
            }
        }
        val MIGRATION_58_59 = object : Migration(58, 59) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                database.execSQL(
                    "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId, b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod, b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus, b.loc_village_id as villageId, b.abha_healthIdNumber as abhaId, b.isNewAbha, 0 as cbacFilled, NULL as cbacSyncState, 0 as cdrFilled, NULL as cdrSyncState, 0 as mdsrFilled, NULL as mdsrSyncState, NULL as pmsmaSyncState, 0 as pmsmaFilled, 0 as hbncFilled, 0 as hbycFilled, 0 as pwrFilled, NULL as pwrSyncState, NULL as doSyncState, NULL as irSyncState, NULL as crSyncState, 0 as ecrFilled, 0 as ectFilled, 0 as isMdsr, 0 as tbsnFilled, NULL as tbsnSyncState, 0 as tbspFilled, NULL as tbspSyncState, 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled, 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled, NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState, 0 as isDelivered, 0 as pwHrp, 0 as irFilled, 0 as crFilled, 0 as doFilled, b.isNonHH, b.isAvailableForCamp, b.reasonForNotAttendingCamp, b.otherReasonForNotAttendingCamp, b.screeningStatus, b.symptomsScreenedDate, b.chestXrayDoneDate, b.trunatTestDoneDate, b.placeOfCurrentLiving, b.otherPlaceOfCurrentLiving, b.institutionName FROM BENEFICIARY b LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId WHERE b.isDraft = 0"
                )
            }
        }

        val MIGRATION_59_60 = object : Migration(59, 60) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_ben_reg_id` ON `BENEFICIARY` (`benRegId`)")
            }
        }

        /**
         * Rebuilds BEN_BASIC_CACHE without GROUP BY / ORDER BY so SQLite can flatten it.
         *
         * View-only change: no table is touched, so there is no data to migrate and the step is
         * safe to re-run. The CREATE VIEW text is copied verbatim from Room's generated
         * InAppDb_Impl so the schema hash Room validates on open matches exactly - a mismatch
         * here would fall through to fallbackToDestructiveMigration() and wipe local data.
         */
        /**
         * Drops the CBAC / TB_SCREENING / TB_SUSPECTED correlated subqueries out of
         * BEN_BASIC_CACHE, leaving the six columns they fed as literals. See the note on the
         * @DatabaseView in model/Ben.kt for why: Room registers an invalidation observer on every
         * table a view reads, so those subqueries made each beneficiary list reload on any TB or
         * CBAC write.
         *
         * View-only change, same as MIGRATION_57_58 - no table is touched, nothing to migrate, and
         * the step is safe to re-run. The CREATE VIEW text is copied verbatim from Room's generated
         * InAppDb_Impl so the schema hash Room validates on open matches exactly.
         */
        /**
         * Indexes BENEFICIARY.benRegId. Pure addition - no table or view is rewritten and no
         * row is touched, so there is nothing for a partially-synced device to lose.
         */
        /**
         * Restores `ORDER BY b.updatedDate DESC` on BEN_BASIC_CACHE.
         *
         * MIGRATION_58_59 dropped GROUP BY *and* ORDER BY so SQLite could flatten the view.
         * Dropping GROUP BY is safe (the join is on HOUSEHOLD's primary key, so it cannot
         * multiply rows), but dropping the ordering silently reordered 43 list queries that
         * select from this view with no ORDER BY of their own - they showed most-recently-
         * updated beneficiaries first and fell back to rowid order.
         *
         * This is a separate, appended step rather than an edit to MIGRATION_58_59 because any
         * device that already ran 58->59 would otherwise sit on a schema whose identity hash no
         * longer matches and no migration would ever correct it - Room would throw
         * "cannot verify the data integrity" on open.
         *
         * Costs ~18ms on a 10k COUNT (the view's ORDER BY forces a sort for Paging's count
         * query); the correct list order is worth it.
         */
        /**
         * v73: BEN_BASIC_CACHE without its ORDER BY (every COUNT and query on the view sorted
         * all non-draft beneficiaries), plus an updatedDate column so the list queries that
         * relied on the view's order now order explicitly. Keeps v69's villageName column and
         * v70's door-lock filter. View SQL copied from the generated schema (73.json) so Room's
         * identity check matches.
         */
        /**
         * v74: TB_BEN_SUMMARY, one row per beneficiary with their TB list flags and sort keys.
         * Only the v74 table is created here; MIGRATION_74_75 rebuilds it, adds its triggers and
         * fills it, so an upgrade from v71 fills it once.
         */
        val MIGRATION_73_74 = object : Migration(73, 74) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(TB_BEN_SUMMARY_CREATE)
                TB_BEN_SUMMARY_INDEXES.forEach { database.execSQL(it) }
            }
        }

        /**
         * v75: TB_BEN_SUMMARY gets the list sort key (genKey), lastVisit and caCand, and the
         * temperature rule moves into hwc; BEN_SEARCH_FTS indexes the search-box fields.
         * The summary is derived data, so it is rebuilt. Triggers are dropped first:
         * CREATE TRIGGER IF NOT EXISTS would keep a v74 trigger with the old column list.
         */
        val MIGRATION_74_75 = object : Migration(74, 75) {
            override fun migrate(database: SupportSQLiteDatabase) {
                TbBenSummarySql.dropTriggers(database)
                BenSearchSql.dropTriggers(database)
                database.execSQL("DROP TABLE IF EXISTS `TB_BEN_SUMMARY`")
                database.execSQL(TB_BEN_SUMMARY_CREATE_V75)
                TB_BEN_SUMMARY_INDEXES_V75.forEach { database.execSQL(it) }
                database.execSQL("DROP TABLE IF EXISTS `BEN_SEARCH_FTS`")
                database.execSQL(BEN_SEARCH_FTS_CREATE)
                BenSearchSql.createTriggers(database)
                database.execSQL(BenSearchSql.FILL)
            }
        }

        // Server visitCode per screening. Adding a nullable column is instant at any table size,
        // and the summary triggers don't read it.
        val MIGRATION_77_78 = object : Migration(77, 78) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addTbScreeningVisitCodeIfMissing(database)
            }
        }

        // STOP-964: height and weight entered the wrong way round give a BMI the server rejects
        // (above 999.99), so the record never syncs. Drop that BMI once so it syncs; the wrong
        // height and weight make the form ask for re-entry (see BenDao.isAnthropometryFilled).
        val MIGRATION_78_79 = object : Migration(78, 79) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "UPDATE BENEFICIARY SET bmi = NULL WHERE isDraft = 0 AND syncState IN (0, 1) " +
                        "AND processed IN ('N', 'U') AND (bmi < 5 OR bmi > 99)"
                )
            }
        }

        /**
         * Guarded so it can run twice: release-2.6 test builds numbered their own migrations 78-80
         * before release-2.5's 78/79 were merged in, so a device on one of those builds skips
         * MIGRATION_77_78 and gets the column from MIGRATION_81_82 instead.
         */
        private fun addTbScreeningVisitCodeIfMissing(database: SupportSQLiteDatabase) {
            if (!columnExists(database, "TB_SCREENING", "visitCode")) {
                database.execSQL("ALTER TABLE `TB_SCREENING` ADD COLUMN `visitCode` INTEGER")
            }
        }

        /** v80: CXR_RETEST_REQUEST holds the CXR Assessment list (CxrRetestRequest). */
        val MIGRATION_79_80 = object : Migration(79, 80) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `CXR_RETEST_REQUEST` (`retestRequestId` INTEGER NOT NULL," +
                        " `retestBenId` INTEGER NOT NULL, `retestTestType` TEXT NOT NULL, `retestOrderType` TEXT NOT NULL," +
                        " `retestRequestedAt` TEXT, PRIMARY KEY(`retestRequestId`))"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_CXR_RETEST_REQUEST_retestBenId` ON `CXR_RETEST_REQUEST` (`retestBenId`)"
                )
            }
        }

        /**
         * v81: the Clinical Assessment list comes from the server (CLINICAL_ASSESSMENT_BEN, filled
         * by the changes feed), so TB_BEN_SUMMARY loses caFixed / caD0 / caSym / caElig / caCand and
         * ind_tbsum_ca. The summary is derived data, so it is rebuilt; triggers are dropped first
         * because their UPDATE OF column lists come from TbBenSummarySql.COLUMNS.
         */
        val MIGRATION_80_81 = object : Migration(80, 81) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `CLINICAL_ASSESSMENT_BEN` (`caBenId` INTEGER NOT NULL, PRIMARY KEY(`caBenId`))"
                )
                TbBenSummarySql.dropTriggers(database)
                database.execSQL("DROP TABLE IF EXISTS `TB_BEN_SUMMARY`")
                database.execSQL(TB_BEN_SUMMARY_CREATE_V81)
                TB_BEN_SUMMARY_INDEXES_V81.forEach { database.execSQL(it) }
                // The current summary rules read this v83 column, so FILL needs it already here.
                addVitalHaemoglobinIfMissing(database)
                TbBenSummarySql.createTriggers(database)
                database.execSQL(TbBenSummarySql.FILL)
            }
        }

        /**
         * v82: BENEFICIARY.tokenId, the server-issued token number shown after a TB screening.
         * Also adds TB_SCREENING.visitCode when missing (see [addTbScreeningVisitCodeIfMissing]).
         */
        val MIGRATION_81_82 = object : Migration(81, 82) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "BENEFICIARY", "tokenId")) {
                    database.execSQL("ALTER TABLE BENEFICIARY ADD COLUMN tokenId INTEGER")
                }
                addTbScreeningVisitCodeIfMissing(database)
            }
        }

        /**
         * v83: BEN_VITALS.haemoglobin, entered in General Examination (STOP-1036). Nullable, no
         * backfill. The summary triggers that read it are replaced on open (TbBenSummarySql.CALLBACK).
         */
        val MIGRATION_82_83 = object : Migration(82, 83) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addVitalHaemoglobinIfMissing(database)
            }
        }

        // Guarded: MIGRATION_80_81 already adds it on an upgrade from v80 or older.
        private fun addVitalHaemoglobinIfMissing(database: SupportSQLiteDatabase) {
            if (!columnExists(database, "BEN_VITALS", "haemoglobin")) {
                database.execSQL("ALTER TABLE BEN_VITALS ADD COLUMN haemoglobin REAL")
            }
        }

        // Same SQL Room generates for TbBenSummary (schemas/81.json).
        private const val TB_BEN_SUMMARY_CREATE_V81 = "CREATE TABLE IF NOT EXISTS `TB_BEN_SUMMARY` (`beneficiaryId` INTEGER NOT NULL," +
            " `hasScreening` INTEGER NOT NULL, `pregVitals` INTEGER NOT NULL, `xrayList` INTEGER NOT NULL," +
            " `xrayTier` INTEGER NOT NULL, `xrayKey` INTEGER NOT NULL, `tnOther` INTEGER NOT NULL," +
            " `tnTier` INTEGER NOT NULL, `tnKey` INTEGER NOT NULL, `hwc` INTEGER NOT NULL," +
            " `lc` INTEGER NOT NULL, `presumptive` INTEGER NOT NULL," +
            " `tptIndex` INTEGER NOT NULL, `knownTbCase` INTEGER NOT NULL, `lastVisit` INTEGER NOT NULL," +
            " `genKey` INTEGER NOT NULL, PRIMARY KEY(`beneficiaryId`))"

        private val TB_BEN_SUMMARY_INDEXES_V81 = listOf(
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_xray` ON `TB_BEN_SUMMARY` (`xrayTier` ASC, `xrayKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tn` ON `TB_BEN_SUMMARY` (`tnTier` ASC, `tnKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_hwc` ON `TB_BEN_SUMMARY` (`hwc` ASC, `genKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_lc` ON `TB_BEN_SUMMARY` (`lc` ASC, `genKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_presumptive` ON `TB_BEN_SUMMARY` (`presumptive`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tpt` ON `TB_BEN_SUMMARY` (`tptIndex`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_known_tb` ON `TB_BEN_SUMMARY` (`knownTbCase`)",
        )

        /**
         * v76: the server's row id of the stored X-ray and TrueNat orders, so a changes-feed row for
         * an older order can't replace a newer one. Nullable, no backfill: instant at any size.
         */
        val MIGRATION_75_76 = object : Migration(75, 76) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Skipped where a device already has the column (e.g. an earlier build of this change).
                if (!columnExists(database, "TB_DIAGNOSTICS", "xrayOrderServerId")) {
                    database.execSQL("ALTER TABLE `TB_DIAGNOSTICS` ADD COLUMN `xrayOrderServerId` INTEGER")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "trueNatOrderServerId")) {
                    database.execSQL("ALTER TABLE `TB_DIAGNOSTICS` ADD COLUMN `trueNatOrderServerId` INTEGER")
                }
            }
        }

        /**
         * v77: drops the CBAC, NCD referral and NCD follow-up tables, the HBNC form tables and
         * the old disease programme tables (malaria, AES, kala-azar, filaria, leprosy). Those
         * screens, their sync and their server endpoints are gone; nothing reads these rows any more.
         */
        val MIGRATION_76_77 = object : Migration(76, 77) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP TABLE IF EXISTS `CBAC`")
                database.execSQL("DROP TABLE IF EXISTS `NCD_REFER`")
                database.execSQL("DROP TABLE IF EXISTS `ncd_referal_all_visit`")
                database.execSQL("DROP TABLE IF EXISTS `form_schema`")
                database.execSQL("DROP TABLE IF EXISTS `all_visit_history`")
                database.execSQL("DROP TABLE IF EXISTS `MALARIA_SCREENING`")
                database.execSQL("DROP TABLE IF EXISTS `MALARIA_CONFIRMED`")
                database.execSQL("DROP TABLE IF EXISTS `AES_SCREENING`")
                database.execSQL("DROP TABLE IF EXISTS `KALAZAR_SCREENING`")
                database.execSQL("DROP TABLE IF EXISTS `FILARIA_SCREENING`")
                database.execSQL("DROP TABLE IF EXISTS `LEPROSY_SCREENING`")
                database.execSQL("DROP TABLE IF EXISTS `LEPROSY_FOLLOW_UP`")
            }
        }

        // Same SQL Room generates for TbBenSummary (schemas/74.json).
        private const val TB_BEN_SUMMARY_CREATE = "CREATE TABLE IF NOT EXISTS `TB_BEN_SUMMARY` (`beneficiaryId` INTEGER NOT NULL," +
            " `hasScreening` INTEGER NOT NULL, `pregVitals` INTEGER NOT NULL, `xrayList` INTEGER NOT NULL," +
            " `xrayTier` INTEGER NOT NULL, `xrayKey` INTEGER NOT NULL, `tnOther` INTEGER NOT NULL, `tnTier` INTEGER NOT NULL," +
            " `tnKey` INTEGER NOT NULL, `hwc` INTEGER NOT NULL, `lc` INTEGER NOT NULL, `caFixed` INTEGER NOT NULL," +
            " `caD0` INTEGER NOT NULL, `caSym` INTEGER NOT NULL, `caElig` INTEGER NOT NULL, `presumptive` INTEGER NOT NULL," +
            " `tptIndex` INTEGER NOT NULL, `knownTbCase` INTEGER NOT NULL, PRIMARY KEY(`beneficiaryId`))"

        private val TB_BEN_SUMMARY_INDEXES = listOf(
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_xray` ON `TB_BEN_SUMMARY` (`xrayTier` ASC, `xrayKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tn` ON `TB_BEN_SUMMARY` (`tnTier` ASC, `tnKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_hwc` ON `TB_BEN_SUMMARY` (`hwc`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_lc` ON `TB_BEN_SUMMARY` (`lc`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_ca` ON `TB_BEN_SUMMARY` (`caFixed`, `caD0`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_presumptive` ON `TB_BEN_SUMMARY` (`presumptive`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tpt` ON `TB_BEN_SUMMARY` (`tptIndex`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_known_tb` ON `TB_BEN_SUMMARY` (`knownTbCase`)",
        )

        // Same SQL Room generates for TbBenSummary and BenSearchFts (schemas/75.json).
        private const val TB_BEN_SUMMARY_CREATE_V75 = "CREATE TABLE IF NOT EXISTS `TB_BEN_SUMMARY` (`beneficiaryId` INTEGER NOT NULL," +
            " `hasScreening` INTEGER NOT NULL, `pregVitals` INTEGER NOT NULL, `xrayList` INTEGER NOT NULL," +
            " `xrayTier` INTEGER NOT NULL, `xrayKey` INTEGER NOT NULL, `tnOther` INTEGER NOT NULL," +
            " `tnTier` INTEGER NOT NULL, `tnKey` INTEGER NOT NULL, `hwc` INTEGER NOT NULL," +
            " `lc` INTEGER NOT NULL, `caFixed` INTEGER NOT NULL, `caD0` INTEGER NOT NULL," +
            " `caSym` INTEGER NOT NULL, `caElig` INTEGER NOT NULL, `presumptive` INTEGER NOT NULL," +
            " `tptIndex` INTEGER NOT NULL, `knownTbCase` INTEGER NOT NULL, `lastVisit` INTEGER NOT NULL," +
            " `genKey` INTEGER NOT NULL, `caCand` INTEGER NOT NULL, PRIMARY KEY(`beneficiaryId`))"

        private val TB_BEN_SUMMARY_INDEXES_V75 = listOf(
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_xray` ON `TB_BEN_SUMMARY` (`xrayTier` ASC, `xrayKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tn` ON `TB_BEN_SUMMARY` (`tnTier` ASC, `tnKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_hwc` ON `TB_BEN_SUMMARY` (`hwc` ASC, `genKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_lc` ON `TB_BEN_SUMMARY` (`lc` ASC, `genKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_ca` ON `TB_BEN_SUMMARY` (`caCand` ASC, `genKey` DESC, `beneficiaryId` DESC)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_presumptive` ON `TB_BEN_SUMMARY` (`presumptive`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_tpt` ON `TB_BEN_SUMMARY` (`tptIndex`)",
            "CREATE INDEX IF NOT EXISTS `ind_tbsum_known_tb` ON `TB_BEN_SUMMARY` (`knownTbCase`)",
        )

        private const val BEN_SEARCH_FTS_CREATE = "CREATE VIRTUAL TABLE IF NOT EXISTS `BEN_SEARCH_FTS` USING FTS4(`name` TEXT, `phone` TEXT," +
            " `phoneend` TEXT, `abha` TEXT, `head` TEXT, `spouse` TEXT, `father` TEXT, `benId` TEXT," +
            " `hhId` TEXT, `rch` TEXT, tokenize=unicode61)"

        val MIGRATION_72_73 = object : Migration(72, 73) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                database.execSQL(
                    "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.updatedDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId, b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod, b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus, b.loc_village_id as villageId, b.loc_village_name as villageName, b.abha_healthIdNumber as abhaId, b.isNewAbha, 0 as cbacFilled, NULL as cbacSyncState, 0 as cdrFilled, NULL as cdrSyncState, 0 as mdsrFilled, NULL as mdsrSyncState, NULL as pmsmaSyncState, 0 as pmsmaFilled, 0 as hbncFilled, 0 as hbycFilled, 0 as pwrFilled, NULL as pwrSyncState, NULL as doSyncState, NULL as irSyncState, NULL as crSyncState, 0 as ecrFilled, 0 as ectFilled, 0 as isMdsr, 0 as tbsnFilled, NULL as tbsnSyncState, 0 as tbspFilled, NULL as tbspSyncState, 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled, 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled, NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState, 0 as isDelivered, 0 as pwHrp, 0 as irFilled, 0 as crFilled, 0 as doFilled, b.isNonHH, b.isAvailableForCamp, b.reasonForNotAttendingCamp, b.otherReasonForNotAttendingCamp, b.screeningStatus, b.symptomsScreenedDate, b.chestXrayDoneDate, b.trunatTestDoneDate, b.placeOfCurrentLiving, b.otherPlaceOfCurrentLiving, b.institutionName FROM BENEFICIARY b LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId WHERE b.isDraft = 0 AND IFNULL(h.isDoorLocked, 0) = 0"
                )
            }
        }

        /**
         * v72: indexes for the push/sync-state lookups, village lists and household lists, and
         * drops of indexes that duplicated a primary key (ind_ben, ind_vitals_ben) or are covered
         * by a new composite (ind_ben_sync). Idempotent (IF [NOT] EXISTS) so the same SQL can be
         * appended to another release line's migration chain.
         */
        val MIGRATION_71_72 = object : Migration(71, 72) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Same table as MIGRATION_67_68. A UAT tablet on an earlier build of these
                // changes (v68/v69 under release-2.4's numbering) skips that step, so create it
                // here too; IF NOT EXISTS makes it a no-op everywhere else.
                database.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS DATA_MISSING_BEN_INFO (
                beneficiaryId INTEGER NOT NULL,
                status TEXT NOT NULL,
                reason TEXT NOT NULL,
                PRIMARY KEY(beneficiaryId)
            )
            """.trimIndent()
                )
                database.execSQL("DROP INDEX IF EXISTS `ind_ben`")
                database.execSQL("DROP INDEX IF EXISTS `ind_ben_sync`")
                database.execSQL("DROP INDEX IF EXISTS `ind_vitals_ben`")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_ben_sync_processed` ON `BENEFICIARY` (`syncState`, `processed`, `isDraft`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_ben_village_updated` ON `BENEFICIARY` (`loc_village_id`, `isDeactivate`, `updatedDate`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_hh_village` ON `HOUSEHOLD` (`loc_village_id`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_tbsn_sync` ON `TB_SCREENING` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_tbs_sync` ON `TB_SUSPECTED` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_tb_diagnostics_sync` ON `TB_DIAGNOSTICS` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_tb_confirmed_sync` ON `TB_CONFIRMED_TREATMENT` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_vitals_sync` ON `BEN_VITALS` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_general_opd_sync` ON `GENERAL_OPD` (`syncState`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_cbac_sync` ON `CBAC` (`syncState`)")
            }
        }

        val MIGRATION_60_61 = object : Migration(60, 61) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
                database.execSQL(
                    "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId, b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod, b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus, b.loc_village_id as villageId, b.abha_healthIdNumber as abhaId, b.isNewAbha, 0 as cbacFilled, NULL as cbacSyncState, 0 as cdrFilled, NULL as cdrSyncState, 0 as mdsrFilled, NULL as mdsrSyncState, NULL as pmsmaSyncState, 0 as pmsmaFilled, 0 as hbncFilled, 0 as hbycFilled, 0 as pwrFilled, NULL as pwrSyncState, NULL as doSyncState, NULL as irSyncState, NULL as crSyncState, 0 as ecrFilled, 0 as ectFilled, 0 as isMdsr, 0 as tbsnFilled, NULL as tbsnSyncState, 0 as tbspFilled, NULL as tbspSyncState, 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled, 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled, NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState, 0 as isDelivered, 0 as pwHrp, 0 as irFilled, 0 as crFilled, 0 as doFilled, b.isNonHH, b.isAvailableForCamp, b.reasonForNotAttendingCamp, b.otherReasonForNotAttendingCamp, b.screeningStatus, b.symptomsScreenedDate, b.chestXrayDoneDate, b.trunatTestDoneDate, b.placeOfCurrentLiving, b.otherPlaceOfCurrentLiving, b.institutionName FROM BENEFICIARY b LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId WHERE b.isDraft = 0 ORDER BY b.updatedDate DESC"
                )
            }
        }

        /*
         * release-2.4's schema changes, appended after main's 57->61 steps. On release-2.4 they
         * were numbered 57->58, 58->59 and 59->60, but main had already shipped different
         * migrations under those numbers, so they get new version numbers here. Each step checks
         * before it changes anything, so a device that ran the old 2.4 numbering (a UAT build)
         * can also run these safely.
         */
        val MIGRATION_61_62 = object : Migration(61, 62) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_SCREENING", "otherSymptomsDetails")) {
                    database.execSQL("ALTER TABLE `TB_SCREENING` ADD COLUMN `otherSymptomsDetails` TEXT")
                }
                // A device on an old release-2.4 build never ran main's 59->60, so it does not
                // have this index. IF NOT EXISTS does nothing on devices that already have it.
                database.execSQL("CREATE INDEX IF NOT EXISTS `ind_ben_reg_id` ON `BENEFICIARY` (`benRegId`)")
            }
        }

        val MIGRATION_62_63 = object : Migration(62, 63) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_DIAGNOSTICS", "sputumCollectionDate")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN sputumCollectionDate INTEGER")
                }
            }
        }

        val MIGRATION_63_64 = object : Migration(63, 64) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_CONFIRMED_TREATMENT", "remarks")) {
                    database.execSQL("ALTER TABLE TB_CONFIRMED_TREATMENT ADD COLUMN remarks TEXT DEFAULT NULL")
                }
            }
        }
        // TB confirmed treatment form: "Adherence to Medicines" removed and "Side Effects" added.
        // minSdk 25 has no ALTER TABLE ... DROP COLUMN, so rebuild TB_CONFIRMED_TREATMENT.
        private val MIGRATION_64_65 = object : Migration(64, 65) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!tableExists(database, "TB_CONFIRMED_TREATMENT")) return

                val hasAdherenceColumn =
                    columnExists(database, "TB_CONFIRMED_TREATMENT", "adherenceToMedicines")
                val hasSideEffectsColumn =
                    columnExists(database, "TB_CONFIRMED_TREATMENT", "sideEffects")
                // Added by MIGRATION_63_64; the rebuild must keep it or Room's schema check fails.
                val hasRemarksColumn =
                    columnExists(database, "TB_CONFIRMED_TREATMENT", "remarks")

                if (!hasAdherenceColumn) {
                    if (!hasSideEffectsColumn) {
                        database.execSQL(
                            "ALTER TABLE TB_CONFIRMED_TREATMENT ADD COLUMN sideEffects TEXT"
                        )
                    }
                    return
                }

                database.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `TB_CONFIRMED_TREATMENT_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `benId` INTEGER NOT NULL,
                `regimenType` TEXT,
                `treatmentStartDate` INTEGER NOT NULL,
                `expectedTreatmentCompletionDate` INTEGER,
                `followUpDate` INTEGER,
                `monthlyFollowUpDone` TEXT,
                `anyDiscomfort` INTEGER,
                `sideEffects` TEXT,
                `treatmentCompleted` INTEGER,
                `actualTreatmentCompletionDate` INTEGER,
                `treatmentOutcome` TEXT,
                `remarks` TEXT,
                `dateOfDeath` INTEGER,
                `placeOfDeath` TEXT,
                `reasonForDeath` TEXT NOT NULL,
                `reasonForNotCompleting` TEXT,
                `syncState` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `serverUpdatedDate` INTEGER,
                FOREIGN KEY(`benId`) REFERENCES `BENEFICIARY`(`beneficiaryId`)
                    ON UPDATE CASCADE ON DELETE CASCADE
            )
            """.trimIndent()
                )

                val columns = """
            `id`, `benId`, `regimenType`, `treatmentStartDate`,
            `expectedTreatmentCompletionDate`, `followUpDate`,
            `monthlyFollowUpDone`, `anyDiscomfort`,
            ${if (hasSideEffectsColumn) "`sideEffects`" else "NULL"},
            `treatmentCompleted`, `actualTreatmentCompletionDate`,
            `treatmentOutcome`,
            ${if (hasRemarksColumn) "`remarks`" else "NULL"},
            `dateOfDeath`, `placeOfDeath`,
            `reasonForDeath`, `reasonForNotCompleting`,
            `syncState`, `createdAt`, `updatedAt`, `serverUpdatedDate`
        """.trimIndent().replace("\n", " ")

                database.execSQL(
                    """
            INSERT INTO `TB_CONFIRMED_TREATMENT_new` (
                `id`, `benId`, `regimenType`, `treatmentStartDate`,
                `expectedTreatmentCompletionDate`, `followUpDate`,
                `monthlyFollowUpDone`, `anyDiscomfort`, `sideEffects`,
                `treatmentCompleted`, `actualTreatmentCompletionDate`,
                `treatmentOutcome`, `remarks`, `dateOfDeath`, `placeOfDeath`,
                `reasonForDeath`, `reasonForNotCompleting`,
                `syncState`, `createdAt`, `updatedAt`, `serverUpdatedDate`
            )
            SELECT $columns FROM `TB_CONFIRMED_TREATMENT`
            """.trimIndent()
                )

                database.execSQL("DROP TABLE `TB_CONFIRMED_TREATMENT`")

                database.execSQL(
                    "ALTER TABLE `TB_CONFIRMED_TREATMENT_new` RENAME TO `TB_CONFIRMED_TREATMENT`"
                )

                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `ind_tb_confirmed` ON `TB_CONFIRMED_TREATMENT` (`benId`)"
                )
            }
        }

        // Dynamic forms: option's stable optionUuid, used to carry answers across form versions
        // even when an option's optionValue is renamed. Filled on the next schema store.
        private val MIGRATION_65_66 = object : Migration(65, 66) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (tableExists(database, "t_question_option") &&
                    !columnExists(database, "t_question_option", "optionUuid")
                ) {
                    database.execSQL("ALTER TABLE t_question_option ADD COLUMN optionUuid TEXT")
                }
            }
        }

        // Dynamic forms: requiresBackFill and editableAfterSubmit flags in t_section_question
        private val MIGRATION_66_67 = object : Migration(66,67) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!tableExists(database, "t_section_question")) return
                if (!columnExists(database, "t_section_question", "requiresBackFill")) {
                    database.execSQL("ALTER TABLE t_section_question ADD COLUMN requiresBackFill INTEGER NOT NULL DEFAULT 0")
                }
                if (!columnExists(database, "t_section_question", "editableAfterSubmit")) {
                    database.execSQL("ALTER TABLE t_section_question ADD COLUMN editableAfterSubmit INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

        private val MIGRATION_67_68 = object : Migration(67, 68) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS DATA_MISSING_BEN_INFO (
                beneficiaryId INTEGER NOT NULL,
                status TEXT NOT NULL,
                reason TEXT NOT NULL,
                PRIMARY KEY(beneficiaryId)
            )
            """.trimIndent()
                )
            }
        }

        private val MIGRATION_68_69 = object : Migration(68, 69) {
            override fun migrate(database: SupportSQLiteDatabase) {
                recreateBenBasicCacheView(database)
            }
        }

        private val MIGRATION_69_70 = object : Migration(69, 70) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "HOUSEHOLD", "isDoorLocked")) {
                    database.execSQL(
                        "ALTER TABLE HOUSEHOLD ADD COLUMN isDoorLocked INTEGER NOT NULL DEFAULT 0"
                    )
                }
                if (!columnExists(database, "HOUSEHOLD", "doorLockVisitDate")) {
                    database.execSQL(
                        "ALTER TABLE HOUSEHOLD ADD COLUMN doorLockVisitDate INTEGER"
                    )
                }
                recreateBenBasicCacheView(database, excludeDoorLocked = true)
            }
        }

        private val MIGRATION_70_71 = object : Migration(70, 71) {
            override fun migrate(database: SupportSQLiteDatabase) {
                if (!columnExists(database, "TB_CONFIRMED_TREATMENT", "treatmentType"))
                    database.execSQL("ALTER TABLE TB_CONFIRMED_TREATMENT ADD COLUMN treatmentType TEXT")
                if (!columnExists(database, "TB_CONFIRMED_TREATMENT", "dsTbRegimen"))
                    database.execSQL("ALTER TABLE TB_CONFIRMED_TREATMENT ADD COLUMN dsTbRegimen TEXT")
                if (!columnExists(database, "TB_CONFIRMED_TREATMENT", "pmdtRegimen"))
                    database.execSQL("ALTER TABLE TB_CONFIRMED_TREATMENT ADD COLUMN pmdtRegimen TEXT")
            }
        }

        private fun recreateBenBasicCacheView(
            database: SupportSQLiteDatabase,
            excludeDoorLocked: Boolean = false
        ) {
            database.execSQL("DROP VIEW IF EXISTS `BEN_BASIC_CACHE`")
            if (excludeDoorLocked) {
                // Final view after the release-2.4 -> 2.5 merge. Must equal the @DatabaseView in
                // model/Ben.kt exactly (2.4's literal-column view + villageName + door-lock filter),
                // or Room fails validation on open. Only MIGRATION_68_69 passes true; do not edit
                // this SQL - a later view change needs its own new migration.
                database.execSQL(
                    "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId" +
                            ", b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod" +
                            ", b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus" +
                            ", b.loc_village_id as villageId, b.loc_village_name as villageName, b.abha_healthIdNumber as abhaId" +
                            ", b.isNewAbha" +
                            ", 0 as cbacFilled, NULL as cbacSyncState" +
                            ", 0 as cdrFilled, NULL as cdrSyncState" +
                            ", 0 as mdsrFilled, NULL as mdsrSyncState" +
                            ", NULL as pmsmaSyncState, 0 as pmsmaFilled" +
                            ", 0 as hbncFilled" +
                            ", 0 as hbycFilled" +
                            ", 0 as pwrFilled, NULL as pwrSyncState" +
                            ", NULL as doSyncState, NULL as irSyncState, NULL as crSyncState" +
                            ", 0 as ecrFilled, 0 as ectFilled" +
                            ", 0 as isMdsr" +
                            ", 0 as tbsnFilled, NULL as tbsnSyncState" +
                            ", 0 as tbspFilled, NULL as tbspSyncState" +
                            ", 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled" +
                            ", 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled" +
                            ", NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState" +
                            ", 0 as isDelivered, 0 as pwHrp" +
                            ", 0 as irFilled, 0 as crFilled, 0 as doFilled" +
                            ", b.isNonHH" +
                            ", b.isAvailableForCamp" +
                            ", b.reasonForNotAttendingCamp" +
                            ", b.otherReasonForNotAttendingCamp" +
                            ", b.screeningStatus" +
                            ", b.symptomsScreenedDate" +
                            ", b.chestXrayDoneDate" +
                            ", b.trunatTestDoneDate" +
                            ", b.placeOfCurrentLiving" +
                            ", b.otherPlaceOfCurrentLiving" +
                            ", b.institutionName" +
                            " FROM BENEFICIARY b " +
                            "LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId " +
                            "WHERE b.isDraft = 0 AND IFNULL(h.isDoorLocked, 0) = 0 ORDER BY b.updatedDate DESC"
                )
                return
            }
            database.execSQL(
                "CREATE VIEW `BEN_BASIC_CACHE` AS SELECT b.beneficiaryId as benId,b.isMarried,b.noOfAliveChildren, b.noOfChildren, b.doYouHavechildren ,b.isConsent as isConsent, b.motherName as motherName, b.householdId as hhId, b.regDate, b.createdDate, b.firstName as benName, b.lastName as benSurname, b.gender, b.dob as dob,b.isDeactivate, b.isDeath,b.isDeathValue,b.dateOfDeath,b.timeOfDeath,b.reasonOfDeath,b.reasonOfDeathId,b.placeOfDeath,b.placeOfDeathId,b.otherPlaceOfDeath,b.isSpouseAdded,b.isChildrenAdded, b.familyHeadRelationPosition as relToHeadId" +
                        ", b.contactNumber as mobileNo, b.fatherName,IFNULL(h.fam_familyHeadName,'') as familyHeadName, b.gen_spouseName as spouseName, b.rchId, b.nikshayId, b.gen_lastMenstrualPeriod as lastMenstrualPeriod" +
                        ", b.isHrpStatus as hrpStatus, b.syncState, b.gen_reproductiveStatusId as reproductiveStatusId, b.isKid, b.immunizationStatus" +
                        ", b.loc_village_id as villageId, b.loc_village_name as villageName, b.abha_healthIdNumber as abhaId" +
                        ", b.isNewAbha" +
                        ", IFNULL(cbac.benId IS NOT NULL, 0) as cbacFilled, cbac.syncState as cbacSyncState" +
                        ", 0 as cdrFilled, NULL as cdrSyncState" +
                        ", 0 as mdsrFilled, NULL as mdsrSyncState" +
                        ", NULL as pmsmaSyncState, 0 as pmsmaFilled" +
                        ", 0 as hbncFilled" +
                        ", 0 as hbycFilled" +
                        ", 0 as pwrFilled, NULL as pwrSyncState" +
                        ", NULL as doSyncState, NULL as irSyncState, NULL as crSyncState" +
                        ", 0 as ecrFilled, 0 as ectFilled" +
                        ", 0 as isMdsr" +
                        ", IFNULL(tbsn.benId IS NOT NULL, 0) as tbsnFilled, tbsn.syncState as tbsnSyncState" +
                        ", IFNULL(tbsp.benId IS NOT NULL, 0) as tbspFilled, tbsp.syncState as tbspSyncState" +
                        ", 0 as hrppaFilled, 0 as hrpnpaFilled, 0 as hrpmbpFilled" +
                        ", 0 as hrptFilled, 0 as hrptrackingDone, 0 as hrnptrackingDone, 0 as hrnptFilled" +
                        ", NULL as hrppaSyncState, NULL as hrpnpaSyncState, NULL as hrpmbpSyncState, NULL as hrptSyncState, NULL as hrnptSyncState" +
                        ", 0 as isDelivered, 0 as pwHrp" +
                        ", 0 as irFilled, 0 as crFilled, 0 as doFilled" +
                        ", b.isNonHH" +
                        ", b.isAvailableForCamp" +
                        ", b.reasonForNotAttendingCamp" +
                        ", b.otherReasonForNotAttendingCamp" +
                        ", b.screeningStatus" +
                        ", b.symptomsScreenedDate" +
                        ", b.chestXrayDoneDate" +
                        ", b.trunatTestDoneDate" +
                        ", b.placeOfCurrentLiving" +
                        ", b.otherPlaceOfCurrentLiving" +
                        ", b.institutionName" +
                        " FROM BENEFICIARY b " +
                        "LEFT JOIN HOUSEHOLD h ON b.householdId = h.householdId " +
                        "LEFT OUTER JOIN CBAC cbac ON b.beneficiaryId = cbac.benId " +
                        "LEFT OUTER JOIN TB_SCREENING tbsn ON b.beneficiaryId = tbsn.benId " +
                        "LEFT OUTER JOIN TB_SUSPECTED tbsp ON b.beneficiaryId = tbsp.benId " +
                        (if (excludeDoorLocked) {
                            "WHERE b.isDraft = 0 AND IFNULL(h.isDoorLocked, 0) = 0 GROUP BY b.beneficiaryId ORDER BY b.updatedDate DESC"
                        } else {
                            "WHERE b.isDraft = 0 GROUP BY b.beneficiaryId ORDER BY b.updatedDate DESC"
                        })
            )
        }

        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(database: SupportSQLiteDatabase) {

                val householdFamilyColumns = listOf(
                    "fam_totalHhMembers INTEGER DEFAULT NULL",
                    "fam_isRegisteredAtCampSite TEXT DEFAULT NULL",
                    "fam_isRegisteredAtCampSiteId INTEGER DEFAULT 0"
                )
                householdFamilyColumns.forEach { columnDefinition ->
                    val columnName = columnDefinition.substringBefore(" ")
                    if (!columnExists(database, "HOUSEHOLD", columnName)) {
                        database.execSQL("ALTER TABLE HOUSEHOLD ADD COLUMN $columnDefinition")
                    }
                }

                if (!columnExists(database, "TB_DIAGNOSTICS", "xrayOrderId")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN xrayOrderId TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "xrayOrderStatus")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN xrayOrderStatus TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "trueNatOrderId")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN trueNatOrderId TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "trueNatOrderStatus")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN trueNatOrderStatus TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "trueNatRifResult")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN trueNatRifResult TEXT DEFAULT NULL")
                }
            }
        }

        private val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(database: SupportSQLiteDatabase) {
                /*database.execSQL("DROP INDEX IF EXISTS `index_t_form_response_beneficiaryId`")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_t_form_response_beneficiaryId_formVersionId` " +
                            "ON `t_form_response` (`beneficiaryId`, `formVersionId`)"
                )*/
                if (!columnExists(database, "TB_DIAGNOSTICS", "rifOrderId")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN rifOrderId TEXT DEFAULT NULL")
                }
                if (!columnExists(database, "TB_DIAGNOSTICS", "rifOrderStatus")) {
                    database.execSQL("ALTER TABLE TB_DIAGNOSTICS ADD COLUMN rifOrderStatus TEXT DEFAULT NULL")
                }
            }
        }


        private fun addVitalGeneralExaminationColumns(database: SupportSQLiteDatabase) {
            val columns = listOf(
                "benRegId INTEGER NOT NULL DEFAULT 0",
                "pallorId INTEGER DEFAULT NULL",
                "pallor TEXT DEFAULT NULL",
                "icterusId INTEGER DEFAULT NULL",
                "icterus TEXT DEFAULT NULL",
                "cyanosisId INTEGER DEFAULT NULL",
                "cyanosis TEXT DEFAULT NULL",
                "clubbingId INTEGER DEFAULT NULL",
                "clubbing TEXT DEFAULT NULL",
                "lymphadenopathyId INTEGER DEFAULT NULL",
                "lymphadenopathy TEXT DEFAULT NULL",
                "oedemaId INTEGER DEFAULT NULL",
                "oedema TEXT DEFAULT NULL",
                "keyPopulationRiskFactorIds TEXT DEFAULT NULL",
                "keyPopulationRiskFactors TEXT DEFAULT NULL",
                "hivStatusId INTEGER DEFAULT NULL",
                "hivStatus TEXT DEFAULT NULL",
                "referralToHwcNeeded INTEGER DEFAULT NULL",
                "referralTriggers TEXT DEFAULT NULL"
            )
            columns.forEach { columnDefinition ->
                val columnName = columnDefinition.substringBefore(" ")
                if (!columnExists(database, "BEN_VITALS", columnName)) {
                    database.execSQL("ALTER TABLE BEN_VITALS ADD COLUMN $columnDefinition")
                }
            }
        }

        private fun addVitalGeneralExaminationIdColumns(database: SupportSQLiteDatabase) {
            val columns = listOf(
                "pallorId INTEGER DEFAULT NULL",
                "icterusId INTEGER DEFAULT NULL",
                "cyanosisId INTEGER DEFAULT NULL",
                "clubbingId INTEGER DEFAULT NULL",
                "lymphadenopathyId INTEGER DEFAULT NULL",
                "oedemaId INTEGER DEFAULT NULL",
                "keyPopulationRiskFactorIds TEXT DEFAULT NULL",
                "hivStatusId INTEGER DEFAULT NULL"
            )
            columns.forEach { columnDefinition ->
                val columnName = columnDefinition.substringBefore(" ")
                if (!columnExists(database, "BEN_VITALS", columnName)) {
                    database.execSQL("ALTER TABLE BEN_VITALS ADD COLUMN $columnDefinition")
                }
            }
        }

        private fun addTBScreeningReferralColumns(database: SupportSQLiteDatabase) {
            val columns = listOf(
                "referredForDigitalChestXray INTEGER DEFAULT NULL",
                "referredForSputumCollection INTEGER DEFAULT NULL",
                "sputumSampleSubmittedAt TEXT DEFAULT NULL",
                "recommendedForTruenatTest INTEGER DEFAULT NULL",
                "recommendedForLiquidCultureTest INTEGER DEFAULT NULL",
                "reasonForDenialForGettingTested TEXT DEFAULT NULL"
            )
            columns.forEach { columnDefinition ->
                val columnName = columnDefinition.substringBefore(" ")
                if (!columnExists(database, "TB_SCREENING", columnName)) {
                    database.execSQL("ALTER TABLE TB_SCREENING ADD COLUMN $columnDefinition")
                }
            }
        }

        /*private val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addTBScreeningRiskFactorColumns(database)
            }
        }*/

        private fun addTBScreeningRiskFactorColumns(database: SupportSQLiteDatabase) {
            val columns = listOf(
                "keyPopulationRiskFactorIds TEXT DEFAULT NULL",
                "keyPopulationRiskFactors TEXT DEFAULT NULL",
                "hivStatusId INTEGER DEFAULT NULL",
                "hivStatus TEXT DEFAULT NULL"
            )
            columns.forEach { columnDefinition ->
                val columnName = columnDefinition.substringBefore(" ")
                if (!columnExists(database, "TB_SCREENING", columnName)) {
                    database.execSQL("ALTER TABLE TB_SCREENING ADD COLUMN $columnDefinition")
                }
            }
        }

        private fun addLocationRecordExtraColumns(
            database: SupportSQLiteDatabase,
            tableName: String
        ) {
            val columns = listOf(
                "loc_tu_id INTEGER DEFAULT NULL",
                "loc_tu_name TEXT DEFAULT NULL",
                "loc_tu_nameHindi TEXT DEFAULT NULL",
                "loc_tu_nameAssamese TEXT DEFAULT NULL",
                "loc_healthFacility_id INTEGER DEFAULT NULL",
                "loc_healthFacility_name TEXT DEFAULT NULL",
                "loc_healthFacility_nameHindi TEXT DEFAULT NULL",
                "loc_healthFacility_nameAssamese TEXT DEFAULT NULL"
            )
            columns.forEach { columnDefinition ->
                val columnName = columnDefinition.substringBefore(" ")
                if (!columnExists(database, tableName, columnName)) {
                    database.execSQL("ALTER TABLE $tableName ADD COLUMN $columnDefinition")
                }
            }
        }


        // Bump together with a new MIGRATION_x_y added to MIGRATIONS below.
        const val DB_VERSION = 83

        // Oldest schema version that can be migrated in place.
        const val OLDEST_MIGRATABLE_VERSION = 2

        // Every migration, in order. InAppDbMigrationsTest checks that it covers each
        // step from OLDEST_MIGRATABLE_VERSION to DB_VERSION.
        internal val MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            MIGRATION_20_21,
            MIGRATION_21_22,
            MIGRATION_22_23,
            MIGRATION_23_24,
            MIGRATION_24_25,
            MIGRATION_25_26,
            MIGRATION_26_27,
            MIGRATION_27_28,
            MIGRATION_28_29,
            MIGRATION_29_30,
            MIGRATION_30_31,
            MIGRATION_31_32,
            MIGRATION_32_33,
            MIGRATION_33_34,
            MIGRATION_34_35,
            MIGRATION_35_36,
            MIGRATION_36_37,
            MIGRATION_37_38,
            MIGRATION_38_39,
            MIGRATION_39_40,
            MIGRATION_40_41,
            MIGRATION_41_42,
            MIGRATION_42_43,
            MIGRATION_43_44,
            MIGRATION_44_45,
            MIGRATION_45_46,
            MIGRATION_46_47,
            MIGRATION_47_48,
            MIGRATION_48_49,
            MIGRATION_49_50,
            MIGRATION_50_51,
            MIGRATION_51_52,
            MIGRATION_52_53,
            MIGRATION_53_54,
            MIGRATION_54_55,
            MIGRATION_55_56,
            MIGRATION_56_57,
            MIGRATION_57_58,
            MIGRATION_58_59,
            MIGRATION_59_60,
            MIGRATION_60_61,
            MIGRATION_61_62,
            MIGRATION_62_63,
            MIGRATION_63_64,
            MIGRATION_64_65,
            MIGRATION_65_66,
            MIGRATION_66_67,
            MIGRATION_67_68,
            MIGRATION_68_69,
            MIGRATION_69_70,
            MIGRATION_70_71,
            MIGRATION_71_72,
            MIGRATION_72_73,
            MIGRATION_73_74,
            MIGRATION_74_75,
            MIGRATION_75_76,
            MIGRATION_76_77,
            MIGRATION_77_78,
            MIGRATION_78_79,
            MIGRATION_79_80,
            MIGRATION_80_81,
            MIGRATION_81_82,
            MIGRATION_82_83
        )

        fun getInstance(appContext: Context): InAppDb {

            synchronized(this) {
                var instance = INSTANCE
                if (instance == null) {
                    val isDebug = appContext.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

                    val builder = Room.databaseBuilder(
                        appContext,
                        InAppDb::class.java,
                        "Sakhi-2.0-In-app-database"
                    )

                    if (!isDebug) {
                        val passphrase = DatabaseKeyManager.getDatabasePassphrase(appContext)
                        RoomDbEncryptionHelper.encryptIfNeeded(
                            context = appContext,
                            dbName = "Sakhi-2.0-In-app-database",
                            passphrase = passphrase
                        )
                        val factory = SupportOpenHelperFactory(String(passphrase).toByteArray(Charsets.UTF_8))
                        builder.openHelperFactory(factory)
                    }

                    instance = builder
                        .addMigrations(*MIGRATIONS)
                        // Room's default is transactionExecutor = ArchTaskExecutor's IO pool and
                        // queryExecutor = that same object - ONE pool of 4 threads shared by every
                        // query, every suspend DAO call and every withTransaction block.
                        //
                        // The pull runs several page coroutines in parallel and each wraps its
                        // page in a transaction, so all 4 threads were held for the length of a
                        // page (measured at 12-14s). Anything that needed the pool during that
                        // window - notably Paging's load() - was queued, then cancelled by the
                        // next invalidation before it ever ran. A trace of an X-ray list open
                        // showed 383 PagingSource creations and zero load() calls: the list was
                        // not slow, its query was never executed.
                        //
                        // Separate pools mean a long write transaction can no longer starve reads.
                        .setQueryExecutor(queryExecutor)
                        .setTransactionExecutor(transactionExecutor)
                        // Never wipe the database for a missing migration: it holds records not
                        // yet synced. A missing migration now fails at launch (and in
                        // InAppDbMigrationsTest) instead of silently deleting field data. Only
                        // version 1, which has no migration and is not in the field, may be reset.
                        .fallbackToDestructiveMigrationFrom(1)
                        // TB_BEN_SUMMARY triggers: also on a fresh install, where no migration runs.
                        .addCallback(TbBenSummarySql.CALLBACK)
                        .build()
                    val built = instance
                    queryExecutor.execute {
                        try {
                            TrackerPin.pinAllTables(built)
                        } catch (e: Exception) {
                            Log.w("InAppDb", "could not pin tracked tables", e)
                        }
                    }

                    INSTANCE = instance
                }
                return instance
            }
        }
    }
}
