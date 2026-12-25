package com.quantlime.batch.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 날짜 기준: 2026-12-24는 목요일, 12-25는 한국·미국 휴장, 12-26은 토요일. */
@Tag("unit")
class MarketRefreshDuePolicyTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final BatchJobLaunchService launchService = mock(BatchJobLaunchService.class);

    private boolean isDueAt(String now, BatchExecutionView... executions) {
        given(launchService.recentExecutions(anyInt())).willReturn(List.of(executions));
        Clock clock = Clock.fixed(LocalDateTime.parse(now).atZone(KST).toInstant(), KST);
        return new MarketRefreshDuePolicy(launchService, clock).isDue();
    }

    private static BatchExecutionView execution(String jobName, String startTime, String status) {
        LocalDateTime start = LocalDateTime.parse(startTime);
        return new BatchExecutionView(1L, 1L, jobName, status, status, "", start, start, null, List.of());
    }

    private static BatchExecutionView refresh(String startTime, String status) {
        return execution(MarketRefreshJobConfig.JOB_NAME, startTime, status);
    }

    @ParameterizedTest(name = "{0}: 기동 {1}, 마지막 완료 {2} -> {3}")
    @CsvSource({
        "아침 첫 기동,                      2026-12-24T07:40, 2026-12-23T15:36, true",
        "아침 갱신 뒤 배포,                 2026-12-24T09:30, 2026-12-24T07:43, false",
        "장중 재기동,                       2026-12-24T14:00, 2026-12-24T07:43, false",
        "정기 배치 뒤 저녁 배포,            2026-12-24T21:46, 2026-12-24T15:36, false",
        "정기 배치 뒤 새벽 배포(미국 장중), 2026-12-25T00:30, 2026-12-24T15:36, false",
        "15:36에 꺼져 있었음,               2026-12-24T19:00, 2026-12-24T07:43, true",
        "15:36을 넘긴 장중 갱신,            2026-12-24T16:00, 2026-12-24T15:00, true",
        "국내 휴장일 아침(전날 밤 미국 개장), 2026-12-25T07:40, 2026-12-24T15:36, true",
        "토요일 첫 기동,                    2026-12-26T10:00, 2026-12-25T15:36, true",
        "일요일 재기동,                     2026-12-27T10:00, 2026-12-26T10:00, false",
        "월요일 아침(주말에 갱신함),        2026-12-28T07:40, 2026-12-26T10:00, false",
        "며칠 꺼져 있다가 기동,             2026-12-28T07:40, 2026-12-21T15:36, true",
        "여름 미국장 마감 전,               2026-07-22T04:30, 2026-07-21T15:36, false",
        "여름 미국장 마감 후,               2026-07-22T05:30, 2026-07-21T15:36, true",
    })
    @DisplayName("[마지막 장 마감 이후에 시작해 완료된 갱신이 없을 때만 필요하다]")
    void isDue_byLastCompletedRefresh(String scenario, String now, String lastCompleted, boolean expected) {
        assertThat(isDueAt(now, refresh(lastCompleted, "COMPLETED"))).as(scenario).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"FAILED", "STOPPED", "STARTED"})
    @DisplayName("[배치 도중 재기동 - 이번 몫이 끝까지 돌지 못했으면 다시 필요하다]")
    void isDue_interruptedRefresh_isDue(String status) {
        assertThat(isDueAt("2026-12-24T15:50",
            refresh("2026-12-24T15:36", status), refresh("2026-12-24T07:43", "COMPLETED"))).isTrue();
    }

    @Test
    @DisplayName("[끊긴 뒤 다시 돌아 완료됐으면 필요 없다]")
    void isDue_retriedAndCompleted_isNotDue() {
        assertThat(isDueAt("2026-12-24T18:00",
            refresh("2026-12-24T16:10", "COMPLETED"), refresh("2026-12-24T15:36", "FAILED"))).isFalse();
    }

    @Test
    @DisplayName("[다른 Job의 완료는 갱신으로 세지 않는다]")
    void isDue_otherJobCompleted_isDue() {
        assertThat(isDueAt("2026-12-24T21:46",
            execution(ScoreRebuildJobConfig.JOB_NAME, "2026-12-24T18:00", "COMPLETED"))).isTrue();
    }

    @Test
    @DisplayName("[실행 이력이 없으면 필요하다]")
    void isDue_noHistory_isDue() {
        assertThat(isDueAt("2026-12-24T21:46")).isTrue();
    }
}
