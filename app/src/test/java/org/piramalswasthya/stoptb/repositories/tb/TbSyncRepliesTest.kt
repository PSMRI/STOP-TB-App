package org.piramalswasthya.stoptb.repositories.tb

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.helpers.AmritCallResult
import org.piramalswasthya.stoptb.helpers.AmritCallResult.AuthFailed.Reason

class TbSyncRepliesTest {

    /** Reads the statusCode the way the push does, from a fake "statusCode=N" body. */
    private val statusOf: (String) -> Int = { it.removePrefix("statusCode=").toInt() }

    // --- push ---

    @Test
    fun `push body statusCode 200 is accepted`() {
        assertThat(tbChunkReply(AmritCallResult.Success(200, 200, "statusCode=200"), statusOf))
            .isEqualTo(TbChunkReply.Accepted)
    }

    @Test
    fun `push other body statusCode is rejected with that code`() {
        assertThat(tbChunkReply(AmritCallResult.Success(200, 5000, "statusCode=5000"), statusOf))
            .isEqualTo(TbChunkReply.StatusRejected(5000))
    }

    @Test
    fun `push uses the statusCode the push reads, not the helper's`() {
        // The push reads it with JSONObject.getInt, as before.
        assertThat(tbChunkReply(AmritCallResult.Success(200, 0, "statusCode=200"), statusOf))
            .isEqualTo(TbChunkReply.Accepted)
    }

    @Test(expected = NumberFormatException::class)
    fun `push body the push cannot read is thrown to the loop`() {
        // The loop's catch rejects the chunk, as before.
        tbChunkReply(AmritCallResult.Success(200, 0, "not json"), statusOf)
    }

    @Test
    fun `push http error is rejected with the http code`() {
        assertThat(tbChunkReply(AmritCallResult.HttpError(401), statusOf)).isEqualTo(TbChunkReply.HttpRejected(401))
        assertThat(tbChunkReply(AmritCallResult.HttpError(500), statusOf)).isEqualTo(TbChunkReply.HttpRejected(500))
    }

    @Test
    fun `push 2xx other than 200 is rejected as an http error`() {
        assertThat(tbChunkReply(AmritCallResult.EmptyBody(204), statusOf)).isEqualTo(TbChunkReply.HttpRejected(204))
        assertThat(tbChunkReply(AmritCallResult.Success(201, 200, "statusCode=200"), statusOf))
            .isEqualTo(TbChunkReply.HttpRejected(201))
    }

    @Test
    fun `push 200 without a body does nothing`() {
        assertThat(tbChunkReply(AmritCallResult.EmptyBody(200), statusOf)).isEqualTo(TbChunkReply.NoBody)
    }

    @Test
    fun `push expired login says whether the token was refreshed`() {
        assertThat(tbChunkReply(AmritCallResult.AuthFailed(Reason.REFRESHED_NOT_RETRIED), statusOf))
            .isEqualTo(TbChunkReply.LoginExpired(refreshed = true))
        assertThat(tbChunkReply(AmritCallResult.AuthFailed(Reason.REFRESH_FAILED), statusOf))
            .isEqualTo(TbChunkReply.LoginExpired(refreshed = false))
        assertThat(tbChunkReply(AmritCallResult.AuthFailed(Reason.NO_LOGGED_IN_USER), statusOf))
            .isEqualTo(TbChunkReply.LoginExpired(refreshed = false))
    }

    // --- pull ---

    @Test
    fun `pull 200 with a body returns the body`() {
        assertThat(tbPullReply(AmritCallResult.Success(200, 200, "body"))).isEqualTo(TbPullReply.Data("body"))
    }

    @Test
    fun `pull refreshed token returns TokenRefreshed (-2)`() {
        assertThat(tbPullReply(AmritCallResult.AuthFailed(Reason.REFRESHED_NOT_RETRIED)))
            .isEqualTo(TbPullReply.TokenRefreshed)
    }

    @Test
    fun `pull failed refresh, http error or no body fails (-1)`() {
        assertThat(tbPullReply(AmritCallResult.AuthFailed(Reason.REFRESH_FAILED))).isEqualTo(TbPullReply.Failed)
        assertThat(tbPullReply(AmritCallResult.AuthFailed(Reason.NO_LOGGED_IN_USER))).isEqualTo(TbPullReply.Failed)
        assertThat(tbPullReply(AmritCallResult.HttpError(401))).isEqualTo(TbPullReply.Failed)
        assertThat(tbPullReply(AmritCallResult.HttpError(500))).isEqualTo(TbPullReply.Failed)
        assertThat(tbPullReply(AmritCallResult.EmptyBody(200))).isEqualTo(TbPullReply.Failed)
        assertThat(tbPullReply(AmritCallResult.EmptyBody(204))).isEqualTo(TbPullReply.Failed)
    }

    @Test
    fun `pull statusCode 200 saves`() {
        assertThat(tbPullStatus(200, "")).isEqualTo(TbPullStatus.SAVE)
    }

    @Test
    fun `pull 5000 No record found returns no records (0)`() {
        assertThat(tbPullStatus(5000, "No record found")).isEqualTo(TbPullStatus.NO_RECORDS)
    }

    @Test
    fun `pull other 5000 and other statusCodes fail (-1)`() {
        assertThat(tbPullStatus(5000, "Something else")).isEqualTo(TbPullStatus.FAILED)
        assertThat(tbPullStatus(401, "")).isEqualTo(TbPullStatus.FAILED)
        assertThat(tbPullStatus(0, "")).isEqualTo(TbPullStatus.FAILED)
    }
}
