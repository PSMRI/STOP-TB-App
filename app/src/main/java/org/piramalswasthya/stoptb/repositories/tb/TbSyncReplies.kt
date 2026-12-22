package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.helpers.AmritCallResult

/** What the server's reply to one TB push chunk means for that chunk. */
internal sealed interface TbChunkReply {
    /** Body statusCode 200: the chunk is marked synced. */
    object Accepted : TbChunkReply

    /** Login expired: the token was refreshed (or could not be); the chunk goes next cycle. */
    data class LoginExpired(val refreshed: Boolean) : TbChunkReply

    /** Any other body statusCode: the chunk is rejected. */
    data class StatusRejected(val statusCode: Int) : TbChunkReply

    /** HTTP code other than 200: the chunk is rejected. */
    data class HttpRejected(val httpCode: Int) : TbChunkReply

    /** HTTP 200 without a body: nothing is done, as before. */
    object NoBody : TbChunkReply
}

/**
 * Maps a TB push call to [TbChunkReply]. [statusOf] reads the body statusCode and may throw
 * on a bad body; the push loop treats that as a rejected chunk.
 */
internal fun tbChunkReply(result: AmritCallResult, statusOf: (String) -> Int): TbChunkReply = when (result) {
    is AmritCallResult.Success ->
        if (result.httpCode != 200) TbChunkReply.HttpRejected(result.httpCode)
        else statusOf(result.body).let { if (it == 200) TbChunkReply.Accepted else TbChunkReply.StatusRejected(it) }
    is AmritCallResult.EmptyBody ->
        if (result.httpCode == 200) TbChunkReply.NoBody else TbChunkReply.HttpRejected(result.httpCode)
    is AmritCallResult.HttpError -> TbChunkReply.HttpRejected(result.httpCode)
    is AmritCallResult.AuthFailed ->
        TbChunkReply.LoginExpired(refreshed = result.reason == AmritCallResult.AuthFailed.Reason.REFRESHED_NOT_RETRIED)
}

/** What the server's reply to a TB pull means. */
internal sealed interface TbPullReply {
    /** HTTP 200 with a body that is not an expired login. */
    data class Data(val body: String) : TbPullReply

    /** Login expired and the token was refreshed: the pull returns -2 and runs next sync. */
    object TokenRefreshed : TbPullReply

    /** HTTP error, no body, or login expired and not renewed: the pull returns -1. */
    object Failed : TbPullReply
}

internal fun tbPullReply(result: AmritCallResult): TbPullReply = when (result) {
    is AmritCallResult.Success ->
        if (result.httpCode == 200) TbPullReply.Data(result.body) else TbPullReply.Failed
    is AmritCallResult.EmptyBody, is AmritCallResult.HttpError -> TbPullReply.Failed
    is AmritCallResult.AuthFailed ->
        if (result.reason == AmritCallResult.AuthFailed.Reason.REFRESHED_NOT_RETRIED) TbPullReply.TokenRefreshed
        else TbPullReply.Failed
}

/** What a TB pull does with a body statusCode. */
internal enum class TbPullStatus { SAVE, NO_RECORDS, FAILED }

internal fun tbPullStatus(statusCode: Int, errorMessage: String): TbPullStatus = when {
    statusCode == 200 -> TbPullStatus.SAVE
    statusCode == 5000 && errorMessage == "No record found" -> TbPullStatus.NO_RECORDS
    else -> TbPullStatus.FAILED
}
