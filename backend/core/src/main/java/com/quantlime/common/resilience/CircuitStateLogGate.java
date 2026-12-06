package com.quantlime.common.resilience;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 짧은 주기로 도는 스케줄러가 서킷 OPEN 상태에서 매 틱 로그를 남기지 않도록, "열림"과
 * "복구" 로그를 상태가 바뀌는 첫 순간에만 허용하는 게이트다.
 *
 * <p>스케줄러는 틱마다 {@code CallNotPermittedException}을 받을 때 {@link #shouldLogOpen()},
 * 틱이 성공했을 때 {@link #shouldLogRecovery()}를 물어보고, {@code true}가 돌아올 때만 로그를
 * 남긴다. 두 호출 모두 상태 전환을 원자적으로 판정하므로 풀 스레드가 바뀌어도 한 번만 허용된다.
 * 스케줄러 인스턴스마다 하나씩 쓴다(상태를 공유하면 서로의 전환을 가린다).
 *
 * <p>틱 단위 스킵 횟수는 이 클래스가 아니라 호출한 쪽에서 {@link #METRIC_TICK_SKIPPED}로
 * 기록한다 - 로그는 줄이되 "서킷 때문에 몇 틱을 건너뛰었는지"는 계속 볼 수 있어야 한다.
 */
public class CircuitStateLogGate {

    /**
     * 서킷이 열려 틱 전체를 건너뛴 횟수. 청크 하나가 429 등으로 스킵되는
     * {@code market.sweep.chunk.skipped}와 단위가 달라(틱 vs 청크) 따로 센다.
     */
    public static final String METRIC_TICK_SKIPPED = "market.sweep.tick.skipped";
    public static final String REASON_CIRCUIT_OPEN = "CIRCUIT_OPEN";

    private final AtomicBoolean open = new AtomicBoolean(false);

    /** 닫힘 → 열림으로 처음 넘어가는 호출에서만 {@code true}. */
    public boolean shouldLogOpen() {
        return open.compareAndSet(false, true);
    }

    /** 열림 → 복구로 처음 넘어가는 호출에서만 {@code true}. 열린 적이 없으면 항상 {@code false}. */
    public boolean shouldLogRecovery() {
        return open.compareAndSet(true, false);
    }
}
