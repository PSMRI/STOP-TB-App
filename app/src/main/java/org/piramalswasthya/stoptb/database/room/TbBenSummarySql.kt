package org.piramalswasthya.stoptb.database.room

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * SQL that keeps TB_BEN_SUMMARY ([org.piramalswasthya.stoptb.model.TbBenSummary]) in step with
 * the TB tables. Each column repeats the rule of the list it serves (BenSearchQueries source
 * branches, TbCaseSql); TbBenSummaryEquivalenceTest checks that the lists
 * built on this table return the same rows, in the same order, as those rules.
 *
 * Triggers recompute one beneficiary's row whenever one of their source rows is inserted,
 * deleted, or updated in a column the rules read. Updates of other columns (syncState after a
 * push) do not fire them.
 */
object TbBenSummarySql {

    const val TABLE = "TB_BEN_SUMMARY"

    private const val PRESUMPTIVE_XRAY = "('POSITIVE', 'TB PRESUMPTIVE', 'ABNORMAL BUT NOT TB PRESUMPTIVE')"
    private const val POSITIVE_NAAT = "('POSITIVE', 'MTB DETECTED', 'TB POSITIVE')"
    private const val NEGATIVE_NAAT = "('NEGATIVE', 'MTB NOT DETECTED', 'TB NEGATIVE')"

    /** Table each alias used below refers to. */
    private val ALIASES = mapOf(
        "s" to "TB_SCREENING", "scr" to "TB_SCREENING", "tbs" to "TB_SCREENING",
        "ts" to "TB_SUSPECTED", "sus" to "TB_SUSPECTED", "su" to "TB_SUSPECTED",
        "td" to "TB_DIAGNOSTICS", "dx" to "TB_DIAGNOSTICS", "d2" to "TB_DIAGNOSTICS", "d" to "TB_DIAGNOSTICS",
        "v" to "BEN_VITALS",
        "tc" to "TB_CONFIRMED_TREATMENT",
        "bt" to "BENEFICIARY",
    )

    private val SOURCE_TABLES = listOf("TB_SCREENING", "TB_SUSPECTED", "TB_DIAGNOSTICS", "BEN_VITALS", "TB_CONFIRMED_TREATMENT")

    private fun ex(table: String, alias: String, cond: String) =
        "EXISTS (SELECT 1 FROM $table $alias WHERE $alias.benId = x.benId AND $cond)"

    private fun any(table: String, alias: String) =
        "EXISTS (SELECT 1 FROM $table $alias WHERE $alias.benId = x.benId)"

    /** Order tier of the latest diagnostics row `d`: same CASE as the X-ray / TrueNat list order. */
    private fun tier(status: String, orderId: String) =
        "CASE IFNULL(d.$status, '') WHEN 'FAILED' THEN 0 WHEN 'MANUAL_ENTRY' THEN 0" +
            " WHEN '' THEN (CASE WHEN d.$orderId IS NOT NULL THEN 1 ELSE 2 END)" +
            " WHEN 'COMPLETED' THEN 3 WHEN 'CLOSED' THEN 4 ELSE 1 END"

    private fun key(status: String) =
        "(CASE WHEN d.$status IN ('FAILED', 'MANUAL_ENTRY') THEN -1 ELSE 1 END) * COALESCE(x.lastVisit, 0)"

    private const val SYMPTOMATIC = "(scr.coughMoreThan2Weeks = 1 OR scr.bloodInSputum = 1" +
        " OR scr.feverMoreThan2Weeks = 1 OR scr.riseOfFever = 1 OR scr.lossOfAppetite = 1" +
        " OR scr.lossOfWeight = 1 OR scr.nightSweats = 1 OR scr.historyOfTb = 1" +
        " OR scr.takingAntiTBDrugs = 1 OR scr.familySufferingFromTB = 1" +
        " OR scr.chestPain = 1 OR scr.shortnessOfBreath = 1 OR scr.fatigue = 1 OR scr.otherSymptoms = 1" +
        " OR scr.failureToGainWeightInChildren = 1 OR scr.decreasedActivityOrPlayfulnessInChildren = 1)"

