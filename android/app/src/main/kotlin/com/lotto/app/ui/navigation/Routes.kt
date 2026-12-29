package com.lotto.app.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface LottoRoute {
    @Serializable data object FastEntry : LottoRoute
    @Serializable data object BetList : LottoRoute
    @Serializable data object RiskCut : LottoRoute
    @Serializable data object PrizeSummary : LottoRoute
    @Serializable data object MoreHub : LottoRoute
    @Serializable data object RateLimit : LottoRoute
    @Serializable data object SalesSummary : LottoRoute
    @Serializable data object CustomerLedger : LottoRoute
}
