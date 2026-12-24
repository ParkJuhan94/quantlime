package com.quantlime.expertopinion.repository;

import com.quantlime.expertopinion.domain.ExpertOpinionDay;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpertOpinionDayRepository extends JpaRepository<ExpertOpinionDay, Long> {

    Optional<ExpertOpinionDay> findByOpinionDate(LocalDate opinionDate);

    boolean existsByOpinionDate(LocalDate opinionDate);

    Optional<ExpertOpinionDay> findFirstByOrderByOpinionDateDesc();

    @Query("select max(d.opinionDate) from ExpertOpinionDay d where d.opinionDate < :date")
    Optional<LocalDate> findPreviousDate(@Param("date") LocalDate date);

    @Query("select min(d.opinionDate) from ExpertOpinionDay d where d.opinionDate > :date")
    Optional<LocalDate> findNextDate(@Param("date") LocalDate date);

    // 매번 전체 파일과 대조하므로 payload는 읽지 않는다.
    @Query("select d.opinionDate as opinionDate, d.sourceEtag as sourceEtag from ExpertOpinionDay d")
    List<SourceVersion> findSourceVersions();

    interface SourceVersion {

        LocalDate getOpinionDate();

        String getSourceEtag();
    }
}
