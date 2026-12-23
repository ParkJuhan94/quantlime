package com.quantlime.telegramfeed.scheduler;

import com.quantlime.telegramfeed.service.TelegramDigestGenerationFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 하루 3회(08:30/13:30/20:05) 다이제스트 생성을 요청한다. Gemini 무료 티어
 * 일일 쿼터 때문에 횟수를 늘리지 않는다(TelegramCollectionScheduler(수집)가 1시간마다로 상향됐다고 해서 이
 * 스케줄까지 따라가면 쿼터를 초과한다. "수집 사이클마다 누적 재요약"의 의미는
 * 수집이 촘촘히 돌아 이 스케줄이 실행되는 시점엔 이미 최신 글까지 반영돼
 * 있다는 뜻이지, 다이제스트 재생성 자체가 1시간마다라는 뜻이 아니다).
 *
 * <p>마지막 회차는 20:00 수집 직후인 20:05다(2026-12-22, 20:30에서 앞당김) - 운영 EC2 중지가 22:00에서
 * 20:30으로 당겨져 20:30 회차가 중지와 겹치고, 20:10 DB 백업에도 그날 최종본이 담기지 않기 때문이다.
 *
 * <p>2026-09-30부로 실제 생성은 이 스레드가 아니라 Kafka 컨슈머
 * (TelegramDigestGenerationConsumer, event 모듈)가 채널별로 처리한다(카프카
 * 다도메인 확장 Phase 4) - 이 스케줄러는 채널마다 이벤트를 발행만 하고
 * 끝나므로, 채널별 성공/실패 요약을 여기서 더 이상 볼 수 없다(각 컨슈머의
 * 로그/DLT 알림으로 확인).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramDigestGenerationScheduler {

    private final TelegramDigestGenerationFacade telegramDigestGenerationFacade;

    @Scheduled(cron = "0 30 8,13 * * *", zone = "Asia/Seoul")
    @Scheduled(cron = "0 5 20 * * *", zone = "Asia/Seoul")
    public void run() {
        try {
            telegramDigestGenerationFacade.runAllExclusively().ifPresentOrElse(
                count -> log.info("텔레그램 다이제스트 생성 이벤트 발행 완료: {}건", count),
                () -> log.info("이미 다른 실행이 텔레그램 다이제스트 생성 중 - 이번 실행은 스킵"));
        } catch (Exception e) {
            log.error("텔레그램 다이제스트 생성 스케줄 실행 실패: reason={}", e.getMessage(), e);
        }
    }
}
