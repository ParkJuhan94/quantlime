package com.quantlime.telegramfeed.scheduler;

import com.quantlime.telegramfeed.service.TelegramPostRetentionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매일 03:10에 보존 기간이 지난 글을 지운다. 운영 서버는 이 시각에 꺼져 있어 기동 캐치업
 * (StartupCatchUpRunner)이 대신 부른다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramPostRetentionScheduler {

    private final TelegramPostRetentionService telegramPostRetentionService;

    @Scheduled(cron = "0 10 3 * * *", zone = "Asia/Seoul")
    public void run() {
        try {
            telegramPostRetentionService.runExclusively().ifPresentOrElse(
                deletedCount -> log.info("텔레그램 글 보존 기간 정리 완료: 삭제건수={}", deletedCount),
                () -> log.info("이미 다른 실행이 텔레그램 보존 기간 정리 중 - 이번 실행은 스킵"));
        } catch (Exception e) {
            log.error("텔레그램 글 보존 기간 정리 실패: reason={}", e.getMessage(), e);
        }
    }
}
