package com.quantlime.batch.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.market.service.MarketDataRefreshService;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.JobRepository;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class BatchMetadataStartupCheckerTest {

    private static final String JOB = "marketRefreshJob";

    @Mock
    private BatchMetadataChecker metadataChecker;
    @Mock
    private JobRepository jobRepository;
    @Mock
    private BatchFailureNotifier failureNotifier;
    @Mock
    private MarketDataRefreshService marketDataRefreshService;

    private BatchMetadataStartupChecker checker;

    @BeforeEach
    void setUp() {
        checker = new BatchMetadataStartupChecker(
            metadataChecker, jobRepository, Clock.systemDefaultZone(), failureNotifier, marketDataRefreshService);
    }

    @Test
    @DisplayName("[중단된 실행을 FAILED로 정리한 뒤 고아 락과 이전 배치의 진행 키를 지운다]")
    void interruptedExecution_isMarkedFailed_thenLockReleased() {
        JobExecution execution = new JobExecution(1L, new JobInstance(1L, JOB), new JobParameters());
        execution.setStatus(BatchStatus.STARTED);
        given(metadataChecker.findMissingTables()).willReturn(List.of());
        given(jobRepository.getJobNames()).willReturn(List.of(JOB));
        given(jobRepository.findRunningJobExecutions(JOB)).willReturn(Set.of(execution));

        checker.onReady();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        InOrder order = inOrder(jobRepository, marketDataRefreshService);
        order.verify(jobRepository).update(any(JobExecution.class));
        order.verify(marketDataRefreshService).releaseOrphanLock();
        order.verify(marketDataRefreshService).discardOrphanBatches();
    }

    @Test
    @DisplayName("[중단된 실행이 없어도 락은 지운다 - 종료 중 Job만 끝나고 락이 남을 수 있다]")
    void noInterruptedExecution_stillReleasesLock() {
        given(metadataChecker.findMissingTables()).willReturn(List.of());
        given(jobRepository.getJobNames()).willReturn(List.of(JOB));
        given(jobRepository.findRunningJobExecutions(JOB)).willReturn(Set.of());

        checker.onReady();

        verify(marketDataRefreshService).releaseOrphanLock();
        verify(failureNotifier, never()).notifyInterrupted(any());
    }

    @Test
    @DisplayName("[Redis 장애로 락을 지우지 못해도 기동은 계속된다]")
    void redisDown_doesNotBreakStartup() {
        given(metadataChecker.findMissingTables()).willReturn(List.of());
        given(jobRepository.getJobNames()).willReturn(List.of());
        willThrow(new IllegalStateException("redis down")).given(marketDataRefreshService).releaseOrphanLock();

        willThrow(new IllegalStateException("redis down")).given(marketDataRefreshService).discardOrphanBatches();

        assertThatCode(checker::onReady).doesNotThrowAnyException();
    }
}
