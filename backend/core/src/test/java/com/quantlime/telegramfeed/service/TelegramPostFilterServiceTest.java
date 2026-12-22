package com.quantlime.telegramfeed.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.quantlime.telegramfeed.domain.TelegramPost;
import com.quantlime.telegramfeed.domain.TelegramPostStatus;
import com.quantlime.telegramfeed.implement.TelegramPostReader;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.TelegramFilterConfig;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class TelegramPostFilterServiceTest {

    @Mock
    private TelegramPostReader telegramPostReader;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private TelegramPostFilterService telegramPostFilterService;

    @Test
    @DisplayName("[보존 기간(14일)을 이미 넘긴 글은 다른 필터보다 먼저 FILTERED_OUT 처리한다]")
    void applyFilters_alreadyPastRetentionWindow_filtersOutBeforeOtherChecks() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(50, List.of()));
        TelegramPost post = postOf(channel, "충분히 긴 본문이지만 보존기간을 넘긴 글입니다".repeat(5),
            LocalDateTime.now().minusDays(15));
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post.getStatus()).isEqualTo(TelegramPostStatus.FILTERED_OUT);
    }

    @Test
    @DisplayName("[본문 글자 수가 min_char_count 미만이면 FILTERED_OUT 처리한다]")
    void applyFilters_belowMinCharCount_filtersOut() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(300, List.of()));
        TelegramPost post = postOf(channel, "짧은 속보", LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post.getStatus()).isEqualTo(TelegramPostStatus.FILTERED_OUT);
    }

    @Test
    @DisplayName("[제외 키워드가 본문에 포함되면 FILTERED_OUT 처리한다]")
    void applyFilters_contentExcludeMatch_filtersOut() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(10, List.of("광고")));
        TelegramPost post = postOf(channel, "이것은 광고성 게시물입니다 자세히 보세요", LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post.getStatus()).isEqualTo(TelegramPostStatus.FILTERED_OUT);
    }

    @Test
    @DisplayName("[하드필터를 전부 통과하면 SELECTED 처리한다]")
    void applyFilters_passesAllHardFilters_selects() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(5, List.of()));
        TelegramPost post = postOf(channel, "충분히 긴 정상 게시물입니다", LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
    }

    @Test
    @DisplayName("[하드필터를 통과한 글은 하루에 몇 건이든 개수 제한 없이 전부 SELECTED 처리한다(다이제스트 재료이므로 상한 없음)]")
    void applyFilters_multiplePassingPosts_selectsAllWithoutDailyCap() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(5, List.of()));
        TelegramPost post1 = postOf(channel, "이것은 아주 길고 상세한 분석 게시물입니다 훨씬 더 깁니다", LocalDateTime.now());
        TelegramPost post2 = postOf(channel, "짧은 편인 게시물", LocalDateTime.now());
        TelegramPost post3 = postOf(channel, "세 번째 게시물입니다", LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post1, post2, post3));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post1.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
        assertThat(post2.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
        assertThat(post3.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
    }

    @Test
    @DisplayName("[link_news 채널은 URL을 뺀 글자 수로 판단한다 - 긴 URL만 있는 글은 탈락, 제목이 있으면 통과]")
    void applyFilters_linkNews_countsWithoutUrl() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(20, List.of(), true));
        String url = "https://news.test/article/20261217134337637752ef3eec34";
        TelegramPost linkOnly = postOf(channel, url, LocalDateTime.now());
        TelegramPost titled = postOf(channel, "지투지바이오, 치매치료제 유럽 라이선스 계약\n" + url, LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(linkOnly, titled));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(linkOnly.getStatus()).isEqualTo(TelegramPostStatus.FILTERED_OUT);
        assertThat(titled.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
    }

    @Test
    @DisplayName("[link_news가 꺼진 채널은 지금처럼 URL까지 센다]")
    void applyFilters_notLinkNews_countsUrl() {
        // given
        Channel channel = channelOf(new TelegramFilterConfig(20, List.of()));
        TelegramPost post = postOf(channel, "https://news.test/article/20261217134337637752", LocalDateTime.now());
        given(telegramPostReader.findByChannelAndStatus(channel, TelegramPostStatus.DISCOVERED))
            .willReturn(List.of(post));

        // when
        telegramPostFilterService.applyFilters(channel);

        // then
        assertThat(post.getStatus()).isEqualTo(TelegramPostStatus.SELECTED);
    }

    private Channel channelOf(TelegramFilterConfig filterConfig) {
        return Channel.ofTelegram("testhandle", "테스트 채널", 30, filterConfig);
    }

    private TelegramPost postOf(Channel channel, String content, LocalDateTime publishedAt) {
        return TelegramPost.of(channel, "testhandle/" + content.hashCode(), content.hashCode(),
            content, publishedAt, 100L, LocalDateTime.now(), false);
    }
}
