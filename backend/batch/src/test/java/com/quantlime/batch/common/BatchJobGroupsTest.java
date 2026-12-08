package com.quantlime.batch.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.batch.backtest.BacktestJobConfig;
import com.quantlime.batch.flowscore.FlowScoreJobConfig;
import com.quantlime.batch.market.MarketRefreshJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class BatchJobGroupsTest {

    @Test
    @DisplayName("[스코어 재구성과 전종목 갱신은 같은 스코어 행을 쓰므로 서로 배제한다]")
    void scoreRebuildAndMarketRefresh_excludeEachOther() {
        // when & then
        assertThat(BatchJobGroups.exclusiveWith(ScoreRebuildJobConfig.JOB_NAME))
            .containsExactlyInAnyOrder(ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME);
        assertThat(BatchJobGroups.exclusiveWith(MarketRefreshJobConfig.JOB_NAME))
            .containsExactlyInAnyOrder(ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME);
    }

    @Test
    @DisplayName("[백테스트 Job 넷은 서로 배제하고 스코어 묶음과는 섞이지 않는다]")
    void backtestGroup_staysSeparate() {
        // when & then
        assertThat(BatchJobGroups.exclusiveWith(BacktestJobConfig.UNIVERSE_JOB))
            .containsExactlyInAnyOrder(BacktestJobConfig.WEEKLY_JOB, BacktestJobConfig.DATASET_JOB,
                BacktestJobConfig.UNIVERSE_JOB, BacktestJobConfig.CROSS_SECTIONAL_JOB)
            .doesNotContain(MarketRefreshJobConfig.JOB_NAME);
    }

    @Test
    @DisplayName("[그룹에 없는 Job은 자기 자신하고만 배제된다]")
    void ungroupedJob_excludesOnlyItself() {
        // when & then
        assertThat(BatchJobGroups.exclusiveWith(FlowScoreJobConfig.JOB_NAME))
            .containsExactly(FlowScoreJobConfig.JOB_NAME);
    }
}
