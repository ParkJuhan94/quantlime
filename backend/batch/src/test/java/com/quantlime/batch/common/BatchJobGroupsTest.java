package com.quantlime.batch.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.batch.backtest.BacktestJobConfig;
import com.quantlime.batch.flowscore.FlowScoreJobConfig;
import com.quantlime.batch.market.MarketRefreshJobConfig;
import com.quantlime.batch.price.PriceResettleJobConfig;
import com.quantlime.batch.price.RegularCloseBackfillJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class BatchJobGroupsTest {

    @Test
    @DisplayName("[가격을 고치거나 쓰는 Job 넷(재구성·갱신·재확정·종가 확정)은 어느 쪽에서 봐도 같은 그룹이다]")
    void priceScoreJobs_excludeEachOther() {
        // when & then
        for (String job : List.of(ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME,
            PriceResettleJobConfig.JOB_NAME, RegularCloseBackfillJobConfig.JOB_NAME)) {
            assertThat(BatchJobGroups.exclusiveWith(job)).as(job)
                .containsExactlyInAnyOrder(ScoreRebuildJobConfig.JOB_NAME, MarketRefreshJobConfig.JOB_NAME,
                    PriceResettleJobConfig.JOB_NAME, RegularCloseBackfillJobConfig.JOB_NAME);
        }
    }

    @Test
    @DisplayName("[백테스트 Job 넷은 서로 배제하고 스코어 묶음과는 섞이지 않는다]")
    void backtestGroup_staysSeparate() {
        // when & then
        assertThat(BatchJobGroups.exclusiveWith(BacktestJobConfig.UNIVERSE_JOB))
            .containsExactlyInAnyOrder(BacktestJobConfig.WEEKLY_JOB, BacktestJobConfig.DATASET_JOB,
                BacktestJobConfig.UNIVERSE_JOB, BacktestJobConfig.CROSS_SECTIONAL_JOB)
            .doesNotContain(MarketRefreshJobConfig.JOB_NAME, PriceResettleJobConfig.JOB_NAME,
                RegularCloseBackfillJobConfig.JOB_NAME);
    }

    @Test
    @DisplayName("[그룹에 없는 Job은 자기 자신하고만 배제된다]")
    void ungroupedJob_excludesOnlyItself() {
        // when & then
        assertThat(BatchJobGroups.exclusiveWith(FlowScoreJobConfig.JOB_NAME))
            .containsExactly(FlowScoreJobConfig.JOB_NAME);
    }
}
