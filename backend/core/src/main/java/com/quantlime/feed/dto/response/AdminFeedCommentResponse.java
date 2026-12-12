package com.quantlime.feed.dto.response;

import java.time.LocalDateTime;
import java.util.List;

/** 관리자 검토용 - 숨김 처리된 댓글과 누적 신고 수, 사유별 건수(많은 순). */
public record AdminFeedCommentResponse(
    Long id,
    Long postId,
    String nickname,
    String content,
    long reportCount,
    List<FeedReportReasonCountResponse> reasons,
    LocalDateTime createdAt
) {
}