    private const val ABNORMAL_VITALS = "((v.pulseRate IS NOT NULL AND v.pulseRate < 60)" +
        " OR (v.pulseRate IS NOT NULL AND v.pulseRate > 90)" +
        " OR (v.bpSystolic IS NOT NULL AND v.bpSystolic < 90)" +
        " OR (v.bpSystolic IS NOT NULL AND v.bpSystolic >= 140)" +
        " OR (v.bpDiastolic IS NOT NULL AND v.bpDiastolic < 60)" +
        " OR (v.bpDiastolic IS NOT NULL AND v.bpDiastolic >= 90)" +
        " OR (v.rbs IS NOT NULL AND v.rbs >= 100)" +
        " OR (v.spo2 IS NOT NULL AND v.spo2 < 95)" +
        " OR (v.haemoglobin IS NOT NULL AND v.haemoglobin <= 10)" +
        " OR (v.pallorId = 1 OR UPPER(TRIM(IFNULL(v.pallor, ''))) IN ('PRESENT', 'YES'))" +
        " OR (v.icterusId = 1 OR UPPER(TRIM(IFNULL(v.icterus, ''))) IN ('PRESENT', 'YES'))" +
        " OR (v.cyanosisId = 1 OR UPPER(TRIM(IFNULL(v.cyanosis, ''))) IN ('PRESENT', 'YES'))" +
        " OR (v.clubbingId = 1 OR UPPER(TRIM(IFNULL(v.clubbing, ''))) IN ('PRESENT', 'YES'))" +
        " OR (v.lymphadenopathyId = 1 OR UPPER(TRIM(IFNULL(v.lymphadenopathy, ''))) IN ('PRESENT', 'YES'))" +
        " OR (v.oedemaId = 1 OR UPPER(TRIM(IFNULL(v.oedema, ''))) IN ('PRESENT', 'YES')))"

