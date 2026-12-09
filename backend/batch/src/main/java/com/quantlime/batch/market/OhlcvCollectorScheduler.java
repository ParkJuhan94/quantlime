package com.quantlime.batch.market;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import java.time.LocalTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매일 15:36(정규장 마감 후, 월~금) 전 상장종목(국내+해외)의 가격+스코어를 갱신하는
 * 하루 한 번짜리 배치. 2026-12-07부로 서비스를 직접 부르지 않고 전종목 갱신 Job
 * ({@link MarketRefreshJobConfig#JOB_NAME})을 시작만 한다 - 기동 캐치업·관리자/dev 수동 트리거도
 * 같은 Job을 시작하고, 이미 실행 중이면 시작이 거부된다(그 실행이 이번 몫을 대신한다). 실패·시간 초과는
 * Job 이력과 Slack "[배치 실패]"로 드러난다. core에서 batch 모듈로 옮겼다(core는 batch에 의존할 수 없다).
 *
 * <p>2026-10-09부로 16:00(잠정)+20:10(확정) 2단계에서 15:36 한 번으로 줄였다 - 스코어와
 * 사분면 변화 알림을 NXT 애프터마켓(거래량이 적음)이 아니라 정규장 기준으로 판단하려는
 * 결정이다. 종가(close)는 15:35에 {@code DomesticRegularCloseCaptureScheduler}가 Redis
 * 시세 스냅샷으로 정규장 마감가를 확정해 두므로(수 초, Toss 호출 없음) 그 직후인 15:36에
 * 시작한다. 스코어의 종가 기반 지표(RSI/MACD/이평/볼린저)는 이 값을 쓴다.
 *
 * <p>시가/고가/저가/거래량은 Toss 일봉이 NXT를 포함하는 값이다. 국내 약 2,600종목을
 * 거래대금 순으로 처리하는 데 약 22분(분당 ~120종목)이 걸려 15:40 애프터마켓 시작 전에
 * 끝낼 수 없다 - 상위 약 480종목만 15:40 전에 처리되고, 나머지는 처리 시각까지의 NXT
 * 체결이 섞인 미확정 값이다. 다음 거래일 배치가 재확정 윈도우({@link
 * com.quantlime.price.util.DailyPriceSettlementPolicy})로 확정값을 덮어쓴다.
 *
 * <p>가격 재확정·정규장 종가 확정·스코어 재구성 Job이 돌고 있으면 배제 그룹 때문에 이 시작이 거부된다. 그날 갱신이 조용히 빠지지
 * 않도록 거부를 {@link MarketRefreshDeferral}에 남기고, 그 Job이 끝나면 {@link MarketRefreshAfterPriceJobTrigger}가 이어서
 * 갱신을 시작한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OhlcvCollectorScheduler {

    /** 아래 cron의 시각. 거부된 갱신을 그룹 Job 종료 뒤 이어 돌릴지 판단하는 기준이다({@link MarketRefreshAfterPriceJobTrigger}). */
    static final LocalTime REGULAR_REFRESH_TIME = LocalTime.of(15, 36);

    private final BatchJobLaunchService launchService;
    private final MarketRefreshDeferral deferral;

    @Scheduled(cron = "0 36 15 * * MON-FRI", zone = "Asia/Seoul")
    public void collectDailyOhlcv() {
        try {
            long executionId = launchService.launchMarketRefresh();
            log.info("정규장 마감 후 전종목 가격/스코어 갱신 Job 시작: executionId={}", executionId);
        } catch (BatchLaunchRejectedException e) {
            // 기동 캐치업이 먼저 돌고 있을 수도 있지만, 대개는 가격·스코어 그룹의 긴 Job(재구성·재확정·종가 확정)이 돌고 있다 -
            // 그 Job이 끝나면 갱신을 이어서 시작하도록 거부를 기억한다
            deferral.markRejected();
            log.info("정규장 마감 후 전종목 가격/스코어 갱신 스킵(실행 중인 Job이 끝나면 이어서 시작): {}", e.getMessage());
        } catch (Exception e) {
            log.error("정규장 마감 후 전종목 가격/스코어 갱신 Job 시작 실패: reason={}", e.getMessage(), e);
        }
    }
}
