package com.quantlime.common.json;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.market.dto.response.MarketRankingResponse;
import com.quantlime.price.dto.response.MinuteChartResponse;
import com.quantlime.price.dto.response.PriceSnapshot;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.PointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.QuadrantStocksResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.subscription.event.SubscriptionRenewalDueEvent;
import com.quantlime.support.ApiTestSupport;
import com.quantlime.telegramfeed.dto.TelegramSummaryPayload;
import com.quantlime.videofeed.dto.SummaryPayload;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 애플리케이션 {@link ObjectMapper} 빈으로 DB·Redis에 저장하는 JSON의 형태를 고정한다(2026-12-04,
 * Boot 4 이전 0b 1단계).
 *
 * <p>왕복 테스트는 직렬화와 역직렬화가 함께 바뀌면 포맷이 달라져도 통과한다. 하지만 이 JSON은
 * 배포 전에 쓴 값이 배포 후에도 남는다(outbox·요약 payload는 DB에 영구 보관, 캐시는 TTL 동안).
 * 그래서 두 방향을 따로 고정한다.
 * <ul>
 *   <li>쓰기: 지금 쓰는 JSON이 아래 골든과 같다. 필드 순서는 보지 않고 이름·값·null 포함 여부를
 *       본다(STRICT).</li>
 *   <li>읽기: 이전 버전이 저장한 골든 JSON을 지금 코드가 같은 값으로 읽는다.</li>
 * </ul>
 * 이 테스트가 깨지면 골든을 고치기 전에, 운영에 남은 옛 포맷 데이터를 새 코드가 읽을 수 있는지부터
 * 확인할 것. 골든은 Boot 3.5.16 + Jackson 2에서 실제로 만들어진 출력이다.
 */