    /** Column name to the expression that computes it for beneficiary x.benId. Order = insert order. */
    internal val COLUMNS: LinkedHashMap<String, String> = linkedMapOf(
        "hasScreening" to any("TB_SCREENING", "s"),
        "pregVitals" to ex("BEN_VITALS", "v", "v.keyPopulationRiskFactors LIKE '%PREGNANCY%'"),
        // BenSearchQueries source 6
        "xrayList" to "(" + ex("TB_SUSPECTED", "ts", "ts.isChestXRayDone IS NOT NULL") +
            " OR " + ex("TB_DIAGNOSTICS", "td", "td.isChestXRayDone IS NOT NULL") +
            " OR " + any("TB_SCREENING", "s") + ")",
        "xrayTier" to tier("xrayOrderStatus", "xrayOrderId"),
        "xrayKey" to key("xrayOrderStatus"),
        // BenSearchQueries source 7, all but the pregnancy branch (that one needs reproductiveStatusId)
        "tnOther" to "(" +
            ex("TB_SUSPECTED", "ts", "(ts.isNaatConducted IS NOT NULL OR UPPER(IFNULL(ts.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY)") +
            " OR " + ex(
                "TB_DIAGNOSTICS", "td",
                "(td.trueNatOrderId IS NOT NULL OR td.trueNatOrderStatus IS NOT NULL OR td.isNaatConducted IS NOT NULL" +
                    " OR UPPER(IFNULL(td.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY)"
            ) +
            " OR " + ex(
                "TB_SCREENING", "tbs",
                "(tbs.recommendedForTruenatTest = 1 OR tbs.referredForSputumCollection = 1 OR tbs.bloodInSputum = 1" +
                    " OR tbs.coughMoreThan2Weeks = 1 OR tbs.feverMoreThan2Weeks = 1 OR tbs.riseOfFever = 1" +
                    " OR tbs.lossOfAppetite = 1 OR tbs.lossOfWeight = 1 OR tbs.nightSweats = 1 OR tbs.historyOfTb = 1" +
                    " OR tbs.takingAntiTBDrugs = 1 OR tbs.familySufferingFromTB = 1 OR UPPER(IFNULL(tbs.asymptomatic, '')) = 'NO')"
            ) + ")",
        "tnTier" to tier("trueNatOrderStatus", "trueNatOrderId"),
        "tnKey" to key("trueNatOrderStatus"),
        // BenSearchQueries source 5, all but BENEFICIARY.temperature
        "hwc" to "(" + ex("BEN_VITALS", "v", ABNORMAL_VITALS) +
            " OR " + ex("TB_SUSPECTED", "ts", "UPPER(IFNULL(ts.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY AND UPPER(IFNULL(ts.naatResult, '')) IN $NEGATIVE_NAAT") +
            " OR " + ex("TB_DIAGNOSTICS", "td", "UPPER(IFNULL(td.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY AND UPPER(IFNULL(td.naatResult, '')) IN $NEGATIVE_NAAT") +
            " OR EXISTS (SELECT 1 FROM BENEFICIARY bt WHERE bt.beneficiaryId = x.benId AND bt.temperature IS NOT NULL AND bt.temperature >= 100.0))",
        // LIQUID_CULTURE_REFERRAL_CONDITION (source 8)
        "lc" to "(" + ex("TB_SUSPECTED", "ts", "ts.isLiquidCultureConducted IS NOT NULL") +
            " OR " + ex("TB_DIAGNOSTICS", "td", "td.isLiquidCultureConducted IS NOT NULL") +
            " OR " + ex(
                "TB_SCREENING", "tbs",
                "(tbs.recommendedForLiquidCultureTest = 1 OR tbs.historyOfTb = 1 OR tbs.takingAntiTBDrugs = 1 OR tbs.familySufferingFromTB = 1)"
            ) + ")",
        // TbCaseSql.PRESUMPTIVE, ignoring visit dates
        "presumptive" to "(" + any("TB_SCREENING", "scr") +
            " AND (" + ex("TB_SCREENING", "scr", SYMPTOMATIC) +
            " OR " + ex("TB_SUSPECTED", "sus", "UPPER(IFNULL(sus.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY") +
            " OR " + ex("TB_DIAGNOSTICS", "dx", "UPPER(IFNULL(dx.chestXRayResult, '')) IN $PRESUMPTIVE_XRAY") + ")" +
            " AND NOT " + ex(
                "TB_SUSPECTED", "sus",
                "(IFNULL(sus.isConfirmed, 0) = 1 OR IFNULL(sus.isTBConfirmed, 0) = 1" +
                    " OR UPPER(IFNULL(sus.naatResult, '')) IN $POSITIVE_NAAT OR UPPER(IFNULL(sus.liquidCultureResult, '')) = 'POSITIVE')"
            ) +
            " AND NOT " + ex(
                "TB_DIAGNOSTICS", "dx",
                "(IFNULL(dx.isConfirmed, 0) = 1 OR IFNULL(dx.isTBConfirmed, 0) = 1" +
                    " OR UPPER(IFNULL(dx.naatResult, '')) IN $POSITIVE_NAAT OR UPPER(IFNULL(dx.liquidCultureResult, '')) = 'POSITIVE')"
            ) +
            " AND NOT " + any("TB_CONFIRMED_TREATMENT", "tc") + ")",
        // BenSearchQueries source 9 (narrower than TbCaseSql.CONFIRMED on purpose)
        "tptIndex" to "(" + ex("TB_SUSPECTED", "ts", "ts.isTbConfirmed = 1") +
            " OR " + ex(
                "TB_DIAGNOSTICS", "td",
                "(td.isTbConfirmed = 1 OR UPPER(IFNULL(td.naatResult, '')) IN $POSITIVE_NAAT OR UPPER(IFNULL(td.liquidCultureResult, '')) = 'POSITIVE')"
            ) + ")",
        // TBDao.getScreeningsForKnownTbContacts
        "knownTbCase" to "(" + ex("TB_SUSPECTED", "ts", "(IFNULL(ts.isTBConfirmed, 0) = 1 OR IFNULL(ts.isConfirmed, 0) = 1)") +
            " OR " + ex(
                "TB_DIAGNOSTICS", "td",
                "(IFNULL(td.isTBConfirmed, 0) = 1 OR IFNULL(td.isConfirmed, 0) = 1" +
                    " OR UPPER(IFNULL(td.naatResult, '')) IN $POSITIVE_NAAT OR UPPER(IFNULL(td.liquidCultureResult, '')) = 'POSITIVE')"
            ) +
            " OR " + any("TB_CONFIRMED_TREATMENT", "tc") + ")",
        "lastVisit" to "COALESCE(x.lastVisit, 0)",
        // Default list order (BEN_BASIC_CACHE createdDate / regDate are these BENEFICIARY columns).
        "genKey" to "COALESCE((SELECT COALESCE(bt.createdDate, bt.regDate, 0) FROM BENEFICIARY bt WHERE bt.beneficiaryId = x.benId), 0)",
    )

