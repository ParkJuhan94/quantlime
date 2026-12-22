package com.quantlime.telegramfeed.implement;

import com.quantlime.infra.telegram.LinkTitleClient;
import com.quantlime.telegramfeed.domain.PostLinks;
import com.quantlime.telegramfeed.dto.CollectedTelegramPost;
import com.quantlime.videofeed.domain.Channel;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * 링크만 있는 글에 기사 제목을 붙인다(외부 I/O만 담당, DB 트랜잭션과 섞지 않는다). 다이제스트는 글 본문만
 * 요약하므로 URL뿐인 글은 제목이 없으면 재료가 되지 못한다. 원래 URL은 출처로 남긴다.
 *
 * <p>제목을 못 가져온 글은 원문 그대로 두어 글자 수 필터에서 탈락시킨다 - 기사 하나 때문에 채널 수집이
 * 실패하면 안 된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramLinkTitleEnricher {

    // 제목에 기사 정보가 없는 곳: 영상·텔레그램 링크와, 제목이 "[오전 브리핑] 날짜"뿐인 여의도스토리 자체 사이트
    private static final List<String> EXCLUDED_HOSTS =
        List.of("youtube.com", "youtu.be", "t.me", "yeouidonews.com");

    private final LinkTitleClient linkTitleClient;

    public List<CollectedTelegramPost> enrich(Channel channel, List<CollectedTelegramPost> posts) {
        if (!channel.getTelegramFilterConfig().linkNews()) {
            return posts;
        }
        return posts.stream().map(this::enrichIfLinkOnly).toList();
    }

    private CollectedTelegramPost enrichIfLinkOnly(CollectedTelegramPost post) {
        if (!PostLinks.removeFrom(post.content()).isEmpty()) {
            return post;
        }
        return PostLinks.findFirst(post.content())
            .flatMap(url -> fetchTitle(url, post.externalPostId()))
            .map(title -> post.withContent(title + "\n" + post.content()))
            .orElse(post);
    }

    private Optional<String> fetchTitle(String url, String externalPostId) {
        try {
            if (isExcluded(URI.create(url).getHost())) {
                return Optional.empty();
            }
            return linkTitleClient.fetchTitle(url);
        } catch (Exception e) {
            log.warn("기사 제목 붙이기 실패(원문 유지): externalPostId={}, reason={}", externalPostId, e.getMessage());
            return Optional.empty();
        }
    }

    private static boolean isExcluded(@Nullable String host) {
        if (host == null) {
            return true;
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);
        return EXCLUDED_HOSTS.stream()
            .anyMatch(excluded -> lowerHost.equals(excluded) || lowerHost.endsWith("." + excluded));
    }
}
