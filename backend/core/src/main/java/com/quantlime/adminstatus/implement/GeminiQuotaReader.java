package com.quantlime.adminstatus.implement;

import com.quantlime.infra.python.GeminiDailyQuotaGate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Gemini 하루 호출 한도 조회를 감싸는 구현 레이어 - 서비스가 외부 연동 모듈(infra)을 직접 참조하지 않게 한다. */
@Component
@RequiredArgsConstructor
public class GeminiQuotaReader {

    private final GeminiDailyQuotaGate geminiDailyQuotaGate;

    public int budget() {
        return geminiDailyQuotaGate.dailyBudget();
    }

    /** 오늘 쓴 호출 수. 한도를 넘겨 거절된 시도는 실제 호출이 아니라 빼고 센다. */
    public int used() {
        return Math.min(geminiDailyQuotaGate.attemptsToday(), budget());
    }
}
