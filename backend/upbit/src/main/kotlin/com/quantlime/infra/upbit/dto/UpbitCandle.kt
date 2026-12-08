package com.quantlime.infra.upbit.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/** GET /v1/candles/{minutes/{unit}|days|weeks|months} 응답 원소 하나(OHLCV 전체). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class UpbitCandle(
    @JsonProperty("candle_date_time_utc") val candleDateTimeUtc: String,
    @JsonProperty("opening_price") val openingPrice: Double,
    @JsonProperty("high_price") val highPrice: Double,
    @JsonProperty("low_price") val lowPrice: Double,
    @JsonProperty("trade_price") val tradePrice: Double,
    @JsonProperty("candle_acc_trade_volume") val candleAccTradeVolume: Double,
)
