package org.piramalswasthya.stoptb.configuration.tb

/**
 * The beneficiary's token number. Pure: no database, JSON or Android access.
 *
 * The token is the "id" of the beneficiary's newest X-ray (XRAY_CHEST) order, read from that order
 * in the changes feed (the beneficiary record may also carry it as "tokenId"). It is stored on
 * BENEFICIARY.tokenId and shown in the TB screening form's patient header.
 */
object TbTokenRules {

    /**
     * A raw "tokenId" value (as JSONObject.opt returns it), or null when the server has not issued
     * one: missing, JSON null, blank, non-numeric or not positive.
     */
    fun parseTokenId(raw: Any?): Long? = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull()
        else -> null
    }?.takeIf { it > 0 }

    /**
     * The token to keep when a server beneficiary record replaces the stored row: the record's own
     * token, else the stored one (it may have come from the X-ray order, which the beneficiary
     * record need not repeat).
     */
    fun mergedTokenId(serverTokenId: Long?, storedTokenId: Long?): Long? = serverTokenId ?: storedTokenId

    /** One diagnosticOrder item of a changes-feed page, reduced to what the token needs. */
    data class FeedOrder(
        val beneficiaryId: Long,
        val orderType: String?,
        /** The order's "id" (the server's order row id), which is the token number. */
        val orderId: Long
    )

    /**
     * Beneficiary id -> token: the "id" of each beneficiary's newest (highest id) X-ray order.
     * Other order types and items without a beneficiary or id are ignored.
     */
    fun latestXrayTokens(orders: List<FeedOrder>): Map<Long, Long> {
        val newest = HashMap<Long, Long>()
        for (order in orders) {
            if (order.beneficiaryId <= 0 || order.orderId <= 0) continue
            if (!order.orderType.equals("XRAY_CHEST", ignoreCase = true)) continue
            val current = newest[order.beneficiaryId]
            if (current == null || order.orderId > current) newest[order.beneficiaryId] = order.orderId
        }
        return newest
    }

    /** What the TB screening form's header shows for the token. */
    sealed class TokenState {
        object Hidden : TokenState()
        object Loading : TokenState()
        data class Ready(val tokenId: Long) : TokenState()
    }

    /**
     * Hidden until the screening is saved. Then the token once it is stored, else a loader while an
     * X-ray referral (whose order brings the token) is waiting for it. Without an X-ray referral -
     * a pregnant beneficiary - no token will come, so nothing is shown.
     */
    fun tokenState(screeningSaved: Boolean, referredForXray: Boolean?, tokenId: Long?): TokenState {
        if (!screeningSaved) return TokenState.Hidden
        val token = tokenId?.takeIf { it > 0 }
        return when {
            token != null -> TokenState.Ready(token)
            referredForXray == true -> TokenState.Loading
            else -> TokenState.Hidden
        }
    }
}
