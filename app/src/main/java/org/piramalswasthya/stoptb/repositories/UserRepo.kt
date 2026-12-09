package org.piramalswasthya.stoptb.repositories

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.crypt.CryptoUtil
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.SyncDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.MyContextWrapper
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.helpers.TokenExpiryManager
import org.piramalswasthya.stoptb.helpers.TokenRefreshGate
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.TmcAuthUserRequest
import org.piramalswasthya.stoptb.network.TmcRefreshTokenRequest
import org.piramalswasthya.stoptb.network.interceptors.TokenInsertTmcInterceptor
import retrofit2.HttpException
import timber.log.Timber
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject


class UserRepo @Inject constructor(
    benDao: BenDao,
    private val db: InAppDb,
    private val preferenceDao: PreferenceDao,
    private val syncDao: SyncDao,
    private val amritApiService: AmritApiService,
    private val tokenExpiryManager: TokenExpiryManager,
    @ApplicationContext private val appContext: Context,
) {

    private val selectedVillage get() = preferenceDao.getLocationRecord()?.village?.id ?: 0
    /** Records not yet synced, for the home and sign-in badges. */
    val unProcessedRecordCount: Flow<Int> get() = syncDao.getUnsyncedRecordCount(selectedVillage)

    /** Same locale as login/home (prefs); [ApplicationContext] alone stays English on many devices. */
    private fun userMessageContext(): Context =
        MyContextWrapper.updateBaseContextLocale(preferenceDao.getCurrentLanguage().symbol, appContext)
            ?: appContext



    suspend fun authenticateUser(userName: String, password: String): NetworkResponse<User?> {
        return withContext(Dispatchers.IO) {
            try {
                // Keep unsynced rows tied to the same server identity during re-login.
                val expectedUserId = if (preferenceDao.isReauthenticationRequired())
                    preferenceDao.getLoggedInUser()?.userId else null
                val user = withRetry {
                    val authData = getTokenAmrit(userName, password, expectedUserId)
                    setUserRole(
                        authData.userId,
                        password,
                        authData.subCentre,
                        authData.assignedRoleScreenNames
                    )
                }
                return@withContext NetworkResponse.Success(user)
            } catch (se: SocketTimeoutException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_sign_in_timeout)
                )
            } catch (se: HttpException) {
                return@withContext when (se.code()) {
                    401 -> NetworkResponse.Error(
                        message = userMessageContext().getString(R.string.error_sign_in_invalid_u_p)
                    )
                    in 500..599 -> NetworkResponse.Error(
                        message = userMessageContext().getString(R.string.error_login_server_error)
                    )
                    else -> NetworkResponse.Error(
                        message = userMessageContext().getString(R.string.error_login_generic)
                    )
                }
            } catch (ce: ConnectException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_server_refused)
                )
            } catch (ue: UnknownHostException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_unable_to_reach_server)
                )
            }

            catch (io: IOException) {   // SocketException, SSLException, EOFException
                Timber.e(io, "Login network error")
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_unable_to_reach_server)
                )
            }

            catch (ie: Exception) {
                return@withContext NetworkResponse.Error(message = localizedAuthExceptionMessage(ie))
            }
        }
    }

    suspend fun saveToken(userName: String, password: String): NetworkResponse<User?> {
        return withContext(Dispatchers.IO) {
            try {
                val authData = getTokenAmrit(userName, password)
                val user = setUserRole(
                    authData.userId,
                    password,
                    authData.subCentre,
                    authData.assignedRoleScreenNames
                )
                return@withContext NetworkResponse.Success(user)
            } catch (se: SocketTimeoutException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_sign_in_timeout)
                )
            } catch (se: HttpException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_unable_to_reach_server)
                )
            } catch (ce: ConnectException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_server_refused)
                )
            } catch (ue: UnknownHostException) {
                return@withContext NetworkResponse.Error(
                    message = userMessageContext().getString(R.string.error_login_unable_to_reach_server)
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ie: Exception) {
                return@withContext NetworkResponse.Error(message = localizedAuthExceptionMessage(ie))
            }
        }
    }

    private suspend fun setUserRole(
        userId: Int,
        password: String,
        subCentre: String?,
        assignedRoleScreenNames: List<String> = emptyList()
    ): User {
        val response = amritApiService.getUserDetailsById(userId = userId)
        val user = response.data.toUser(password, subCentre).copy(
            assignedRoleScreenNames = assignedRoleScreenNames
        )
        Timber.d("RoleManager: assignedRoleScreenNames=${user.assignedRoleScreenNames}")
        preferenceDao.registerUser(user)
        preferenceDao.saveVillageMasterDefaults(response.data.villageMasterDefaults())
        // Auto-set location if user has exactly one village (common for ASHA workers)
        if (user.villages.size == 1) {
            val locationRecord = LocationRecord(
                country = LocationEntity(1, "India"),
                state = user.state,
                district = user.district,
                block = user.block,
                tu = user.tus.orEmpty().firstOrNull(),
                healthFacility = user.healthFacilities.orEmpty().firstOrNull(),
                village = user.villages.first()
            )
            preferenceDao.saveLocationRecord(locationRecord)
            Timber.d("UserRepo: Auto-set location to village ${user.villages.first().id} (${user.villages.first().name})")
        }
        return user
    }


    private fun offlineLogin(userName: String, password: String): Boolean {
        val loggedInUser = preferenceDao.getLoggedInUser()
        loggedInUser?.let {
            if (it.userName == userName && it.password == password) {
                val amritToken = preferenceDao.getAmritToken()
                TokenInsertTmcInterceptor.setToken(
                    amritToken
                        ?: throw IllegalStateException("User logging offline without pref saved token B!")
                )
                Timber.w("User Logged in!")

                return true
            } else if (it.userName == userName) {
                throw IllegalStateException("Invalid Username/password")
                Timber.w("Invalid Username/password")
                return false
            }
        }
        return false
    }

    private fun encrypt(password: String): String {
        val util = CryptoUtil()
        return util.encrypt(password)
    }

    /**
     * Refreshes the Amrit token. Concurrent callers share one refresh: a caller that waited
     * while another refreshed reuses that token instead of calling the server again.
     */
    suspend fun refreshTokenTmc(userName: String, password: String): Boolean =
        TokenRefreshGate.refreshOnce(currentJwt = { preferenceDao.getJWTAmritToken() }) {
            refreshTokenTmcUnlocked(userName, password)
        }

    /**
     * Same, for a request rejected as expired that was sent with [sentJwt]: if the token has
     * changed since then, it was already refreshed and is reused without calling the server.
     */
    suspend fun refreshTokenTmc(userName: String, password: String, sentJwt: String?): Boolean =
        TokenRefreshGate.refreshOnce(sentJwt = sentJwt, currentJwt = { preferenceDao.getJWTAmritToken() }) {
            refreshTokenTmcUnlocked(userName, password)
        }

    private suspend fun refreshTokenTmcUnlocked(userName: String, password: String): Boolean {
        return withContext(Dispatchers.IO) {
            if (tokenExpiryManager.loginRequired.value) return@withContext false
            try {
                val refreshToken = preferenceDao.getRefreshToken()
                if (refreshToken != null) {
                    val response = amritApiService.getRefreshToken(TmcRefreshTokenRequest(refreshToken))
                    if (response.isSuccessful) {
                        val responseBody = JSONObject(response.body()?.string().orEmpty())
                        // Common-API returns root tokens; older servers wrap them in data.
                        val data = responseBody.optJSONObject("data") ?: responseBody
                        val jwt = data.optString("jwtToken")
                        val refresh = data.optString("refreshToken")
                        if (jwt.isNotBlank() && refresh.isNotBlank()) {
                            TokenInsertTmcInterceptor.setJwt(jwt)
                            preferenceDao.registerJWTAmritToken(jwt)
                            preferenceDao.registerRefreshToken(refresh)
                            data.optString("key").takeIf { it.isNotBlank() }?.let { token ->
                                TokenInsertTmcInterceptor.setToken(token)
                                preferenceDao.registerAmritToken(token)
                            }
                            tokenExpiryManager.onRefreshSuccess()
                            return@withContext true
                        }
                    } else {
                        response.errorBody()?.close()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Token refresh failed")
            }
            val user = preferenceDao.getLoggedInUser()
            if (user == null || user.userName != userName || user.password != password)
                return@withContext false
            try {
                getTokenAmrit(userName, password, expectedUserId = user.userId)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() == 401 || e.code() == 403)
                    tokenExpiryManager.onRefreshFailed()
                false
            } catch (e: Exception) {
                Timber.e(e, "Fresh login after token refresh failed")
                tokenExpiryManager.onRefreshFailed()
                false
            }
        }
    }

    private data class AuthUserData(
        val userId: Int,
        val subCentre: String?,
        val assignedRoleScreenNames: List<String> = emptyList()
    )

    /**
     * Walks `data.previlegeObj[]` (filtered to the Stop TB service) and collects every role's
     * `serviceRoleScreenMappings[].screen.screenName`. Kept as manual org.json parsing to match
     * this method's existing style — no new Moshi/Gson DTO.
     */
    private fun extractAssignedScreenNames(data: JSONObject): List<String> {
        val screenNames = linkedSetOf<String>()
        val privilegeArray = data.optJSONArray("previlegeObj") ?: return emptyList()
        for (i in 0 until privilegeArray.length()) {
            val privilegeEntry = privilegeArray.optJSONObject(i) ?: continue
            val serviceName = privilegeEntry.optString("serviceName").takeIf { it.isNotBlank() }
                ?: privilegeEntry.optJSONObject("m_ServiceMaster")?.optString("serviceName")
            if (serviceName != null && !serviceName.equals("Stop TB", ignoreCase = true)) continue

            val roles = privilegeEntry.optJSONArray("roles") ?: continue
            for (j in 0 until roles.length()) {
                val role = roles.optJSONObject(j) ?: continue
                val mappings = role.optJSONArray("serviceRoleScreenMappings") ?: continue
                for (k in 0 until mappings.length()) {
                    mappings.optJSONObject(k)?.optJSONObject("screen")?.optString("screenName")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { screenNames.add(it) }
                }
            }
        }
        return screenNames.toList()
    }

    private suspend fun getTokenAmrit(
        userName: String, password: String, expectedUserId: Int? = null
    ): AuthUserData {
        return withContext(Dispatchers.IO) {
            val encryptedPassword = encrypt(password)
            val response =
                amritApiService.getJwtToken(
                    json = TmcAuthUserRequest(
                        userName,
                        encryptedPassword
                    )
                )
            if (!response.isSuccessful) throw HttpException(response)
            Timber.d("JWT : $response")
            val responseBody = JSONObject(
                response.body()?.string()
                    ?: throw IllegalStateException("Response success but data missing @ $response")
            )
            val statusCode = responseBody.getInt("statusCode")
            // Keep the server's message: it carries the remaining-attempts / account-locked info.
            if (statusCode == 5002)
                throw IllegalStateException(
                    responseBody.optString("errorMessage").ifBlank { "Login failed" }
                )
            if (statusCode == 401)
                throw IllegalStateException("Invalid username / password")
            val data = responseBody.getJSONObject("data")
            val token = data.getString("key")
            val userId = data.getInt("userID")
            if (expectedUserId != null && userId != expectedUserId)
                throw IllegalStateException("Authenticated user differs from local user")
            val subCentre = data.optJSONObject("facilityData")
                ?.optJSONArray("facilities")
                ?.takeIf { it.length() > 0 }
                ?.optJSONObject(0)
                ?.optString("facilityName")
                ?.takeIf { !it.isNullOrBlank() }
            val assignedRoleScreenNames = extractAssignedScreenNames(data)
            Timber.d("RoleManager: parsed screenNames=$assignedRoleScreenNames")
            val refreshToken = data.getString("refreshToken")
            //  db.clearAllTables()
            TokenInsertTmcInterceptor.setJwt(data.getString("jwtToken"))
            preferenceDao.registerJWTAmritToken(data.getString("jwtToken"))
            preferenceDao.registerRefreshToken(refreshToken)
            tokenExpiryManager.onRefreshSuccess()
            TokenInsertTmcInterceptor.setToken(token)
            preferenceDao.registerAmritToken(token)
            preferenceDao.lastAmritTokenFetchTimestamp = System.currentTimeMillis()
            return@withContext AuthUserData(userId, subCentre, assignedRoleScreenNames)
        }
    }

    private fun localizedAuthExceptionMessage(ie: Exception): String {
        val message = ie.message.orEmpty()
        val remainingAttempts = REMAINING_ATTEMPTS_REGEX.find(message)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (remainingAttempts != null) {
            return if (remainingAttempts == 1)
                userMessageContext().getString(R.string.error_login_last_attempt)
            else
                userMessageContext().getString(R.string.error_login_remaining_attempts, remainingAttempts)
        }
        if (message.contains("locked", ignoreCase = true)) {
            return userMessageContext().getString(R.string.error_login_account_locked)
        }
        return when (ie.message) {
            "Invalid username / password",
            "Invalid username or password",
            "Invalid Username/password" -> userMessageContext().getString(R.string.error_sign_in_invalid_u_p)

            "Login failed" -> userMessageContext().getString(R.string.error_login_failed)
            else -> ie.message?.takeIf { it.isNotBlank() }
                ?: userMessageContext().getString(R.string.error_login_generic)
        }
    }

    suspend fun saveFirebaseToken(userId: Int, token: String, updatedAt: String) {
        withContext(Dispatchers.IO) {
            try {
                val requestBody = mapOf(
                    "userId" to userId,
                    "token" to token,
                    "updatedAt" to updatedAt
                )

                val response = amritApiService.saveFirebaseToken(requestBody)

                if (response.isSuccessful) {
                    Timber.d("Firebase token saved successfully: ${response.body()?.string()}")
                } else {
                    Timber.e("Failed to save Firebase token: ${response.code()} ${response.errorBody()?.string()}")
                }
            } catch (e: Exception) {
                Timber.e(e, "Exception while saving Firebase token")
            }
        }
    }

    private fun isTransient(e: Throwable): Boolean = when (e) {
        is SocketTimeoutException,
        is ConnectException,
        is UnknownHostException,
        is SocketException,
        is javax.net.ssl.SSLException -> true
        is HttpException -> e.code() in setOf(408, 429, 502, 503, 504)
        else -> false
    }

    private suspend fun <T> withRetry(
        attempts: Int = 3,
        initialDelayMs: Long = 500,
        block: suspend () -> T
    ): T {
        var delayMs = initialDelayMs
        repeat(attempts - 1) { attempt ->
            try {
                return block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransient(e)) throw e
                Timber.w(e, "Login attempt ${attempt + 1} failed, retrying in ${delayMs}ms")
            }
            kotlinx.coroutines.delay(delayMs)
            delayMs *= 2
        }
        return block() // last attempt: let the exception propagate
    }

}

private val REMAINING_ATTEMPTS_REGEX = Regex("""Remaining attempts:\s*(\d+)""", RegexOption.IGNORE_CASE)
