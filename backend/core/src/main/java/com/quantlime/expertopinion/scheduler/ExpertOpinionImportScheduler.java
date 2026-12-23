package com.quantlime.expertopinion.scheduler;

import com.quantlime.expertopinion.service.ExpertOpinionImportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 서버가 켜진 1분 뒤부터 10분마다 확인한다. 시각을 정하지 않아 서버 가동 시간이 바뀌어도 그대로 동작한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpertOpinionImportScheduler {

    private final ExpertOpinionImportService expertOpinionImportService;

    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    public void run() {
        try {
            expertOpinionImportService.importChanged();
        } catch (RuntimeException e) {
            log.warn("전문가 의견 확인 실패(다음 주기에 다시 시도): reason={}", e.getMessage());
        }
    }
}
