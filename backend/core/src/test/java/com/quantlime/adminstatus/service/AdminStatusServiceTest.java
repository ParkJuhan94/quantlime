package com.quantlime.adminstatus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.quantlime.adminstatus.dto.response.CommunityStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse.MarketStatus;
import com.quantlime.adminstatus.implement.GeminiQuotaReader;
import com.quantlime.common.config.ClockConfig;
import com.quantlime.feed.implement.FeedCommentReader;
import com.quantlime.feed.implement.FeedPostReader;
import com.quantlime.infra.python.GeminiDailyQuotaGate;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.implement.NotificationReader;
import com.quantlime.payment.implement.RefundReader;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.monitor.ScoreFreshnessMonitor;
import com.quantlime.score.monitor.ScoreGroupFreshness;
import com.quantlime.score.monitor.ScoreGroupFreshness.MarketCoverage;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.telegramfeed.domain.TelegramDigest;
import com.quantlime.telegramfeed.implement.TelegramDigestReader;
import com.quantlime.tradingflow.implement.StockInvestorTradingReader;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.Platform;
import com.quantlime.videofeed.domain.VideoStatus;
import com.quantlime.videofeed.implement.ChannelReader;
import com.quantlime.videofeed.implement.VideoReader;
import com.quantlime.videofeed.monitor.TranscriptBacklogMonitor;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class AdminStatusServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 23, 18, 45);
    private static final LocalDate TODAY = NOW.toLocalDate();

    private final ScoreFreshnessMonitor scoreFreshnessMonitor = mock(ScoreFreshnessMonitor.class);
    private final StockInvestorTradingReader stockInvestorTradingReader = mock(StockInvestorTradingReader.class);
    private final TranscriptBacklogMonitor transcriptBacklogMonitor = mock(TranscriptBacklogMonitor.class);
    private final VideoReader videoReader = mock(VideoReader.class);
    private final ChannelReader channelReader = mock(ChannelReader.class);
    private final TelegramDigestReader telegramDigestReader = mock(TelegramDigestReader.class);
    private final GeminiDailyQuotaGate geminiDailyQuotaGate = mock(GeminiDailyQuotaGate.class);
    private final FeedPostReader feedPostReader = mock(FeedPostReader.class);
    private final FeedCommentReader feedCommentReader = mock(FeedCommentReader.class);
    private final RefundReader refundReader = mock(RefundReader.class);
    private final NotificationReader notificationReader = mock(NotificationReader.class);
    private AdminStatusService service;

    @BeforeEach
    void setUp() {
        service = new AdminStatusService(scoreFreshnessMonitor, stockInvestorTradingReader, transcriptBacklogMonitor,
            videoReader, channelReader, telegramDigestReader, new GeminiQuotaReader(geminiDailyQuotaGate),
            feedPostReader, feedCommentReader, refundReader, notificationReader,
            Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST));
    }

    @Test
    @DisplayName("[점수 상태는 감시기가 잰 값과 수급 최신 거래일을 함께 돌려준다]")
    void getScoreStatus_returnsMeasuredFreshness() {
        // given
        LocalDate yesterday = TODAY.minusDays(1);
        given(scoreFreshnessMonitor.measure()).willReturn(List.of(new ScoreGroupFreshness(PeerGroup.DOMESTIC,
            yesterday, TODAY, true, 2, 1, List.of(new MarketCoverage(MarketType.KOSPI, 2, 3)))));
        given(stockInvestorTradingReader.findLatestTradeDate()).willReturn(Optional.of(yesterday));

        // when
        ScoreStatusResponse status = service.getScoreStatus();

        // then
        assertThat(status.flowLatestTradeDate()).isEqualTo(yesterday);
        assertThat(status.groups()).singleElement().satisfies(group -> {
            assertThat(group.group()).isEqualTo("DOMESTIC");
            assertThat(group.latestDate()).isEqualTo(yesterday);
            assertThat(group.expectedDate()).isEqualTo(TODAY);
            assertThat(group.overdue()).isTrue();
            assertThat(group.normalizedStocks()).isEqualTo(1);
            assertThat(group.markets()).containsExactly(new MarketStatus("KOSPI", 2, 3));
        });
    }

    @Test
    @DisplayName("[콘텐츠 상태는 채널 중 가장 최근 수집 시각과 오늘 다이제스트의 마지막 생성 시각을 고르고, 꺼진 채널은 뺀다]")
    void getContentStatus_picksLatestTimes() {
        // given
        List<Channel> youtube = List.of(channel(1, TODAY.atTime(12, 0)), channel(2, null),
            channel(3, TODAY.atTime(12, 3)));
        List<Channel> telegram = List.of(channel(11, TODAY.atTime(18, 0)), channel(12, TODAY.atTime(17, 0)));
        Channel disabled = channel(13, TODAY.atTime(20, 0));
        List<TelegramDigest> digests = List.of(digest(telegram.get(0), TODAY.atTime(13, 31)),
            digest(telegram.get(1), TODAY.atTime(13, 30)), digest(disabled, TODAY.atTime(14, 0)));
        given(channelReader.findActive(Platform.YOUTUBE)).willReturn(youtube);
        given(channelReader.findActive(Platform.TELEGRAM)).willReturn(telegram);
        given(telegramDigestReader.findByDigestDate(TODAY)).willReturn(digests);
        given(videoReader.countByStatus(VideoStatus.SELECTED)).willReturn(3L);
        given(videoReader.countByStatus(VideoStatus.TRANSCRIBED)).willReturn(2L);
        given(videoReader.countByStatus(VideoStatus.FAILED)).willReturn(1L);
        given(transcriptBacklogMonitor.countOverdue()).willReturn(2L);
        given(geminiDailyQuotaGate.dailyBudget()).willReturn(18);
        given(geminiDailyQuotaGate.attemptsToday()).willReturn(14);

        // when
        ContentStatusResponse status = service.getContentStatus();

        // then
        assertThat(status.video()).isEqualTo(
            new ContentStatusResponse.VideoStatusSummary(3, 2, 2, 1, TODAY.atTime(12, 3)));
        assertThat(status.telegram()).isEqualTo(
            new ContentStatusResponse.TelegramStatusSummary(2, 2, TODAY.atTime(13, 31), TODAY.atTime(18, 0)));
        assertThat(status.gemini()).isEqualTo(new ContentStatusResponse.GeminiQuota(14, 18));
    }

    @Test
    @DisplayName("[채널과 다이제스트가 없으면 시각은 비고, 한도를 넘겨 거절된 Gemini 시도는 쓴 횟수에 넣지 않는다]")
    void getContentStatus_empty() {
        // given
        given(geminiDailyQuotaGate.dailyBudget()).willReturn(18);
        given(geminiDailyQuotaGate.attemptsToday()).willReturn(40);

        // when
        ContentStatusResponse status = service.getContentStatus();

        // then
        assertThat(status.video().lastCollectedAt()).isNull();
        assertThat(status.telegram().lastDigestAt()).isNull();
        assertThat(status.telegram().enabledChannels()).isZero();
        assertThat(status.gemini().used()).isEqualTo(18);
    }

    @Test
    @DisplayName("[결과를 모르는 환불은 요청한 지 5분이 지난 것만 센다]")
    void getCommunityStatus_countsSettledRefundsOnly() {
        // given
        given(feedPostReader.countByHiddenTrue()).willReturn(1L);
        given(feedCommentReader.countByHiddenTrue()).willReturn(4L);
        given(refundReader.countUnresolved(NOW.minusMinutes(5))).willReturn(2L);
        given(notificationReader.findLatestCreatedAt(NotificationType.SCORE_RANKING_GLOBAL))
            .willReturn(Optional.of(TODAY.atTime(8, 30)));

        // when
        CommunityStatusResponse status = service.getCommunityStatus();

        // then
        assertThat(status).isEqualTo(new CommunityStatusResponse(1, 4, 2, TODAY.atTime(8, 30)));
    }

    private static Channel channel(long id, LocalDateTime lastCollectedAt) {
        Channel channel = mock(Channel.class);
        given(channel.getId()).willReturn(id);
        given(channel.getLastCollectedAt()).willReturn(lastCollectedAt);
        return channel;
    }

    private static TelegramDigest digest(Channel channel, LocalDateTime updatedAt) {
        TelegramDigest digest = mock(TelegramDigest.class);
        given(digest.getChannel()).willReturn(channel);
        given(digest.getUpdatedAt()).willReturn(updatedAt);
        return digest;
    }
}
