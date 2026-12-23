package com.quantlime.expertopinion.domain;

import static lombok.AccessLevel.PROTECTED;

import com.quantlime.common.domain.TimeBaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.util.Assert;

/**
 * 하루치 전문가 의견. 화면이 늘 하루를 통째로 읽고 사람별로 찾는 곳이 없어, 받은 문서를 JSON 그대로 둔다.
 * {@code sourceEtag}가 S3 파일과 다르면 내용이 바뀐 것이라 다시 가져온다.
 */
@Entity
@Table(name = "expert_opinion_day", uniqueConstraints = {
    @UniqueConstraint(name = "uk_expert_opinion_day", columnNames = {"opinion_date"})
})
@Getter
@NoArgsConstructor(access = PROTECTED)
public class ExpertOpinionDay extends TimeBaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "expert_opinion_day_id")
    private Long id;

    @Column(name = "opinion_date", nullable = false)
    private LocalDate opinionDate;

    @Column(name = "payload", nullable = false, columnDefinition = "json")
    private String payload;

    @Column(name = "source_etag", nullable = false, length = 100)
    private String sourceEtag;

    @Builder
    private ExpertOpinionDay(LocalDate opinionDate, String payload, String sourceEtag) {
        Assert.notNull(opinionDate, "의견 날짜는 필수입니다.");
        validateContent(payload, sourceEtag);
        this.opinionDate = opinionDate;
        this.payload = payload;
        this.sourceEtag = sourceEtag;
    }

    public static ExpertOpinionDay of(LocalDate opinionDate, String payload, String sourceEtag) {
        return ExpertOpinionDay.builder()
            .opinionDate(opinionDate)
            .payload(payload)
            .sourceEtag(sourceEtag)
            .build();
    }

    public void replace(String payload, String sourceEtag) {
        validateContent(payload, sourceEtag);
        this.payload = payload;
        this.sourceEtag = sourceEtag;
    }

    private static void validateContent(String payload, String sourceEtag) {
        Assert.hasText(payload, "의견 내용은 필수입니다.");
        Assert.hasText(sourceEtag, "원본 ETag는 필수입니다.");
    }
}
