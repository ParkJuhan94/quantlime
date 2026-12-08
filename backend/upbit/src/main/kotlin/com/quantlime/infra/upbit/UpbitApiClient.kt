package com.quantlime.infra.upbit

import com.quantlime.common.util.ExternalApiInvoker
import com.quantlime.infra.upbit.dto.UpbitCandle
import com.quantlime.infra.upbit.dto.UpbitMinuteCandle
import com.quantlime.infra.upbit.dto.UpbitTicker
import com.quantlime.infra.upbit.exception.UpbitApiErrorCode
import io.github.resilience4j.bulkhead.annotation.Bulkhead
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import io.github.resilience4j.retry.annotation.Retry
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/**
 * Upbit 공개 시세 API(인증 불필요). 토스증권 Open API가 암호화폐를 다루지
 * 않아 비트코인 위젯만을 위해 별도 연동한다. 진입점마다 `@CircuitBreaker`/
 * `@Bulkhead`("upbit" 인스턴스) 적용(2026-08-17) - 호출측(MarketIndexCache/
 * BitcoinChartCache)이 이전 캐시값으로 stale-serve한다.
 *
 * 반환 타입이 non-null인 이유: 본문이 비어 `body()`가 null이면 [ExternalApiInvoker.call]이
 * `ExternalApiException`(UPBIT_00x)으로 바꿔 던지므로 호출측은 null이 아니라 예외를 받는다.
 * 그래서 람다 안에서만 nullable(`?.asList()`)이고 메서드 밖으로는 null이 나가지 않는다.
 * 타입 인자(`call<List<UpbitTicker>>`)를 명시하는 것도 같은 이유다 - 생략하면 Kotlin이 `T`를 람다 반환 타입
 * `List<UpbitTicker>?`로 추론해 반환 타입이 맞지 않는다("null이면 던진다"는 Java 쪽 계약은 Kotlin이 모른다).
 * 명시하면 `Supplier<T>`의 반환이 플랫폼 타입이라 람다가 null을 돌려줘도 컴파일되고, null 검사는 `call`이 한다.
 *
 * Java에서 Kotlin으로 전환(2026-12) - 동작은 동일하다. 클래스와 메서드의 open 처리는
 * kotlin-spring(allopen)이 맡는다. 없으면 final 클래스라 Resilience4j AOP 프록시(CGLIB 하위 클래스)를 만들지 못한다.
 * 클래스에만 `open`을 붙이고 메서드를 final로 두면 더 나쁘다 - 기동은 되지만 프록시가 메서드를 가로채지 못해
 * 프록시 인스턴스의 빈 필드(`upbitRestClient`)를 읽고 NPE가 나며, 그 NPE가 위 `call`에서 UPBIT_000으로 감싸져
 * 요청이 한 건도 안 나간 채 평범한 Upbit 장애처럼 보인다(2026-12 전환 때 `ExternalClientRetryAopTest`로 재현).
 */
@Component
class UpbitApiClient(
    private val upbitRestClient: RestClient,
) {

    @Retry(name = "upbit")
    @CircuitBreaker(name = "upbit")
    @Bulkhead(name = "upbit")
    fun getTicker(market: String): List<UpbitTicker> =
        ExternalApiInvoker.call<List<UpbitTicker>>(UpbitApiErrorCode.TICKER_INQUIRY_FAILED) {
            upbitRestClient.get()
                .uri { uriBuilder ->
                    uriBuilder
                        .path("/v1/ticker")
                        .queryParam("markets", market)
                        .build()
                }
                .retrieve()
                .body(Array<UpbitTicker>::class.java)
                ?.asList()
        }

    // 홈 카드의 "최근 24시간" 비트코인 차트용 - 30분봉 48개 = 24시간.
    @Retry(name = "upbit")
    @CircuitBreaker(name = "upbit")
    @Bulkhead(name = "upbit")
    fun getMinuteCandles(market: String, unitMinutes: Int, count: Int): List<UpbitMinuteCandle> =
        ExternalApiInvoker.call<List<UpbitMinuteCandle>>(UpbitApiErrorCode.CANDLE_INQUIRY_FAILED) {
            upbitRestClient.get()
                .uri { uriBuilder ->
                    uriBuilder
                        .path("/v1/candles/minutes/{unit}")
                        .queryParam("market", market)
                        .queryParam("count", count)
                        .build(unitMinutes)
                }
                .retrieve()
                .body(Array<UpbitMinuteCandle>::class.java)
                ?.asList()
        }

    /**
     * 비트코인 상세 차트용 OHLCV 캔들 - `candlePath`는 `minutes/5`, `days`, `weeks`,
     * `months` 중 하나(호출측이 고정 목록에서 고른다). 최신순(내림차순)으로 최대 200개가 내려오고,
     * `to`(UTC `Z` 표기)를 주면 그 시각 직전부터 과거 방향으로 조회한다.
     */
    @Retry(name = "upbit")
    @CircuitBreaker(name = "upbit")
    @Bulkhead(name = "upbit")
    fun getCandles(market: String, candlePath: String, count: Int, to: String?): List<UpbitCandle> =
        ExternalApiInvoker.call<List<UpbitCandle>>(UpbitApiErrorCode.CANDLE_INQUIRY_FAILED) {
            upbitRestClient.get()
                .uri { uriBuilder ->
                    uriBuilder
                        .path("/v1/candles/$candlePath")
                        .queryParam("market", market)
                        .queryParam("count", count)
                    if (to != null) {
                        uriBuilder.queryParam("to", to)
                    }
                    uriBuilder.build()
                }
                .retrieve()
                .body(Array<UpbitCandle>::class.java)
                ?.asList()
        }
}
