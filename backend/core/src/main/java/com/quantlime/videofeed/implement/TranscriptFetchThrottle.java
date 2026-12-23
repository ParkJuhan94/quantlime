package com.quantlime.videofeed.implement;

import com.quantlime.common.util.SleepUtil;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 유튜브 자막 요청의 속도 조절과 차단 대기. 자막은 공식 API가 아니라 스크래핑이라 짧은 시간에 많이 받으면 IP가
 * 막히는데, 기동 캐치업은 밀린 영상을 최대 20편 한꺼번에 발행하고 실패하면 편당 3번 더 시도한다. 운영 IP는 이미
 * 막혀 있어 로컬 IP까지 막히면 자막을 받을 곳이 없다.
 *
 * <p>차단 표시를 Redis에 두는 이유는 백엔드를 다시 켜도 남아야 하기 때문이다(재기동마다 캐치업이 다시 발행한다).
 * 날짜 키 대신 12시간 TTL을 쓰는 것은 밤늦게 막혔을 때 자정에 곧바로 다시 요청하지 않게 하려는 것이다.
 */
@Component
public class TranscriptFetchThrottle {

    static final String BLOCKED_KEY = "videofeed:transcript:blocked";
    static final Duration BLOCK_COOLDOWN = Duration.ofHours(12);

    private final StringRedisTemplate redisTemplate;
    private final Clock clock;
    private final Duration minInterval;
    private Instant lastAcquiredAt = Instant.EPOCH;

    public TranscriptFetchThrottle(StringRedisTemplate redisTemplate, Clock clock,
                                   @Value("${videofeed.transcript.min-interval:30s}") Duration minInterval) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.minInterval = minInterval;
    }

    /**
     * 직전 요청에서 최소 간격이 지날 때까지 기다린 뒤 요청해도 되는지 돌려준다. 본 토픽과 재시도 토픽의 컨슈머
     * 스레드가 서로 달라, 간격을 함께 지키도록 기다리는 동안에도 잠금을 쥔다.
     *
     * @return 차단 대기 중이거나 기다리다 인터럽트되면(종료 중) false
     */
    public synchronized boolean tryAcquire() {
        if (isBlocked()) {
            return false;
        }
        long waitMillis = minInterval.minus(Duration.between(lastAcquiredAt, clock.instant())).toMillis();
        if (waitMillis > 0 && !SleepUtil.sleepMillis(waitMillis)) {
            return false;
        }
        // 기다리는 사이 앞선 요청이 차단됐을 수 있다
        if (isBlocked()) {
            return false;
        }
        lastAcquiredAt = clock.instant();
        return true;
    }

    public void markBlocked() {
        redisTemplate.opsForValue().set(BLOCKED_KEY, clock.instant().toString(), BLOCK_COOLDOWN);
    }

    private boolean isBlocked() {
        return Boolean.TRUE.equals(redisTemplate.hasKey(BLOCKED_KEY));
    }
}
