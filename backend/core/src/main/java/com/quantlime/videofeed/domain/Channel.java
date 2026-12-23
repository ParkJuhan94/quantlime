package com.quantlime.videofeed.domain;

import static lombok.AccessLevel.PROTECTED;

import com.quantlime.common.domain.TimeBaseEntity;
import com.quantlime.videofeed.domain.converter.ChannelFilterConfigConverter;
import com.quantlime.videofeed.domain.converter.TelegramFilterConfigConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.util.Assert;

@Entity
@Table(name = "channel", uniqueConstraints = {
    @UniqueConstraint(name = "uk_channel", columnNames = {"platform", "external_channel_id"})
})
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Channel extends TimeBaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "channel_id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, length = 20)
    private Platform platform;

    // PK(channel_id)와 구분하려고 플랫폼이 발급한 식별자를 external_channel_id로 부른다.
    @Column(name = "external_channel_id", nullable = false, length = 100)
    private String externalChannelId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "priority", nullable = false)
    private int priority;

    @Convert(converter = ChannelFilterConfigConverter.class)
    @Column(name = "filter_config", nullable = false, columnDefinition = "json")
    private ChannelFilterConfig filterConfig;

    @Convert(converter = TelegramFilterConfigConverter.class)
    @Column(name = "telegram_filter_config", columnDefinition = "json")
    private TelegramFilterConfig telegramFilterConfig;

    @Column(name = "last_collected_at")
    private LocalDateTime lastCollectedAt;

    // 채널 아바타. 수집할 때 채널 페이지에서 읽어 채운다.
    @Column(name = "profile_image_url", length = 500)
    private String profileImageUrl;

    @Builder
    private Channel(Platform platform, String externalChannelId,
                     String name, boolean enabled, int priority, ChannelFilterConfig filterConfig,
                     TelegramFilterConfig telegramFilterConfig) {
        validateChannel(platform, externalChannelId, name, filterConfig);
        this.platform = platform;
        this.externalChannelId = externalChannelId;
        this.name = name;
        this.enabled = enabled;
        this.priority = priority;
        this.filterConfig = filterConfig;
        this.telegramFilterConfig = telegramFilterConfig;
    }

    // filter_config는 유튜브 수집이 쓰던 NOT NULL 컬럼이라 쓰지 않는 값으로 채운다.
    public static Channel ofTelegram(String externalChannelId, String name, int priority,
                                      TelegramFilterConfig telegramFilterConfig) {
        return Channel.builder()
            .platform(Platform.TELEGRAM)
            .externalChannelId(externalChannelId)
            .name(name)
            .enabled(true)
            .priority(priority)
            .filterConfig(ChannelFilterConfig.unusedForNonYoutube())
            .telegramFilterConfig(telegramFilterConfig)
            .build();
    }

    public void updateLastCollectedAt(LocalDateTime lastCollectedAt) {
        Assert.notNull(lastCollectedAt, "마지막 수집 시각은 필수입니다.");
        this.lastCollectedAt = lastCollectedAt;
    }

    public void updateProfileImageUrl(String profileImageUrl) {
        Assert.hasText(profileImageUrl, "프로필 이미지 URL은 필수입니다.");
        this.profileImageUrl = profileImageUrl;
    }

    private void validateChannel(Platform platform, String externalChannelId, String name,
                                  ChannelFilterConfig filterConfig) {
        Assert.notNull(platform, "플랫폼은 필수입니다.");
        Assert.hasText(externalChannelId, "외부 채널 ID는 필수입니다.");
        Assert.hasText(name, "채널명은 필수입니다.");
        Assert.notNull(filterConfig, "필터 설정은 필수입니다.");
    }
}
