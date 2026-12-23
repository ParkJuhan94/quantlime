package com.quantlime.adminstatus.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

/**
 * 운영 상태 - 신고, 환불, 알림.
 *
 * @param unresolvedRefunds     토스에 요청했지만 결과를 모르는 환불 수
 * @param lastRankingNotifiedAt 점수 랭킹 알림이 마지막으로 나간 시각. 받을 구독자가 없으면 알림이 나가지 않아 비어 있을 수 있다
 */
public record CommunityStatusResponse(
    long hiddenPosts,
    long hiddenComments,
    long unresolvedRefunds,
    @Nullable LocalDateTime lastRankingNotifiedAt) {
}
