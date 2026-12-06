package com.quantlime.flowscore.implement;

import com.quantlime.infra.python.PythonEngineClient;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.StockFlowApiRequest;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.StockFlowScoreSeriesApiResponse;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 수급 점수 계산을 퀀트 엔진(Python)에 맡기는 구현 레이어 - {@code ScoreEngineProcessor}와 같은 패턴이다. 요청했는데 응답에
 * 빠진 종목은 경고·메트릭으로 남기고 결과만 돌려준다. 트랜잭션을 만들지 않는다(HTTP 대기 중 DB 커넥션을 붙들지 않기 위함).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlowScoreEngineProcessor {

    private static final String METRIC_MISSING_FROM_RESPONSE = "flow-score.batch.missing-from-response";

    private final PythonEngineClient pythonEngineClient;
    private final MeterRegistry meterRegistry;

    public List<StockFlowScoreSeriesApiResponse> calculate(List<StockFlowApiRequest> stocks) {
        FlowScoreSeriesBatchApiResponse response =
            pythonEngineClient.calculateFlowScoreSeries(new FlowScoreBatchApiRequest(stocks));
        warnIfMissingFromResponse(stocks, response.scores());
        return response.scores();
    }

    private void warnIfMissingFromResponse(List<StockFlowApiRequest> requested,
                                           List<StockFlowScoreSeriesApiResponse> results) {
        Set<String> responded = results.stream()
            .map(StockFlowScoreSeriesApiResponse::stockCode)
            .collect(Collectors.toSet());
        List<String> missing = requested.stream()
            .map(StockFlowApiRequest::stockCode)
            .filter(code -> !responded.contains(code))
            .toList();
        if (!missing.isEmpty()) {
            log.warn("퀀트 엔진 수급 점수 응답에 누락된 종목 존재(저장 스킵): stockCodes={}", missing);
            meterRegistry.counter(METRIC_MISSING_FROM_RESPONSE).increment(missing.size());
        }
    }
}
