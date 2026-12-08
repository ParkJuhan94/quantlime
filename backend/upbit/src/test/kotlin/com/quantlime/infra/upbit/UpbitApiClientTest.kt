package com.quantlime.infra.upbit

import com.quantlime.common.exception.ExternalApiException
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
 * Java(JUnit 5 + AssertJ)에서 Kotest로 옮긴 테스트(2026-12) - 케이스 4개와 이름은 그대로다.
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

    test("[서버 오류는 도메인 에러코드(UPBIT_000)의 ExternalApiException으로 감싼다]") {
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/ticker"))).andRespond(withServerError())

        shouldThrow<ExternalApiException> { client.getTicker("KRW-BTC") }.code shouldBe "UPBIT_000"
    }

    test("[빈 본문(null)이면 캔들 조회 에러코드(UPBIT_001)로 실패한다]") {
        mockServer.expect(requestTo(startsWith("$BASE_URL/v1/candles/minutes/30"))).andRespond(withSuccess())

        shouldThrow<ExternalApiException> { client.getMinuteCandles("KRW-BTC", 30, 48) }.code shouldBe "UPBIT_001"
    }
})