    /** Summary rows for the beneficiary ids returned by [idsSql] (one column named benId). */
    private fun selectFor(idsSql: String) =
        "SELECT benId, " + COLUMNS.keys.joinToString(", ") +
            " FROM (SELECT x.benId AS benId, " + COLUMNS.entries.joinToString(", ") { (name, expr) -> "$expr AS $name" } +
            " FROM (SELECT i.benId, (SELECT MAX(m) FROM (" +
            "SELECT MAX(visitDate) m FROM TB_SCREENING WHERE benId = i.benId" +
            " UNION ALL SELECT MAX(visitDate) FROM TB_DIAGNOSTICS WHERE benId = i.benId" +
            " UNION ALL SELECT MAX(visitDate) FROM TB_SUSPECTED WHERE benId = i.benId)) AS lastVisit" +
            " FROM ($idsSql) i) x" +
            " LEFT JOIN TB_DIAGNOSTICS d ON d.id = (SELECT id FROM TB_DIAGNOSTICS WHERE benId = x.benId ORDER BY id DESC LIMIT 1))"

    private val INSERT_COLUMNS = "$TABLE (beneficiaryId, ${COLUMNS.keys.joinToString(", ")}) "

    private val INSERT_HEAD = "INSERT OR REPLACE INTO $INSERT_COLUMNS"

    // Not INSERT OR REPLACE: the firing statement's conflict policy overrides a trigger's, so
    // Room's UPDATE OR ABORT / @Upsert made it fail for anyone who already had a summary row.
    private fun refresh(benExpr: String) =
        "DELETE FROM $TABLE WHERE beneficiaryId = $benExpr; INSERT INTO $INSERT_COLUMNS" +
            selectFor("SELECT $benExpr AS benId")

    /** Beneficiaries on the HWC list through BENEFICIARY.temperature alone. */
    private const val HIGH_TEMPERATURE_IDS =
        "SELECT beneficiaryId FROM BENEFICIARY WHERE temperature IS NOT NULL AND temperature >= 100.0"

    /** Fills the table for every beneficiary that has a row in a source table or a high temperature. */
    val FILL: String = INSERT_HEAD + selectFor(
        (SOURCE_TABLES.map { "SELECT benId FROM $it" } + HIGH_TEMPERATURE_IDS).joinToString(" UNION ")
    )

    /** Columns of [table] the rules read; an UPDATE touching none of them leaves the summary as is. */
    internal fun columnsRead(table: String): List<String> {
        val cols = if (table == "BENEFICIARY") sortedSetOf("beneficiaryId") else sortedSetOf("benId")
        if (table in setOf("TB_SCREENING", "TB_SUSPECTED", "TB_DIAGNOSTICS")) cols += "visitDate"
        val text = COLUMNS.values.joinToString(" ")
        Regex("\\b([a-z0-9]+)\\.([A-Za-z0-9_]+)").findAll(text).forEach { m ->
            if (ALIASES[m.groupValues[1]] == table) cols += m.groupValues[2]
        }
        return cols.toList()
    }

