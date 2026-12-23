package com.quantlime.adminstatus;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.feed.domain.FeedCategory;
import com.quantlime.feed.domain.FeedPost;
import com.quantlime.feed.repository.FeedCommentRepository;
import com.quantlime.feed.repository.FeedPostRepository;
import com.quantlime.notification.domain.Notification;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.repository.NotificationRepository;
import com.quantlime.payment.domain.RefundStatus;
import com.quantlime.payment.repository.RefundRepository;
import com.quantlime.support.DataJpaTestSupport;
import com.quantlime.telegramfeed.domain.TelegramDigest;
import com.quantlime.telegramfeed.repository.TelegramDigestRepository;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.User;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.ChannelFilterConfig;
import com.quantlime.videofeed.domain.Platform;
import com.quantlime.videofeed.domain.Video;
import com.quantlime.videofeed.domain.VideoStatus;
import com.quantlime.videofeed.repository.VideoRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** 운영 상태 화면이 새로 쓰는 집계 쿼리들이 실제 MySQL에서 맞는 행을 세는지 확인한다. */
@Tag("integration")
class AdminStatusQueryTest extends DataJpaTestSupport {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 23, 18, 45);

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private FeedPostRepository feedPostRepository;

    @Autowired
    private FeedCommentRepository feedCommentRepository;

    @Autowired
    private RefundRepository refundRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private VideoRepository videoRepository;

    @Autowired
    private TelegramDigestRepository telegramDigestRepository;

    @Test
    @DisplayName("[숨겨진 글만 센다]")
    void countHiddenPosts() {
        // given
        User user = entityManager.persist(UserFixture.createUser());
        entityManager.persist(FeedPost.of(user, FeedCategory.values()[0], "보이는 글"));
        FeedPost hidden = FeedPost.of(user, FeedCategory.values()[0], "숨겨진 글");
        hidden.hide();
        entityManager.persistAndFlush(hidden);

        // when & then
        assertThat(feedPostRepository.countByHiddenTrue()).isEqualTo(1);
        assertThat(feedCommentRepository.countByHiddenTrue()).isZero();
    }

    @Test
    @DisplayName("[알림은 요청한 종류의 마지막 시각만 돌려주고, 없으면 비어 있다]")
    void findLatestNotificationTimeByType() {
        // given
        User user = entityManager.persist(UserFixture.createUser());
        Notification ranking = entityManager.persistAndFlush(
            Notification.of(user, NotificationType.SCORE_RANKING_GLOBAL, "랭킹", "내용", "/"));
        Notification notice = entityManager.persistAndFlush(
            Notification.of(user, NotificationType.ADMIN_NOTICE, "공지", "내용", "/"));
        overwriteCreatedAt("notification", "notification_id", ranking.getId(), NOW.minusHours(10));
        overwriteCreatedAt("notification", "notification_id", notice.getId(), NOW);

        // when & then
        assertThat(notificationRepository.findLatestCreatedAt(NotificationType.SCORE_RANKING_GLOBAL))
            .contains(NOW.minusHours(10));
        assertThat(notificationRepository.findLatestCreatedAt(NotificationType.SYSTEM)).isEmpty();
    }

    @Test
    @DisplayName("[요청 상태로 기준 시각을 넘긴 환불만 센다]")
    void countUnresolvedRefunds() {
        // given
        insertRefund(1L, RefundStatus.REQUESTED, NOW.minusMinutes(10));
        insertRefund(2L, RefundStatus.REQUESTED, NOW.minusMinutes(1));
        insertRefund(3L, RefundStatus.DONE, NOW.minusDays(1));

        // when & then
        assertThat(refundRepository.countByStatusAndCreatedAtBefore(RefundStatus.REQUESTED, NOW.minusMinutes(5)))
            .isEqualTo(1);
    }

    @Test
    @DisplayName("[영상은 상태별로, 다이제스트는 그날 것만 센다]")
    void countVideosAndDigests() {
        // given
        Channel channel = entityManager.persist(Channel.of(Platform.YOUTUBE, "UC-status", "UU-status", "테스트 채널", 10,
            new ChannelFilterConfig(180, 1.5, 5, List.of(), List.of())));
        Video selected = Video.of(channel, "selected", "제목", NOW, 300, 100L, NOW);
        selected.markSelected();
        entityManager.persist(selected);
        entityManager.persist(Video.of(channel, "discovered", "제목", NOW, 300, 100L, NOW));
        LocalDate today = NOW.toLocalDate();
        entityManager.persist(TelegramDigest.of(channel, today, "model", "{}", 1, 1));
        entityManager.persistAndFlush(TelegramDigest.of(channel, today.minusDays(1), "model", "{}", 1, 1));

        // when & then
        assertThat(videoRepository.countByStatus(VideoStatus.SELECTED)).isEqualTo(1);
        assertThat(telegramDigestRepository.findByDigestDate(today)).singleElement()
            .satisfies(digest -> assertThat(digest.getDigestDate()).isEqualTo(today));
    }

    // 결제·구독·플랜까지 만들지 않고 이 쿼리가 보는 컬럼만 채운다(FK 제약이 없다)
    private void insertRefund(long paymentId, RefundStatus status, LocalDateTime createdAt) {
        entityManager.getEntityManager().createNativeQuery("insert into refund "
                + "(payment_id, amount, prorated_amount, reason, status, requested_by_admin_id, ends_subscription, idempotency_key, created_at, updated_at) "
                + "values (:paymentId, 1, 1, '테스트', :status, 1, false, :key, :createdAt, :createdAt)")
            .setParameter("paymentId", paymentId).setParameter("status", status.name())
            .setParameter("key", "key-" + paymentId).setParameter("createdAt", createdAt).executeUpdate();
    }

    // created_at은 감사 필드라 저장 시각으로 채워진다 - 과거 행을 만들려고 DB에서 직접 바꾼다
    private void overwriteCreatedAt(String table, String idColumn, Long id, LocalDateTime createdAt) {
        entityManager.getEntityManager()
            .createNativeQuery("update " + table + " set created_at = :createdAt where " + idColumn + " = :id")
            .setParameter("createdAt", createdAt).setParameter("id", id).executeUpdate();
    }
}
