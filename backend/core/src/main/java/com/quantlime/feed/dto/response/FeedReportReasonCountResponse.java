package com.quantlime.feed.dto.response;

/** 관리자 검토용 - 한 대상에 쌓인 신고를 사유별로 센 값. {@code label}은 화면 표시용 한국어 이름이다. */
public record FeedReportReasonCountResponse(
    String reason,
    String label,
    long count
) {
}
