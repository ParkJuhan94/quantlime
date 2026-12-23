package com.quantlime.notification.repository;

import com.quantlime.notification.domain.Notification;
import com.quantlime.notification.domain.NotificationType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Slice<Notification> findByUser_IdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    long countByUser_IdAndIsReadFalse(Long userId);

    // 관리자 운영 상태 - 랭킹 알림이 언제 마지막으로 나갔는지. 보존 기간이 14일이라 행이 적어 색인을 두지 않았다.
    @Query("select max(n.createdAt) from Notification n where n.type = :type")
    Optional<LocalDateTime> findLatestCreatedAt(@Param("type") NotificationType type);

    @Modifying
    @Query("update Notification n set n.isRead = true where n.user.id = :userId and n.isRead = false")
    void markAllAsRead(@Param("userId") Long userId);

    // 보존기간(14일) 정리 - 파생 delete 쿼리라 호출측(NotificationCleanupScheduler)에
    // @Transactional이 반드시 있어야 한다(글로벌 컨벤션 "리포지토리" 섹션 참고).
    void deleteByCreatedAtBefore(LocalDateTime dateTime);
}
