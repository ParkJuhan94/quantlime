package com.quantlime.common.startup;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 기동 캐치업이 기동 스레드를 막지 않도록 감싸는 전용 실행기. 시장 데이터와 텔레그램은 서로 다른 외부 API라 풀을 나눠
 * 서로 기다리지 않게 한다.
 */
@Configuration
public class StartupCatchUpTaskExecutorConfig {

    @Bean
    public TaskExecutor marketDataCatchUpTaskExecutor() {
        return singleThreadExecutor("market-data-catchup-");
    }

    @Bean
    public TaskExecutor telegramFeedCatchUpTaskExecutor() {
        return singleThreadExecutor("telegram-feed-catchup-");
    }

    private TaskExecutor singleThreadExecutor(String threadNamePrefix) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix(threadNamePrefix);
        executor.initialize();
        return executor;
    }
}
