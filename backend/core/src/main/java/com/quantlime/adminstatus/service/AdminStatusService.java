package com.quantlime.adminstatus.service;

import com.quantlime.adminstatus.dto.response.CommunityStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.GeminiQuota;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.TelegramStatusSummary;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.VideoStatusSummary;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse.GroupStatus;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse.MarketStatus;
import com.quantlime.adminstatus.implement.GeminiQuotaReader;
import com.quantlime.feed.implement.FeedCommentReader;
import com.quantlime.feed.implement.FeedPostReader;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.implement.NotificationReader;
import com.quantlime.payment.implement.RefundReader;
import com.quantlime.score.monitor.ScoreFreshnessMonitor;
import com.quantlime.score.monitor.ScoreGroupFreshness;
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
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 운영 상태 화면의 조회. 영역별로 나눠 한쪽이 느리거나 실패해도 다른 영역은 보이게 한다. 배치 실행 이력은 이미 있는
 * API({@code /api/admin/data/batch/executions})를 화면이 함께 쓴다.
 */
@Service
@RequiredArgsConstructor
public class AdminStatusService {

    // 방금 요청해 응답을 기다리는 환불까지 "결과 모름"으로 세지 않기 위한 여유
    private static final Duration REFUND_SETTLE_TIME = Duration.ofMinutes(5);

    private final ScoreFreshnessMonitor scoreFreshnessMonitor;
    private final StockInvestorTradingReader stockInvestorTradingReader;
    private final TranscriptBacklogMonitor transcriptBacklogMonitor;
    private final VideoReader videoReader;
    private final ChannelReader channelReader;
    private final TelegramDigestReader telegramDigestReader;
    private final GeminiQuotaReader geminiQuotaReader;
    private final FeedPostReader feedPostReader;
    private final FeedCommentReader feedCommentReader;
    private final RefundReader refundReader;
    private final NotificationReader notificationReader;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ScoreStatusResponse getScoreStatus() {
        List<GroupStatus> groups = scoreFreshnessMonitor.measure().stream()
            .map(AdminStatusService::toGroupStatus)
            .toList();
        return new ScoreStatusResponse(groups, stockInvestorTradingReader.findLatestTradeDate().orElse(null));
    }

    @Transactional(readOnly = true)
    public ContentStatusResponse getContentStatus() {
        return new ContentStatusResponse(videoStatus(), telegramStatus(),
            new GeminiQuota(geminiQuotaReader.used(), geminiQuotaReader.budget()));
    }

    @Transactional(readOnly = true)
    public CommunityStatusResponse getCommunityStatus() {
        return new CommunityStatusResponse(
            feedPostReader.countByHiddenTrue(),
            feedCommentReader.countByHiddenTrue(),
            refundReader.countUnresolved(LocalDateTime.now(clock).minus(REFUND_SETTLE_TIME)),
            notificationReader.findLatestCreatedAt(NotificationType.SCORE_RANKING_GLOBAL).orElse(null));
    }

    private VideoStatusSummary videoStatus() {
        return new VideoStatusSummary(
            videoReader.countByStatus(VideoStatus.SELECTED),
            transcriptBacklogMonitor.countOverdue(),
            videoReader.countByStatus(VideoStatus.TRANSCRIBED),
            videoReader.countByStatus(VideoStatus.FAILED),
            latest(channelReader.findActive(Platform.YOUTUBE), Channel::getLastCollectedAt));
    }

    private TelegramStatusSummary telegramStatus() {
        List<Channel> channels = channelReader.findActive(Platform.TELEGRAM);
        // 오늘 만들고 나서 꺼진 채널의 다이제스트까지 세면 "4곳 중 5곳"이 된다
        Set<Long> enabledIds = channels.stream().map(Channel::getId).collect(Collectors.toSet());
        List<TelegramDigest> digests = telegramDigestReader.findByDigestDate(LocalDate.now(clock)).stream()
            .filter(digest -> enabledIds.contains(digest.getChannel().getId()))
            .toList();
        return new TelegramStatusSummary(channels.size(), digests.size(),
            latest(digests, TelegramDigest::getUpdatedAt), latest(channels, Channel::getLastCollectedAt));
    }

    private static <T> @Nullable LocalDateTime latest(Collection<T> items,
        Function<T, @Nullable LocalDateTime> time) {
        return items.stream().map(time).filter(Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);
    }

    private static GroupStatus toGroupStatus(ScoreGroupFreshness freshness) {
        List<MarketStatus> markets = freshness.markets().stream()
            .map(market -> new MarketStatus(market.market().name(), market.scoredStocks(), market.targetStocks()))
            .toList();
        return new GroupStatus(freshness.group().name(), freshness.latestDate(), freshness.expectedDate(),
            freshness.overdue(), freshness.normalizedStocks(), markets);
    }
}
