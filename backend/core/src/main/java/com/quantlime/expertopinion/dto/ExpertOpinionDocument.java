package com.quantlime.expertopinion.dto;

import com.quantlime.expertopinion.domain.Stance;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.util.List;

/**
 * 영상 제작 저장소(ai-video)의 {@code shared/quantlime.py}가 S3에 올리는 하루치 파일 형식. DB에도 이 형태로 저장한다.
 * 필드를 바꿀 때는 그 스크립트와 이미 저장된 행을 함께 확인한다.
 */
public record ExpertOpinionDocument(
    @NotNull(message = "날짜는 필수입니다.")
    LocalDate date,

    @NotNull(message = "종합 정리는 필수입니다(없으면 빈 목록).")
    @Valid
    List<Summary> summaries,

    @NotEmpty(message = "의견은 한 명 이상이어야 합니다.")
    @Valid
    List<Opinion> opinions
) {

    /** 종합 정리 한 줄. 예: 겹친 말, 지켜볼 것 */
    public record Summary(
        @NotBlank(message = "종합 정리의 이름표는 필수입니다.") String label,
        @NotBlank(message = "종합 정리의 내용은 필수입니다.") String text
    ) {
    }

    /**
     * @param stanceLabel 화면에 적는 성향. "단기 중립"처럼 기간이 붙기도 한다
     * @param saidAt      말한 시각. "12.23 16:00 생방송 · 장 마감 후"
     * @param pointLabel  근거·이유·조건·대응 등 {@code point}의 종류
     */
    public record Opinion(
        @NotBlank(message = "이름은 필수입니다.") String name,
        @NotNull(message = "성향은 필수입니다.") Stance stance,
        @NotBlank(message = "성향 이름표는 필수입니다.") String stanceLabel,
        @NotBlank(message = "말한 시각은 필수입니다.") String saidAt,
        @NotBlank(message = "의견은 필수입니다.") String headline,
        @NotBlank(message = "근거의 이름표는 필수입니다.") String pointLabel,
        @NotBlank(message = "근거는 필수입니다.") String point,
        @NotNull(message = "설명은 필수입니다(없으면 빈 목록).") List<@NotBlank String> details,
        @NotEmpty(message = "원본 영상은 하나 이상이어야 합니다.") @Valid List<Source> sources
    ) {
    }

    /** 화면이 유튜브 주소를 만들 때 쓰므로 영상 ID의 형식을 확인한다. */
    public record Source(
        @NotBlank(message = "방송 이름은 필수입니다.") String program,
        @NotNull(message = "영상 ID는 필수입니다.")
        @Pattern(regexp = "[A-Za-z0-9_-]{11}", message = "영상 ID 형식이 아닙니다.") String videoId,
        @NotEmpty(message = "영상 속 시각은 하나 이상이어야 합니다.")
        List<@NotNull @PositiveOrZero(message = "영상 속 시각은 0 이상이어야 합니다.") Integer> seconds
    ) {
    }
}
