package com.quantlime.infra.upbit

import com.quantlime.common.exception.ExternalApiException
import com.quantlime.infra.upbit.dto.UpbitCandle
import com.quantlime.infra.upbit.dto.UpbitMinuteCandle
import com.quantlime.infra.upbit.dto.UpbitTicker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.hamcrest.Matchers.startsWith
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient

private const val BASE_URL = "https://upbit.test"

/**
 * Java(JUnit 5 + AssertJ)에서 Kotest로 옮긴 테스트(2026-12) - 케이스 4개와 이름은 그대로다. getCandles 케이스 2개는 이관 뒤 추가했다(Java 시절부터 없던 공백).
 * 필드별 단언은 data class `equals`를 쓰는 리스트 비교 하나로 합쳤다(크기·필드 값을 함께 검증).
 */
@Tags("unit")
class UpbitApiClientTest : FunSpec({

    lateinit var mockServer: MockRestServiceServer
    lateinit var client: UpbitApiClient

    beforeTest {
        val builder = RestClient.builder().baseUrl(BASE_URL)
        mockServer = MockRestServiceServer.bindTo(builder).build()
        client = UpbitApiClient(builder.build())
    }

    test("[티커 조회는 markets 쿼리로 호출하고 snake_case 응답을 매핑하며 모르는 필드는 무시한다]") {
        // given
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/ticker")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(queryParam("markets", "KRW-BTC"))
            .andRespond(
                withSuccess(
                    """[{"market":"KRW-BTC","trade_price":95000000,"signed_change_rate":0.0123,"acc_trade_volume":1.5}]""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        // when
        val tickers = client.getTicker("KRW-BTC")

        // then
        tickers shouldBe listOf(UpbitTicker(market = "KRW-BTC", tradePrice = 95_000_000L, signedChangeRate = 0.0123))
        mockServer.verify()
    }

    test("[분봉 조회는 unit을 경로에, market/count를 쿼리에 실어 호출한다]") {
        // given
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/candles/minutes/30")))
            .andExpect(queryParam("market", "KRW-BTC"))
            .andExpect(queryParam("count", "48"))
            .andRespond(
                withSuccess(
                    """[{"candle_date_time_kst":"2026-09-30T12:00:00","trade_price":95000000.5,"opening_price":1}]""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        // when
        val candles = client.getMinuteCandles("KRW-BTC", 30, 48)

        // then
        candles shouldBe listOf(UpbitMinuteCandle(candleDateTimeKst = "2026-09-30T12:00:00", tradePrice = 95_000_000.5))
        mockServer.verify()
    }

    test("[캔들 조회는 candlePath를 경로에 붙이고 to가 있으면 쿼리에 실어 OHLCV를 매핑한다]") {
        // given
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/candles/days")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(queryParam("market", "KRW-BTC"))
            .andExpect(queryParam("count", "200"))
            .andExpect(queryParam("to", "2026-09-30T00:00:00Z"))
            .andRespond(
                withSuccess(
                    """[{"candle_date_time_utc":"2026-09-29T00:00:00","opening_price":94000000.0,"high_price":96000000.0,""" +
                        """"low_price":93500000.0,"trade_price":95000000.0,"candle_acc_trade_volume":1234.5,"unit":1}]""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        // when
        val candles = client.getCandles("KRW-BTC", "days", 200, "2026-09-30T00:00:00Z")

        // then
        candles shouldBe listOf(
            UpbitCandle(
                candleDateTimeUtc = "2026-09-29T00:00:00",
                openingPrice = 94_000_000.0,
                highPrice = 96_000_000.0,
                lowPrice = 93_500_000.0,
                tradePrice = 95_000_000.0,
                candleAccTradeVolume = 1234.5,
            ),
        )
        mockServer.verify()
    }

    test("[캔들 조회에서 to가 null이면 to 쿼리를 붙이지 않는다(가장 최근부터)]") {
        // given - requestTo 전체 일치로 to 파라미터가 없음을 확인한다
        mockServer.expect(requestTo("$BASE_URL/v1/candles/minutes/1?market=KRW-BTC&count=200"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON))

        // when
        val candles = client.getCandles("KRW-BTC", "minutes/1", 200, null)

        // then
        candles shouldBe emptyList()
        mockServer.verify()
    }

    test("[서버 오류는 도메인 에러코드(UPBIT_000)의 ExternalApiException으로 감싼다]") {
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/ticker"))).andRespond(withServerError())

        shouldThrow<ExternalApiException> { client.getTicker("KRW-BTC") }.code shouldBe "UPBIT_000"
    }

    test("[빈 본문(null)이면 캔들 조회 에러코드(UPBIT_001)로 실패한다]") {
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/candles/minutes/30"))).andRespond(withSuccess())

        shouldThrow<ExternalApiException> { client.getMinuteCandles("KRW-BTC", 30, 48) }.code shouldBe "UPBIT_001"
    }
})
