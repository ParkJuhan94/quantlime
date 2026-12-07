package com.quantlime.event.market;

import com.quantlime.event.observability.KafkaDltNotifier;
import com.quantlime.event.retry.RetryBackoff;
import com.quantlime.market.service.MarketDataRefreshService;
import com.quantlime.market.service.MarketDataRefreshService.FanOutResult;
import com.quantlime.market.service.PriceRefreshBatchGate;
import com.quantlime.score.domain.PeerGroup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.stereotype.Component;

/**
 * {@code price.refresh.requested} 토픽을 소비해 종목 하나의 가격+스코어
 * 갱신을 처리한다(2026-09-24, 카프카 다도메인 확장 Phase 1). videofeed와
 * 동일한 패턴(non-blocking retry, attempts=4, 30s→90s→270s 백오프) -
 * quant-engine 호출의 read timeout(60초)이 있어 blocking retry는 다른
 * 종목 처리를 막아버린다.
 *
 * <p><b>동시성을 1로 고정한 이유</b>: 기존 순차 루프의 150ms 종목 간
 * 딜레이(sleepBetweenStocks)가 Toss 초당 토큰버킷 페이싱 역할을 겸했다.
 * 이 딜레이 로직을 그대로 재사용하는 대신(과설계 방지 - RateLimiter 신규
 * 도입은 보류) 리스너 동시성을 1로 둬 병렬화 이전과 동등한 처리율을
 * 유지한다. 실측 후 필요하면 동시성을 올리되, 그때는 Toss 레이트리밋을
 * 넘기지 않도록 별도 RateLimiter 도입을 재검토해야 한다.
 *
 * <p><b>DLT 핸들러가 반드시 완료를 통지하는 이유</b>: {@link
 * PriceRefreshBatchGate}는 발행된 종목이 전부 완료돼야 배치를 끝난 것으로 본다 -
 * 이 종목 하나가 재시도 소진 후 DLT로 가는데도 완료를 통지하지 않으면, {@code
 * MarketDataRefreshService.refreshAll()}의 fan-in 대기가 이 배치에서
 * 영원히(타임아웃까지) 정규화를 못 하게 된다. 통지는 종목코드 단위라
 * 재전달돼도 한 번만 센다.
 *
 * <p><b>만료된 배치의 메시지는 처리하지 않는다</b>(2026-10-01, Kafka 점검): 앱이
 * 배치 도중 중단되면 그 배치의 잔여 메시지가 토픽에 남는다(로컬에서 3만 건 적체를
 * 실측). 재기동 후 그 오래된 메시지까지 Toss 호출을 해가며 처리하면 새 배치가 그
 * 뒤에 줄을 선다 - 배치 키(TTL 3시간)가 사라졌으면 그 배치는 끝난 것이라 건너뛴다.
 *
 * <p><b>폴링 배치를 20건으로 줄이고 {@code max.poll.interval.ms}를 10분으로 늘린
 * 이유</b>: 종목 하나가 약 0.5초(실측 분당 120종목)라 기본값(500건 × 0.5초 = 250초)은
 * 기본 5분 한도에 17% 여유뿐이었다. 한도를 넘기면 컨슈머가 그룹에서 쫓겨나 리밸런스와
 * 재전달이 일어난다. 20건 × 0.5초 = 10초로 줄이고, quant-engine이 느려지는 경우
 * (read timeout 60초)에도 여유가 있게 한도를 10분으로 둔다.
 *
 * <p><b>서킷 OPEN({@code CallNotPermittedException})도 일반 재시도로 둔다</b>(2026-10-26):
 * 한때 이 예외를 재시도 없이 곧장 DLT로 보냈다(PR #63). 그런데 서킷은 60초만 열렸다
 * 닫히고, 열리는 원인이 quant-engine 장애가 아닐 수도 있다 - 그 60초 동안 들어온 종목
 * 100~200개가 DLT로 가 다음 날까지 스코어가 안 바뀌고 건마다 Slack이 갔다. 재시도
 * 간격(30s→90s→270s)이 OPEN 시간보다 길어 대부분 자연 회복된다. hang 비용은 이
 * 컨슈머가 아니라 스코어 전용 서킷·짧은 read timeout으로 줄인다
 * ({@code PythonEngineConfig.pythonEngineScoreRestClient}, {@code quant-engine-score}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PriceRefreshConsumer {

    private final MarketDataRefreshService marketDataRefreshService;
    private final PriceRefreshBatchGate priceRefreshBatchGate;
    private final KafkaDltNotifier dltNotifier;

    @RetryableTopic(attempts = "4", backOff = @BackOff(delayString = RetryBackoff.DELAY_MS, multiplierString = RetryBackoff.MULTIPLIER,
        maxDelayString = RetryBackoff.MAX_DELAY_MS))
    @KafkaListener(topics = MarketTopics.PRICE_REFRESH_REQUESTED, groupId = "price-refresh-collector",
        concurrency = "1", properties = {"max.poll.records=20", "max.poll.interval.ms=600000"})
    public void onPriceRefreshRequested(PriceRefreshRequestedMessage message) {
        PeerGroup peerGroup = PeerGroup.of(message.peerGroup());
        if (!priceRefreshBatchGate.isActive(message.runId(), peerGroup)) {
            log.info("만료/종료된 배치의 가격 갱신 메시지, 스킵: stockCode={}, runId={}",
                message.stockCode(), message.runId());
            return;
        }
        FanOutResult result = marketDataRefreshService.refreshSingleStockFromFanOut(
            message.stockCode(), message.latestScoreDate());
        // 삼킨 가격 조회 실패도 실행별 실패 집합에 남긴다 - Job 이력에 "완료 n / 실패 m"이 보이게 한다
        if (result.priceRefreshFailed()) {
            priceRefreshBatchGate.recordFailure(message.runId(), peerGroup, message.stockCode());
        }
        priceRefreshBatchGate.completeOne(message.runId(), peerGroup, message.stockCode());
    }

    // 절대 예외를 던지면 안 된다(2026-09-30, SubscriptionRenewalConsumer에서
    // 실제로 겪은 무한 재발행 루프 사고 - TranscriptRequestConsumer.onDlt 주석
    // 참고). 특히 이 핸들러는 completeOne(Redis SADD)이 Redis 장애 시 던질 수
    // 있는데, 그 경우에도 무한루프에 빠지면 안 되므로 try/catch가 더욱 중요하다 -
    // 다만 완료 통지 자체가 실패하면 배치 fan-in이 못 끝나는 문제는 여전히
    // 남는다(별도 개선 과제, 일단 무한루프만 우선 차단).
    @DltHandler
    public void onDlt(PriceRefreshRequestedMessage message) {
        try {
            PeerGroup peerGroup = PeerGroup.of(message.peerGroup());
            priceRefreshBatchGate.recordFailure(message.runId(), peerGroup, message.stockCode());
            priceRefreshBatchGate.completeOne(message.runId(), peerGroup, message.stockCode());
            log.error("가격 갱신 최종 실패(재시도 소진, DLT 이관) - 다음 정기 배치(평일 15:36)에서 자동 재시도됨: "
                    + "stockCode={}, runId={}",
                message.stockCode(), message.runId());
            dltNotifier.notify("market-price-refresh", MarketTopics.PRICE_REFRESH_REQUESTED,
                "stockCode=" + message.stockCode() + ", runId=" + message.runId()
                    + " - 가격/스코어 갱신 최종 실패. 이 종목만 이번 배치에서 갱신되지 않았고, "
                    + "다음 정기 배치(평일 15:36)에서 자동 재시도됩니다.");
        } catch (Exception e) {
            log.error("DLT 핸들러 자체 실패(무한 재발행 방지를 위해 예외를 삼킴): stockCode={}, runId={}",
                message.stockCode(), message.runId(), e);
        }
    }
}
