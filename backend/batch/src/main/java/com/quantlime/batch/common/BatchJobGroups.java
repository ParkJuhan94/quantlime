package com.quantlime.batch.common;

import com.quantlime.batch.backtest.BacktestJobConfig;
import com.quantlime.batch.market.MarketRefreshJobConfig;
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

    // 스코어 재구성(from 이후 삭제 후 재계산, 약 1.5시간)과 전종목 갱신(15:36, 오늘 스코어 계산+횡단면 정규화)은 같은 스코어 행을 쓴다 -
    // 겹치면 정규화가 절반만 재구성된 데이터에 적용된다. 재구성 중 15:36이 지나 건너뛴 갱신은 재구성 완료 뒤 자동으로 이어 돈다
    // (MarketRefreshAfterRebuildTrigger) - 재구성은 정규화를 하지 않아 어차피 갱신이 한 번 더 필요하다
    private static final List<String> SCORE = List.of(ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME);

    private static final Map<String, List<String>> GROUP_BY_JOB = Map.of(
        BacktestJobConfig.WEEKLY_JOB, BACKTEST,
        BacktestJobConfig.DATASET_JOB, BACKTEST,
        BacktestJobConfig.UNIVERSE_JOB, BACKTEST,
        BacktestJobConfig.CROSS_SECTIONAL_JOB, BACKTEST,
        ScoreRebuildJobConfig.JOB_NAME, SCORE,
        // 스케줄러·기동 캐치업·수동 트리거의 동시 실행을 시작 전에 거부한다. Redis 락(lock:market-data-refresh)은 그대로 둔다 -
        // 확인과 시작 사이의 경합을 막고, 서버가 죽어 남은 고아 락은 Job 실패로 드러난다
        MarketRefreshJobConfig.JOB_NAME, SCORE);

    private BatchJobGroups() {
    }

    /** 이 Job을 시작하기 전에 실행 중이 아니어야 하는 Job 이름들(자기 자신 포함). */
    static List<String> exclusiveWith(String jobName) {
        return GROUP_BY_JOB.getOrDefault(jobName, List.of(jobName));
    }
}
