package org.piramalswasthya.stoptb.repositories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.piramalswasthya.stoptb.database.room.NcdReferalDao
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.ReferalCache
import org.piramalswasthya.stoptb.model.ReferralRequest
import org.piramalswasthya.stoptb.network.AmritApiService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class NcdReferalRepo@Inject constructor(
    private val referalDao: NcdReferalDao,
    private val preferenceDao: PreferenceDao,
    private val userRepo: UserRepo,
    private val tmcNetworkApiService: AmritApiService
)  {
    suspend fun getReferedNCD(benId: Long): ReferalCache? {
        return withContext(Dispatchers.IO) {
            referalDao.getReferalFromBenId(benId)
        }
    }

    fun Long.toApiDateFormat(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ENGLISH)
        return sdf.format(Date(this))
    }
    suspend fun pushAndUpdateNCDReferRecord() {
        val unProcessedList = referalDao.getAllUnprocessedReferals()
        if (unProcessedList.isEmpty()) return

        for (ncdRefer in unProcessedList) {
            val dto = ncdRefer.toDTO()

            val request = ReferralRequest(
                refer = dto,
                )


            val response = tmcNetworkApiService.postRefer(request)

            response?.body()?.string()?.let { body ->
                val jsonBody = JSONObject(body)
                val isSuccess = jsonBody.getString("status") == "Success"

                if (isSuccess) {
                    updateSyncStatusRefer(ncdRefer)
                }
                }
            }
        }

    private suspend fun updateSyncStatusRefer(refer: ReferalCache) {
        refer.syncState = SyncState.SYNCED
        referalDao.upsert(refer)
    }
    suspend fun saveReferedNCD(referCache: ReferalCache) {
        withContext(Dispatchers.IO) {
            referalDao.upsert(referCache)
        }
    }
}