    private fun triggerName(table: String, op: String) = "trg_tbsum_${table.lowercase()}_$op"

    private val SOURCE_TRIGGERS: List<Pair<String, String>> = SOURCE_TABLES.flatMap { t ->
        val updateOf = columnsRead(t).joinToString(", ") { "`$it`" }
        listOf(
            triggerName(t, "ins") to "AFTER INSERT ON `$t` BEGIN ${refresh("NEW.benId")}; END",
            triggerName(t, "upd") to "AFTER UPDATE OF $updateOf ON `$t` BEGIN ${refresh("NEW.benId")}; END",
            triggerName(t, "upd_old") to "AFTER UPDATE OF `benId` ON `$t` WHEN OLD.benId != NEW.benId BEGIN ${refresh("OLD.benId")}; END",
            triggerName(t, "del") to "AFTER DELETE ON `$t` BEGIN ${refresh("OLD.benId")}; END",
        )
    }

    // BENEFICIARY: the sort key and the temperature rule. Only real changes fire (an upsert
    // rewrites every column), and only for beneficiaries that have a row or now need one.
    private val BENEFICIARY_TRIGGERS: List<Pair<String, String>> = listOf(
        triggerName("BENEFICIARY", "ins") to "AFTER INSERT ON `BENEFICIARY`" +
            " WHEN NEW.temperature IS NOT NULL AND NEW.temperature >= 100.0" +
            " BEGIN ${refresh("NEW.beneficiaryId")}; END",
        triggerName("BENEFICIARY", "upd") to "AFTER UPDATE OF `temperature`, `createdDate`, `regDate` ON `BENEFICIARY`" +
            " WHEN (OLD.temperature IS NOT NEW.temperature OR OLD.createdDate IS NOT NEW.createdDate OR OLD.regDate IS NOT NEW.regDate)" +
            " AND ((NEW.temperature IS NOT NULL AND NEW.temperature >= 100.0)" +
            " OR EXISTS (SELECT 1 FROM $TABLE WHERE beneficiaryId = NEW.beneficiaryId))" +
            " BEGIN ${refresh("NEW.beneficiaryId")}; END",
    )

    val TRIGGERS: List<String> = (SOURCE_TRIGGERS + BENEFICIARY_TRIGGERS).map { (name, body) ->
        "CREATE TRIGGER IF NOT EXISTS $name $body"
    }

    // sqlite_master keeps "CREATE TRIGGER <name> <body>" (IF NOT EXISTS is dropped), so a stored
    // trigger matches the current code exactly when its text equals this.
    private val STORED_SQL: Map<String, String> = (SOURCE_TRIGGERS + BENEFICIARY_TRIGGERS).associate { (name, body) ->
        name to "CREATE TRIGGER $name $body"
    }

    private val TRIGGER_NAMES: List<String> = (SOURCE_TRIGGERS + BENEFICIARY_TRIGGERS).map { it.first }

    /** Drops the triggers so a migration can recreate them with new SQL (CREATE ... IF NOT EXISTS keeps old ones). */
    fun dropTriggers(db: SupportSQLiteDatabase) {
        TRIGGER_NAMES.forEach { db.execSQL("DROP TRIGGER IF EXISTS $it") }
    }

    /**
     * Creates missing triggers and replaces any whose SQL differs from the current code (a device
     * may hold an older version). Runs on every open, so a fresh install gets them too.
     */
    fun createTriggers(db: SupportSQLiteDatabase) {
        val stored = HashMap<String, String?>()
        db.query("SELECT name, sql FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'trg_tbsum_%'").use { cursor ->
            while (cursor.moveToNext()) stored[cursor.getString(0)] = cursor.getString(1)
        }
        STORED_SQL.forEach { (name, sql) ->
            if (stored[name] != sql) {
                db.execSQL("DROP TRIGGER IF EXISTS $name")
                db.execSQL(sql)
            }
        }
        BenSearchSql.createTriggers(db)
    }

    /** Database callback that installs the triggers on open (app and tests). */
    val CALLBACK = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) = createTriggers(db)
    }
}
