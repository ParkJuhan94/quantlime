package com.quantlime.expertopinion.monitor;

import com.quantlime.expertopinion.implement.ExpertOpinionFileReader;
import com.quantlime.expertopinion.implement.ExpertOpinionReader;
import com.quantlime.price.cache.DomesticMarketCalendarCache;
import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 직전 거래일의 전문가 의견이 들어왔는지 내보낸다. 의견은 사람이 영상을 만들 때 올리는 것이라 빠져도 서버에는 에러가 남지 않는다.
 *
 * <p>영업일에만 판단한다. 휴장일이거나 장 캘린더를 못 받았으면 이전 값을 유지하고, 첫 판단 전에는 NaN이라 알림이 울리지 않는다.
 */
@Slf4j
@Component
public class ExpertOpinionFreshnessMonitor {

    static final String OVERDUE = "quantlime.expert.opinion.overdue";

    private final ExpertOpinionFileReader expertOpinionFileReader;
    private final ExpertOpinionReader expertOpinionReader;
    private final DomesticMarketCalendarCache domesticCalendar;
    private volatile double overdue = Double.NaN;

    public ExpertOpinionFreshnessMonitor(ExpertOpinionFileReader expertOpinionFileReader,
        ExpertOpinionReader expertOpinionReader, DomesticMarketCalendarCache domesticCalendar,
        MeterRegistry meterRegistry) {
        this.expertOpinionFileReader = expertOpinionFileReader;
        this.expertOpinionReader = expertOpinionReader;
        this.domesticCalendar = domesticCalendar;
        Gauge.builder(OVERDUE, this, monitor -> monitor.overdue)
            .description("직전 거래일의 전문가 의견이 없으면 1(영업일에만 판단)")
            .register(meterRegistry);
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    public void refresh() {
        // 버킷이 없는 환경(로컬)은 의견을 가져오지 않으므로 늦을 것도 없다.
        if (!expertOpinionFileReader.isConfigured()) {
            return;
        }
        try {
            domesticCalendar.businessDay().filter(BusinessDay::tradingDay).ifPresent(this::judge);
        } catch (RuntimeException e) {
            log.warn("전문가 의견 누락 확인 실패(이전 값을 유지): reason={}", e.getMessage());
        }
    }

    private void judge(BusinessDay businessDay) {
        LocalDate expected = businessDay.previousBusinessDay();
        if (expected == null) {
            return;
        }
        boolean missing = !expertOpinionReader.existsByDate(expected);
        overdue = missing ? 1 : 0;
        if (missing) {
            log.warn("직전 거래일의 전문가 의견이 없음: date={}", expected);
        }
    }
}
