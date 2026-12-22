package com.quantlime.telegramfeed.implement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.telegram.LinkTitleClient;
import com.quantlime.infra.telegram.exception.TelegramApiErrorCode;
import com.quantlime.telegramfeed.dto.CollectedTelegramPost;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.TelegramFilterConfig;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class TelegramLinkTitleEnricherTest {

    private static final String URL = "https://news.test/article/1";

    @Mock
    private LinkTitleClient linkTitleClient;

    @InjectMocks
    private TelegramLinkTitleEnricher enricher;

    @Test
    @DisplayName("[링크만 있는 글에는 제목을 붙이고 원래 URL은 남긴다]")
    void enrich_linkOnly_prependsTitle() {
        given(linkTitleClient.fetchTitle(URL)).willReturn(Optional.of("삼성전자 HBM4 공급"));

        List<CollectedTelegramPost> result = enricher.enrich(linkNewsChannel(), List.of(postOf(URL)));

        assertThat(result).extracting(CollectedTelegramPost::content)
            .containsExactly("삼성전자 HBM4 공급\n" + URL);
    }

    @Test
    @DisplayName("[이미 제목이 적힌 글은 기사를 열지 않는다]")
    void enrich_hasText_isUntouched() {
        CollectedTelegramPost post = postOf("삼성전자 HBM4 공급\n" + URL);

        assertThat(enricher.enrich(linkNewsChannel(), List.of(post))).containsExactly(post);
        verifyNoInteractions(linkTitleClient);
    }

    @Test
    @DisplayName("[link_news가 꺼진 채널은 링크만 있는 글도 기사를 열지 않는다]")
    void enrich_otherChannel_isUntouched() {
        Channel channel = Channel.ofTelegram("other", "다른 채널", 30, new TelegramFilterConfig(200, List.of()));
        CollectedTelegramPost post = postOf(URL);

        assertThat(enricher.enrich(channel, List.of(post))).containsExactly(post);
        verifyNoInteractions(linkTitleClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://www.youtube.com/live/abc", "https://youtu.be/abc", "https://t.me/some/1",
        "https://yeouidonews.com/p/1105799", "https://bad host/", "https://[oops"})
    @DisplayName("[영상·텔레그램·채널 자체 사이트 링크와 잘못된 주소는 열지 않는다]")
    void enrich_excludedHost_isUntouched(String url) {
        CollectedTelegramPost post = postOf(url);

        assertThat(enricher.enrich(linkNewsChannel(), List.of(post))).containsExactly(post);
        verifyNoInteractions(linkTitleClient);
    }

    @Test
    @DisplayName("[기사 하나를 못 열어도 원문을 유지하고 나머지 글은 계속 처리한다]")
    void enrich_fetchFails_keepsOriginalAndContinues() {
        String failing = "https://news.test/article/2";
        given(linkTitleClient.fetchTitle(failing))
            .willThrow(new ExternalApiException(TelegramApiErrorCode.LINK_TITLE_FETCH_FAILED));
        given(linkTitleClient.fetchTitle(URL)).willReturn(Optional.of("다음 기사"));

        List<CollectedTelegramPost> result =
            enricher.enrich(linkNewsChannel(), List.of(postOf(failing), postOf(URL)));

        assertThat(result).extracting(CollectedTelegramPost::content).containsExactly(failing, "다음 기사\n" + URL);
    }

    private Channel linkNewsChannel() {
        return Channel.ofTelegram("news", "뉴스 채널", 30, new TelegramFilterConfig(20, List.of(), true));
    }

    private CollectedTelegramPost postOf(String content) {
        return new CollectedTelegramPost("news/1", 1L, content, LocalDateTime.of(2026, 12, 22, 9, 0), 10L, false);
    }
}
