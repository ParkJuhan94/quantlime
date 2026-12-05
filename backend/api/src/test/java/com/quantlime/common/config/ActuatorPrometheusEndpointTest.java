package com.quantlime.common.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.support.ApiTestSupport;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Prometheus 스크랩 엔드포인트가 살아 있는지 고정한다(2026-12, Boot 4 이전).
 *
 * <p>Boot 4는 자동구성을 기술별 모듈로 나눠, 의존성 조합에 따라 메트릭 내보내기가 에러 없이 빠질 수 있다. 그러면 운영
 * Grafana 대시보드와 Alertmanager 알림이 조용히 멈춘다. 그래서 엔드포인트 응답과 함께 공통 태그(application)와 이 앱이
 * 직접 등록한 지표(배치 메타 테이블 누락 게이지)가 실제로 나가는지까지 본다.
 */
@Tag("integration")
class ActuatorPrometheusEndpointTest extends ApiTestSupport {

    @Test
    @DisplayName("[/actuator/prometheus가 JVM 지표와 앱 커스텀 지표를 application 태그와 함께 내보낸다]")
    void exposesPrometheusMetrics() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
            .andExpect(status().isOk())
            .andExpect(content().string(Matchers.containsString("jvm_memory_used_bytes")))
            .andExpect(content().string(Matchers.containsString("application=\"quantlime\"")))
            .andExpect(content().string(Matchers.containsString("quantlime_batch_metadata_missing_tables")));
    }

    @Test
    @DisplayName("[/actuator/health가 응답한다(운영 헬스체크·배포 스크립트가 쓴다)]")
    void exposesHealth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk());
    }
}
