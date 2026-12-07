package com.quantlime.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 빠져도 앱은 정상 기동하지만 운영에서 사고로 이어지는 Spring Batch 설정을 yml만 읽어 고정한다
 * ({@link ProdProfileConfigTest}와 같은 방식, 스프링 컨텍스트 없음).
 */
@Tag("unit")
class BatchSafetyConfigTest {

    private static Object property(String file, String key) throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
        return sources.stream().map(source -> source.getProperty(key)).filter(value -> value != null).findFirst()
            .orElse(null);
    }

    @Test
    @DisplayName("[기동 시 Job 자동 실행을 끈다 - 없으면 배포할 때마다 scoreRebuildJob이 돌아 스코어를 지운다]")
    void jobAutoLaunchDisabled() throws IOException {
        assertThat(property("application.yml", "spring.batch.job.enabled")).isEqualTo(false);
        assertThat(property("application-prod.yml", "spring.batch.job.enabled")).isNotEqualTo(true);
    }

    @Test
    @DisplayName("[백테스트 Job 병렬도 기본값은 1이다 - 연산은 quant-engine이 해서 올려도 처리량이 늘지 않고 워커당 메모리만 는다]")
    void backtestParallelismDefaultsToOne() throws IOException {
        assertThat(String.valueOf(property("application.yml", "backtest-batch.parallelism")))
            .isIn("1", "${BACKTEST_BATCH_PARALLELISM:1}");
        assertThat(property("application-prod.yml", "backtest-batch.parallelism")).isNull();
    }
}
