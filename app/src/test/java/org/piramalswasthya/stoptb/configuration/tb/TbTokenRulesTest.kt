package org.piramalswasthya.stoptb.configuration.tb

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.configuration.tb.TbTokenRules.FeedOrder
import org.piramalswasthya.stoptb.configuration.tb.TbTokenRules.TokenState

class TbTokenRulesTest {

    // ── parseTokenId: the raw jsonObject.opt("tokenId") ──────────────────────

    @Test
    fun numberOrNumericStringIsTheToken() {
        assertThat(TbTokenRules.parseTokenId(1967)).isEqualTo(1967L)
        assertThat(TbTokenRules.parseTokenId(1967L)).isEqualTo(1967L)
        assertThat(TbTokenRules.parseTokenId("1967")).isEqualTo(1967L)
        assertThat(TbTokenRules.parseTokenId(" 1967 ")).isEqualTo(1967L)
    }

    @Test
    fun missingJsonNullZeroNegativeBlankOrTextIsNoToken() {
        assertThat(TbTokenRules.parseTokenId(null)).isNull()
        // JSONObject.NULL is neither a Number nor a String.
        assertThat(TbTokenRules.parseTokenId(Any())).isNull()
        assertThat(TbTokenRules.parseTokenId(0)).isNull()
        assertThat(TbTokenRules.parseTokenId(-5)).isNull()
        assertThat(TbTokenRules.parseTokenId("")).isNull()
        assertThat(TbTokenRules.parseTokenId("null")).isNull()
        assertThat(TbTokenRules.parseTokenId("abc")).isNull()
    }

    // ── latestXrayTokens: one changes-feed page of diagnosticOrder items ─────

    @Test
    fun xrayOrderIdIsTheTokenOfItsBeneficiary() {
        // The feed block: {"id":2039,"beneficiaryId":892810719880,..."-XRAY_CHEST"}
        val tokens = TbTokenRules.latestXrayTokens(
            listOf(FeedOrder(892810719880L, "XRAY_CHEST", 2039L))
        )
        assertThat(tokens).containsExactly(892810719880L, 2039L)
    }

    @Test
    fun newestXrayOrderWinsWhateverThePageOrder() {
        val tokens = TbTokenRules.latestXrayTokens(
            listOf(
                FeedOrder(1L, "XRAY_CHEST", 2050L),
                FeedOrder(1L, "XRAY_CHEST", 1967L)
            )
        )
        assertThat(tokens).containsExactly(1L, 2050L)
    }

    @Test
    fun trueNatAndRifOrdersAreIgnored() {
        val tokens = TbTokenRules.latestXrayTokens(
            listOf(
                FeedOrder(1L, "MTB", 1968L),
                FeedOrder(1L, "MDR_RIF", 1970L),
                FeedOrder(1L, "xray_chest", 1967L),
                FeedOrder(2L, "MTB", 1971L)
            )
        )
        assertThat(tokens).containsExactly(1L, 1967L)
    }

    @Test
    fun itemsWithoutBeneficiaryOrIdAreSkipped() {
        val tokens = TbTokenRules.latestXrayTokens(
            listOf(
                FeedOrder(1L, "XRAY_CHEST", 0L),
                FeedOrder(0L, "XRAY_CHEST", 1990L),
                FeedOrder(-3L, "XRAY_CHEST", 1991L),
                FeedOrder(2L, null, 1992L)
            )
        )
        assertThat(tokens).isEmpty()
    }

    // ── mergedTokenId: a pulled beneficiary record replacing the stored row ──

    @Test
    fun serverRecordWithoutTokenKeepsTheStoredToken() {
        assertThat(TbTokenRules.mergedTokenId(null, 1967L)).isEqualTo(1967L)
    }

    @Test
    fun serverRecordTokenReplacesTheStoredToken() {
        assertThat(TbTokenRules.mergedTokenId(2050L, 1967L)).isEqualTo(2050L)
        assertThat(TbTokenRules.mergedTokenId(null, null)).isNull()
    }

    // ── tokenState: the form header ──────────────────────────────────────────

    @Test
    fun unsavedScreeningShowsNothing() {
        assertThat(TbTokenRules.tokenState(false, true, null)).isEqualTo(TokenState.Hidden)
        assertThat(TbTokenRules.tokenState(false, true, 1967L)).isEqualTo(TokenState.Hidden)
    }

    @Test
    fun savedXrayReferralWaitsForTheToken() {
        assertThat(TbTokenRules.tokenState(true, true, null)).isEqualTo(TokenState.Loading)
        assertThat(TbTokenRules.tokenState(true, true, 0L)).isEqualTo(TokenState.Loading)
    }

    @Test
    fun storedTokenIsShown() {
        assertThat(TbTokenRules.tokenState(true, true, 1967L)).isEqualTo(TokenState.Ready(1967L))
        // A token already stored is shown even without the referral flag.
        assertThat(TbTokenRules.tokenState(true, null, 1967L)).isEqualTo(TokenState.Ready(1967L))
    }

    @Test
    fun noXrayReferralNeverSpins() {
        // Pregnant: TrueNat only, no X-ray order, so no token will come.
        assertThat(TbTokenRules.tokenState(true, false, null)).isEqualTo(TokenState.Hidden)
        assertThat(TbTokenRules.tokenState(true, null, null)).isEqualTo(TokenState.Hidden)
    }
}
