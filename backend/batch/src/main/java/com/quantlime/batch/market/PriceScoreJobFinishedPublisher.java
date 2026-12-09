package com.quantlime.batch.market;

import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 그룹 Job의 {@code afterJob}에서 종료 이벤트를 발행한다. Spring Batch 6은 종료 상태를 저장한 뒤 {@code afterJob}을 부르므로
 * (6.0.6 확인) 리스너가 같은 그룹의 Job을 바로 시작해도 배제 가드를 통과한다.
 */
@Component
@RequiredArgsConstructor
public class PriceScoreJobFinishedPublisher implements JobExecutionListener {

    private final ApplicationEventPublisher eventPublisher;

    @Override
    public void afterJob(JobExecution jobExecution) {
        eventPublisher.publishEvent(new PriceScoreJobFinishedEvent(jobExecution.getJobInstance().getJobName(),
            jobExecution.getId(), jobExecution.getStatus()));
    }
}
