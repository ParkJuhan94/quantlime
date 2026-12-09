package com.quantlime.batch.common;

import com.quantlime.batch.backtest.BacktestJobConfig;
import com.quantlime.batch.market.MarketRefreshJobConfig;
import com.quantlime.batch.price.PriceResettleJobConfig;
import com.quantlime.batch.price.RegularCloseBackfillJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import java.util.List;
import java.util.Map;

/**
 * 동시에 실행하면 안 되는 Job 묶음. 같은 그룹 안에서는 이름이 다른 Job이어도 하나가 실행 중이면 나머지는 시작할 수 없다 -
 * 예전 백테스트 스케줄러의 Redis 락({@code lock:backtest-weekly})이 하던 역할을 JobRepository의 실행 중 Job 조회로 대신한다.
 * 그룹에 없는 Job은 자기 자신하고만 배제된다.
 */
final class BatchJobGroups {

    private static final List<String> BACKTEST = List.of(
        BacktestJobConfig.WEEKLY_JOB, BacktestJobConfig.DATASET_JOB,
        BacktestJobConfig.UNIVERSE_JOB, BacktestJobConfig.CROSS_SECTIONAL_JOB);

    // 가격 이력을 고치거나(재확정·정규장 종가 확정) 그 가격으로 스코어를 쓰는(재구성·전종목 갱신) Job은 서로 배제한다.
    // - 재확정 x 종가 확정: 재확정의 전 구간 덮어쓰기가 확정 플래그를 풀어, 종가 확정이 먼저 지나간 종목은 확정이 지워진 채 남는다
    // - 재확정·종가 확정 x 갱신: 갱신의 20일 재확정 윈도우가 같은 행을 쓰고 토스 호출 예산을 나눠 써 fan-in 시간 초과 위험이 커진다
    // - 재구성 x 갱신: 같은 스코어 행을 쓴다 - 겹치면 정규화가 절반만 재구성된 데이터에 적용된다
    // - 재확정 x 재구성: 재계산이 바뀌는 중인 가격을 읽어 종목마다 기준이 다른 스코어가 된다
    // 대가는 이 Job들이 도는 동안 15:36 정기 갱신이 거부되는 것이다 - 거부는 기억했다가 그룹 Job이 끝나면 이어서 시작한다
    // (OhlcvCollectorScheduler, MarketRefreshAfterPriceJobTrigger). 재구성 완료 뒤에는 거부와 무관하게 갱신이 이어진다
    // (MarketRefreshAfterRebuildTrigger) - 재구성은 정규화를 하지 않아 어차피 갱신이 한 번 더 필요하다
    private static final List<String> PRICE_SCORE = List.of(
        ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME,
        PriceResettleJobConfig.JOB_NAME, RegularCloseBackfillJobConfig.JOB_NAME);

    private static final Map<String, List<String>> GROUP_BY_JOB = Map.of(
        BacktestJobConfig.WEEKLY_JOB, BACKTEST,
        BacktestJobConfig.DATASET_JOB, BACKTEST,
        BacktestJobConfig.UNIVERSE_JOB, BACKTEST,
        BacktestJobConfig.CROSS_SECTIONAL_JOB, BACKTEST,
        ScoreRebuildJobConfig.JOB_NAME, PRICE_SCORE,
        // 스케줄러·기동 캐치업·수동 트리거의 동시 실행을 시작 전에 거부한다. Redis 락(lock:market-data-refresh)은 그대로 둔다 -
        // 확인과 시작 사이의 경합을 막고, 서버가 죽어 남은 고아 락은 Job 실패로 드러난다
        MarketRefreshJobConfig.JOB_NAME, PRICE_SCORE,
        PriceResettleJobConfig.JOB_NAME, PRICE_SCORE,
        RegularCloseBackfillJobConfig.JOB_NAME, PRICE_SCORE);

    private BatchJobGroups() {
    }

    /** 이 Job을 시작하기 전에 실행 중이 아니어야 하는 Job 이름들(자기 자신 포함). */
    static List<String> exclusiveWith(String jobName) {
        return GROUP_BY_JOB.getOrDefault(jobName, List.of(jobName));
    }
}