@Tag("integration")
class StoredJsonContractTest extends ApiTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    // ----- DB: outbox payload (OutboxEventAppender 쓰기 → OutboxMessageRouter 읽기) -----

    @Test
    @DisplayName("[outbox 구독 갱신 payload의 JSON 형태가 고정돼 있고, 저장된 골든을 같은 값으로 읽는다]")
    void outboxSubscriptionRenewalDuePayload() throws Exception {
        // given
        SubscriptionRenewalDueEvent sample = new SubscriptionRenewalDueEvent(3L, LocalDate.of(2026, 10, 31));
        String golden = """
            {"subscriptionId":3,"billingDate":"2026-10-31"}""";

        // when & then
        assertWritesAndReads(sample, golden, SubscriptionRenewalDueEvent.class);
    }

    // ----- DB: 요약 payload (Summary/TelegramDigest.payload, Map으로 쓰고 레코드로 읽음) -----

    @Test
    @DisplayName("[저장된 영상 요약 payload(종목 언급 포함)를 읽고, 모르는 필드는 무시한다]")
    void readsStoredVideoSummaryPayload() throws Exception {
        // given - SummaryAppender.toPayloadJson이 쓰는 형태 그대로
        String stored = """
            {"summary":"요약","key_points":["포인트1","포인트2"],"macro_points":["금리"],\
            "mentioned_tickers":[{"ticker_code":"005930","ticker_name":"삼성전자","stance":"BULLISH",\
            "confidence":0.8}],"caveat":null}""";

        // when
        SummaryPayload actual = objectMapper.readValue(stored, SummaryPayload.class);

        // then
        assertThat(actual).isEqualTo(new SummaryPayload("요약", List.of("포인트1", "포인트2"), List.of("금리"), null));
    }

    @Test
    @DisplayName("[macro_points가 없던 시기의 영상 요약 payload도 읽는다(빈 값은 null)]")
    void readsLegacyVideoSummaryPayloadWithoutMacroPoints() throws Exception {
        // given
        String stored = """
            {"summary":"요약","key_points":["포인트1"],"mentioned_tickers":[],"caveat":"주의"}""";

        // when
        SummaryPayload actual = objectMapper.readValue(stored, SummaryPayload.class);

        // then
        assertThat(actual).isEqualTo(new SummaryPayload("요약", List.of("포인트1"), null, "주의"));
    }

    @Test
    @DisplayName("[저장된 텔레그램 다이제스트 payload를 읽고, 모르는 필드는 무시한다]")
    void readsStoredTelegramDigestPayload() throws Exception {
        // given - TelegramDigestAppender.toPayloadJson이 쓰는 형태 그대로
        String stored = """
            {"summary":"다이제스트","key_points":["포인트"],"macro_points":[],\
            "mentioned_tickers":[{"ticker_code":"AAPL","ticker_name":"애플","stance":"NEUTRAL",\
            "confidence":0.5}],"caveat":null}""";

        // when
        TelegramSummaryPayload actual = objectMapper.readValue(stored, TelegramSummaryPayload.class);

        // then
        assertThat(actual)
            .isEqualTo(new TelegramSummaryPayload("다이제스트", List.of("포인트"), List.of(), null));
    }

    // ----- Redis 캐시 (PriceCacheStore, MinuteChartCacheStore, MarketRankingCache, ScoreRankingCacheStore) -----

    @Test
    @DisplayName("[시세 스냅샷 캐시의 JSON 형태가 고정돼 있다(null 등락률 포함)]")
    void priceSnapshotCache() throws Exception {
        assertWritesAndReads(
            new PriceSnapshot("005930", 71200.0, -1.25, "2026-09-30T15:30:00"),
            """
            {"stockCode":"005930","currentPrice":71200.0,"changeRate":-1.25,"timestamp":"2026-09-30T15:30:00"}""",
            PriceSnapshot.class);
        assertWritesAndReads(
            new PriceSnapshot("AAPL", 227.5, null, "2026-09-30T05:00:00"),
            """
            {"stockCode":"AAPL","currentPrice":227.5,"changeRate":null,"timestamp":"2026-09-30T05:00:00"}""",
            PriceSnapshot.class);
    }

    @Test
    @DisplayName("[분봉 차트 캐시의 JSON 형태가 고정돼 있다]")
    void minuteChartCache() throws Exception {
        assertWritesAndReads(
            new MinuteChartResponse(
                List.of(new MinuteChartResponse.Candle(1790748000L, 71000.0, 71300.0, 70900.0, 71200.0, 12345.0)),
                "1790747940"),
            """
            {"candles":[{"time":1790748000,"open":71000.0,"high":71300.0,"low":70900.0,"close":71200.0,\
            "volume":12345.0}],"nextBefore":"1790747940"}""",
            MinuteChartResponse.class);
    }

    @Test
    @DisplayName("[시장 랭킹 캐시의 JSON 형태가 고정돼 있다]")
    void marketRankingCache() throws Exception {
        List<MarketRankingResponse> sample = List.of(new MarketRankingResponse(
            "005930", "삼성전자", null, 71200.0, 3.5, "KRW", 1.2e7, 8.5e11, null, true, 72.5, 0.91, "BUY"));
        String golden = """
            [{"stockCode":"005930","stockName":"삼성전자","sector":null,"currentPrice":71200.0,"changeRate":3.5,\
            "currency":"KRW","tradingVolume":1.2E7,"tradingAmount":8.5E11,"logoUrl":null,"detailAvailable":true,\
            "compositeScore":72.5,"compositePercentile":0.91,"grade":"BUY"}]""";

        assertWritesAndReads(sample, golden, new TypeReference<List<MarketRankingResponse>>() { });
    }

    @Test
    @DisplayName("[스코어 랭킹 캐시의 JSON 형태가 고정돼 있다(scoreDate는 yyyy-MM-dd)]")
    void scoreRankingCache() throws Exception {
        List<ScoreRankingResponse> sample = List.of(new ScoreRankingResponse(
            "005930", "삼성전자", "반도체", LocalDate.of(2026, 9, 30), 61.0, 48.5, 55.0, 0.8, 0.4, 0.7,
            "BUY", "추세 연장·과열", false, null, false, 1.5e12, -2.5, 15));
        String golden = """
            [{"stockCode":"005930","stockName":"삼성전자","sector":"반도체","scoreDate":"2026-09-30",\
            "trendScore":61.0,"meanReversionScore":48.5,"compositeScore":55.0,"trendPercentile":0.8,\
            "meanReversionPercentile":0.4,"compositePercentile":0.7,"grade":"BUY","quadrant":"추세 연장·과열","insufficientData":false,\
            "logoUrl":null,"overseas":false,"avgTradingValue":1.5E12,"scoreChange":-2.5,"shortHistoryDays":15}]""";

        assertWritesAndReads(sample, golden, new TypeReference<List<ScoreRankingResponse>>() { });
    }

    @Test
    @DisplayName("[신호 지도 캐시의 JSON 형태가 고정돼 있다(종목은 [코드, 이름, 추세추종, 평균회귀] 배열)]")
    void scoreMapCache() throws Exception {
        ScoreMapResponse sample = new ScoreMapResponse(
            LocalDate.of(2026, 11, 27), null,
            List.of(new QuadrantStocksResponse("상승추세 눌림목", 1, null,
                List.of(new PointResponse("005380", "현대차", 68.1, 53.6)))));
        String golden = """
            {"scoreDate":"2026-11-27","previousScoreDate":null,"quadrants":[{"quadrant":"상승추세 눌림목",\
            "count":1,"change":null,"points":[["005380","현대차",68.1,53.6]]}]}""";

        assertWritesAndReads(sample, golden, ScoreMapResponse.class);
    }

    private <T> void assertWritesAndReads(T sample, String golden, Class<T> type) throws Exception {
        JSONAssert.assertEquals(golden, objectMapper.writeValueAsString(sample), JSONCompareMode.STRICT);
        assertThat(objectMapper.readValue(golden, type)).isEqualTo(sample);
    }

    private <T> void assertWritesAndReads(T sample, String golden, TypeReference<T> type) throws Exception {
        JSONAssert.assertEquals(golden, objectMapper.writeValueAsString(sample), JSONCompareMode.STRICT);
        assertThat(objectMapper.readValue(golden, type)).isEqualTo(sample);
    }
}
