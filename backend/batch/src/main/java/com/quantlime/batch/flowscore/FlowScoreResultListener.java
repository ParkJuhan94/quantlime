package com.quantlime.batch.flowscore;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.flowscore.service.FlowScoreService;
import java.time.LocalDate;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.stereotype.Component;

/**
 * 수급 점수 Job이 COMPLETED로 끝나면 구간에 저장된 행 수를 실행 이력의 종료 설명에 남기고, 0행이면 운영 Slack으로 알린다.
 *
 * <p>Step의 write 수는 "처리한 종목 수"라 점수가 전부 null이어서 한 행도 저장하지 못해도 정상으로 보인다. 운영에서 원본 수급
 * 이력이 53거래일뿐이라(첫 점수에 79거래일 필요) 2026-12-08부터 11회 연속 COMPLETED인데 0행이었던 것을 화면의 204로야 알았다.
 *
 * <p>Spring Batch 6은 종료 상태를 저장한 뒤 afterJob을 부르므로 종료 설명을 바꾸면 다시 저장한다. 확인 실패가 이미 끝난 Job의
 * 결과를 바꾸면 안 되므로 예외는 로그만 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlowScoreResultListener implements JobExecutionListener {

    private final FlowScoreService flowScoreService;
    private final BatchFailureNotifier failureNotifier;
    private final JobRepository jobRepository;

    @Override
    public void afterJob(JobExecution jobExecution) {
        if (jobExecution.getStatus() != BatchStatus.COMPLETED) {
            return;
        }
        try {
            LocalDate from = dateParameter(jobExecution, FlowScoreJobConfig.PARAM_FROM);
            LocalDate to = dateParameter(jobExecution, FlowScoreJobConfig.PARAM_TO);
            long savedRows = flowScoreService.countCalculatedBetween(from, to);
            log.info("수급 점수 배치 결과: from={}, to={}, 저장행수={}", from, to, savedRows);
            if (savedRows == 0) {
                failureNotifier.notifyEmptyResult(jobExecution,
                    "%s~%s 구간에 저장된 수급 점수가 0행입니다. 원본 수급 이력이 79거래일보다 적으면 점수가 나오지 않습니다 - "
                        .formatted(from, to) + "/admin/data-ops의 수급 이력 백필을 먼저 확인하세요.");
            }
            jobExecution.setExitStatus(
                jobExecution.getExitStatus().addExitDescription("저장된 수급 점수 " + savedRows + "행"));
            jobRepository.update(jobExecution);
        } catch (Exception e) {
            log.error("수급 점수 배치 결과 확인 실패: executionId={}, error={}", jobExecution.getId(), e.getMessage(), e);
        }
    }

    private static LocalDate dateParameter(JobExecution jobExecution, String name) {
        JobParameters parameters = jobExecution.getJobParameters();
        return LocalDate.parse(Objects.requireNonNull(parameters.getString(name), name + " 파라미터는 필수입니다."));
    }
}
