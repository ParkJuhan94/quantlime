package com.quantlime.score.repository;

import com.quantlime.score.domain.Score;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScoreRepository extends JpaRepository<Score, Long>, ScoreQueryRepository {

    Optional<Score> findByStockCodeAndScoreDate(String stockCode, LocalDate scoreDate);

    boolean existsByStockCodeAndScoreDate(String stockCode, LocalDate scoreDate);

    Optional<Score> findTopByStockCodeOrderByScoreDateDesc(String stockCode);

    // uk_score_stock_date를 역방향으로 읽어 최신 행부터 limit개만 훑는다(별도 인덱스 불필요).
    List<Score> findByStockCodeOrderByScoreDateDesc(String stockCode, Limit limit);

    // 재구성(ScoreAppender.overwriteFrom)이 종목 하나의 범위 안 행을 한 번에 읽는다 - 날짜마다 조회하지 않기 위함.
    List<Score> findByStockCodeAndScoreDateGreaterThanEqual(String stockCode, LocalDate from);
}
