package com.tradedash.domain.valueobject

enum class BrokerType { IBKR, TRADING_212 }

enum class Side { BUY, SELL }

enum class AssetClass { STOCK, ETF, OPTION, FUTURE, FOREX, CRYPTO, BOND, OTHER }

enum class PositionDirection {
    LONG, SHORT;

    companion object {
        /** The direction a fresh position takes when opened by an execution on [side]. */
        fun openedBy(side: Side): PositionDirection = if (side == Side.BUY) LONG else SHORT
    }
}

enum class TradeOutcome { WIN, LOSS, BREAKEVEN }
