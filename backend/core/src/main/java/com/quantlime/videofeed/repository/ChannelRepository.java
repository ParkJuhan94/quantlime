package com.quantlime.videofeed.repository;

import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.Platform;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChannelRepository extends JpaRepository<Channel, Long> {

    boolean existsByPlatformAndExternalChannelId(Platform platform, String externalChannelId);

    Optional<Channel> findByPlatformAndExternalChannelId(Platform platform, String externalChannelId);

    // 예전 유튜브 채널 행이 섞이지 않게 플랫폼으로 한정한다.
    List<Channel> findByPlatformAndEnabledTrueOrderByPriorityAsc(Platform platform);

    List<Channel> findByPlatformOrderByPriorityAsc(Platform platform);
}
