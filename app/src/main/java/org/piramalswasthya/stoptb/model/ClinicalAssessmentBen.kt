package org.piramalswasthya.stoptb.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A beneficiary on the Clinical Assessment referral list (source 10). The server decides who is
 * eligible and sends the list through the changes feed ([ClinicalAssessment.FEED_TYPE]); the app
 * only stores the ids and shows the usual beneficiary card for each.
 */
@Entity(tableName = "CLINICAL_ASSESSMENT_BEN")
data class ClinicalAssessmentBen(
    // Not "benId": the list query joins BEN_BASIC_CACHE, whose search filters use benId unqualified.
    @PrimaryKey val caBenId: Long
)

object ClinicalAssessment {
    /** Changes-feed type of the Clinical Assessment list: `data` is `{ beneficiaryId }`. */
    const val FEED_TYPE = "clinicalAssessment"
}
