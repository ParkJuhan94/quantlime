package com.quantlime.batch.flowscore;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.flowscore.service.FlowScoreService;
import com.quantlime.tradingflow.event.StockInvestorTradingRefreshedEvent;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 종목별 투자자 매매동향 갱신이 중단 없이 끝나면(18:30 갱신·기동 캐치업) 수급 점수 Job을 시작한다. 시작만 하고(Job은 비동기로
 * 돈다) 실패해도 예외를 밖으로 내보내지 않는다 - 수급 갱신 결과 처리를 깨뜨리지 않기 위함이다.
 *
 * <p>구간은 "마지막으로 계산된 거래일 다음 날 ~ 이벤트의 거래일"이다. 서버가 꺼져 있던 동안 놓친 날도 한 번에 따라잡고, 같은 날
 * 재실행(수동 갱신 등)이면 그날 하루만 다시 계산해 덮어쓴다. 아직 계산된 값이 전혀 없으면(첫 배포) 하루치만 계산하고 과거는
 * 관리자 백필로 채운다. 항상 새 JobInstance로 시작하므로(요청 시각 파라미터) 같은 날 재실행이 중복 거부되지 않고, 이미 실행 중이면
 * 시작을 거부해 스킵 로그만 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlowScoreJobTrigger {

    private final BatchJobLaunchService launchService;
    private final FlowScoreService flowScoreService;

    @EventListener
    public void onInvestorTradingRefreshed(StockInvestorTradingRefreshedEvent event) {
        try {
            LocalDate to = event.tradeDate();
            LocalDate from = resolveFrom(to);
            long executionId = launchService.launchFlowScore(from, to);
            log.info("수급 점수 일 배치 시작: from={}, to={}, executionId={}", from, to, executionId);
        } catch (BatchLaunchRejectedException e) {
            log.info("수급 점수 일 배치 스킵: {}", e.getMessage());
        } catch (Exception e) {
            log.error("수급 점수 일 배치 시작 실패: reason={}", e.getMessage(), e);
        }
    }

    private LocalDate resolveFrom(LocalDate to) {
        Optional<LocalDate> latest = flowScoreService.findLatestCalculatedTradeDate();
        if (latest.isPresent() && latest.get().isBefore(to)) {
            return latest.get().plusDays(1);
        }
        return to;
    }
}
