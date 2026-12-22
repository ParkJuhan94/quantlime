package com.quantlime.score.implement;

import com.quantlime.infra.python.dto.CrossSectionNormalizeApiResponse.NormalizedItemApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DailyScoreSeriesApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.StockScoreSeriesApiResponse;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.domain.Score;
import com.quantlime.score.domain.ScoreSeriesPolicy;
import com.quantlime.score.dto.mapper.ScoreMapper;
import com.quantlime.score.repository.ScoreRepository;
import com.quantlime.stock.domain.MarketType;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 퀀트 엔진 응답을 {@link Score}로 영속화하는 구현 레이어(Implementation) 컴포넌트.
 * {@code ScoreService}가 외부 HTTP 호출까지 감싸는 트랜잭션을 만들지 않도록
 * (커넥션을 불필요하게 오래 붙잡지 않도록) 저장 전용의 별도 빈으로 둔다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScoreAppender {

    private final ScoreRepository scoreRepository;
    private final EntityManager entityManager;
    private final Clock clock;

    /**
     * 종목 하나의 저장 실패(등급 코드 불일치, 동시 재계산과의 유니크 제약
     * 경합 등)가 같은 배치의 나머지 종목 저장까지 막지 않도록 항목별로
     * 예외를 격리한다.
     *
     * <p>종목 하나를 처리할 때마다 영속성 컨텍스트를 flush+clear한다 -
     * 안 그러면 한 트랜잭션 안에서 관리 엔티티가 계속 누적돼, Hibernate가
     * 쿼리 실행 전 auto-flush 시점마다 세션 내 전체 엔티티를 dirty-check하는
     * 비용이 종목 수에 비례해 커진다. 평소 라이브 경로(종목당 최신 며칠만
     * upsert)는 세션이 작아 드러나지 않지만, {@code ScoreService#rebuildScoresFrom}
     * 처럼 종목당 수백 일치 스코어를 통째로 새로 만드는 대량 복구 시나리오에서
     * 실제로 청크 하나가 사실상 멈추는 것을 확인했다(2026-08-04, jstack으로
     * DefaultFlushEntityEventListener.hasDirtyCollections에서 멈춰 있는 것 확인).
     */
    @Transactional
    public void saveAll(List<StockScoreSeriesApiResponse> results) {
        for (StockScoreSeriesApiResponse result : results) {
            try {
                saveSeries(result.stockCode(), result.dailyScores());
            } catch (Exception e) {
                log.error("스코어 저장 실패(해당 종목만 스킵하고 계속): stockCode={}, error={}",
                    result.stockCode(), e.getMessage(), e);
            } finally {
                entityManager.flush();
                entityManager.clear();
            }
        }
    }

    /**
     * 종목 하나의 날짜별 스코어 시계열을 upsert한다 - 가장 최근 날짜(보통
     * 오늘/최신 거래일)는 재계산마다 항상 값을 덮어쓰고, 재확정 윈도우
     * ({@link ScoreSeriesPolicy}) 안의
     * 날짜도 마찬가지로 항상 덮어쓴다 - 가격이 그 윈도우 안에서 사후
     * 보정될 수 있는데(같은 정책, DomesticDailyPriceService 참고) 스코어만
     * "과거는 존재하면 스킵"이면 고쳐진 가격이 스코어에 영영 반영되지
     * 않는다. 윈도우보다 오래된 날짜는 이미 저장돼 있으면 스킵한다. 지표
     * 워밍업 구간(insufficient_data=true)은 저장할 값이 없어 건너뛴다.
     */
    private void saveSeries(String stockCode, List<DailyScoreSeriesApiResponse> dailyScores) {
        if (dailyScores.isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate latestDate = dailyScores.stream()
            .map(row -> LocalDate.parse(row.date()))
            .max(Comparator.naturalOrder())
            .orElseThrow();

        for (DailyScoreSeriesApiResponse row : dailyScores) {
            if (row.insufficientData()) {
                continue;
            }
            LocalDate scoreDate = LocalDate.parse(row.date());
            if (ScoreSeriesPolicy.shouldOverwrite(scoreDate, latestDate, today)) {
                upsert(stockCode, scoreDate, row);
            } else if (!scoreRepository.existsByStockCodeAndScoreDate(stockCode, scoreDate)) {
                create(stockCode, scoreDate, row);
            }
        }
    }

    private void upsert(String stockCode, LocalDate scoreDate, DailyScoreSeriesApiResponse row) {
        scoreRepository.findByStockCodeAndScoreDate(stockCode, scoreDate)
            .ifPresentOrElse(
                existing -> ScoreMapper.updateScoreFrom(existing, row),
                () -> create(stockCode, scoreDate, row));
    }

    private void create(String stockCode, LocalDate scoreDate, DailyScoreSeriesApiResponse row) {
        try {
            scoreRepository.save(ScoreMapper.toScore(stockCode, scoreDate, row));
        } catch (DataIntegrityViolationException e) {
            log.debug("스코어 이력 중복 저장 스킵: stockCode={}, date={}", stockCode, scoreDate);
        }
    }

    /**
     * 재구성 전용 저장 - {@code from} 이후를 새 계산 결과로 덮어쓴다. {@link #saveAll}과 달리 재확정 윈도우보다 오래된
     * 날짜도 덮어쓴다({@code Score}에 score_version이 없어, 덮어쓰지 않으면 옛 공식·오염된 가격의 점수가 남는다).
     * 전체를 먼저 지우지 않으므로 도는 동안에도 랭킹과 상세에 점수가 보이고, 재계산 대상이 아닌 상장폐지 종목의
     * 이력도 남는다. 종목별 격리와 flush+clear는 {@link #saveAll}과 같은 이유다.
     */
    @Transactional
    public void overwriteFrom(List<StockScoreSeriesApiResponse> results, LocalDate from) {
        for (StockScoreSeriesApiResponse result : results) {
            try {
                overwriteSeries(result.stockCode(), result.dailyScores(), from);
            } catch (Exception e) {
                log.error("스코어 재구성 저장 실패(해당 종목만 스킵하고 계속): stockCode={}, error={}",
                    result.stockCode(), e.getMessage(), e);
            } finally {
                entityManager.flush();
                entityManager.clear();
            }
        }
    }

    private void overwriteSeries(String stockCode, List<DailyScoreSeriesApiResponse> dailyScores, LocalDate from) {
        List<DailyScoreSeriesApiResponse> scored = dailyScores.stream()
            .filter(row -> !row.insufficientData())
            .toList();
        if (scored.isEmpty()) {
            return;
        }
        LocalDate firstScoredDate = scored.stream()
            .map(row -> LocalDate.parse(row.date()))
            .min(Comparator.naturalOrder())
            .orElseThrow();
        Map<LocalDate, Score> remaining = scoreRepository
            .findByStockCodeAndScoreDateGreaterThanEqual(stockCode, from).stream()
            .collect(Collectors.toMap(Score::getScoreDate, score -> score));

        for (DailyScoreSeriesApiResponse row : scored) {
            LocalDate scoreDate = LocalDate.parse(row.date());
            if (scoreDate.isBefore(from)) {
                continue;
            }
            Score existing = remaining.remove(scoreDate);
            if (existing != null) {
                ScoreMapper.updateScoreFrom(existing, row);
            } else {
                create(stockCode, scoreDate, row);
            }
        }

        // 새 결과에 없는 날짜의 옛 점수는 지운다. 조회 기간(730일)이나 워밍업보다 앞선 날짜는 다시 만들 수 없으므로 남긴다.
        List<Score> stale = remaining.values().stream()
            .filter(score -> !score.getScoreDate().isBefore(firstScoredDate))
            .toList();
        scoreRepository.deleteAll(stale);
    }

    /**
     * quant-engine이 돌려준 횡단면 백분위를 최신 {@link Score} 행에 반영한다.
     * HTTP 호출 전에 읽어둔 엔티티를 재사용하지 않고 여기서 다시 조회한다 -
     * 호출 사이에 트랜잭션이 끝나 분리(detached)된 엔티티라 dirty checking이
     * 동작하지 않기 때문이다. 재조회 사이 새 배치가 끼어들어 최신 배치일이
     * 바뀌었더라도 응답에 없는 종목은 건드리지 않고 건너뛴다.
     */
    @Transactional
    public void applyNormalization(List<MarketType> marketTypes, PeerGroup peerGroup,
                                   List<NormalizedItemApiResponse> items) {
        Map<String, Score> scoreByStockCode = scoreRepository.findLatestScoresForNormalization(marketTypes)
            .stream().collect(Collectors.toMap(Score::getStockCode, score -> score));
        for (NormalizedItemApiResponse item : items) {
            Score score = scoreByStockCode.get(item.stockCode());
            if (score == null) {
                continue;
            }
            score.applyNormalization(
                item.trendPercentile(), item.meanReversionPercentile(),
                item.compositePercentile(), peerGroup);
        }
    }
}
