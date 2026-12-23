package com.quantlime.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.common.resilience.PythonEngineFailurePredicate;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

/**
 * 요약 서킷의 실패 판별자 지정이 빠지지 않는지 본다. 2026-09-29에 서킷을 나누면서 이 한 줄이 빠졌는데 기동도 테스트도
 * 정상이라, 예산 소진만으로 서킷이 열린다는 것을 2026-12-22 운영에서야 알았다.
 */
@Tag("unit")
class SummarizeCircuitConfigTest {

    @Test
    @DisplayName("[요약 서킷은 예산 소진을 실패로 세지 않는 판별자를 쓴다]")
    void summarizeCircuit_ignoresDailyQuota() throws IOException {
        Object predicate = new YamlPropertySourceLoader()
            .load("base", new ClassPathResource("application.yml")).stream()
            .map(source -> source.getProperty(
                "resilience4j.circuitbreaker.instances.quant-engine-summarize.record-failure-predicate"))
            .filter(value -> value != null).findFirst().orElse(null);

        assertThat(predicate).isEqualTo(PythonEngineFailurePredicate.class.getName());
    }
}
