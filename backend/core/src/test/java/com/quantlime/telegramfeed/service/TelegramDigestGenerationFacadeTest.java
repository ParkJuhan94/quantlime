package com.quantlime.telegramfeed.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.common.exception.NotFoundException;
import com.quantlime.common.lock.RedisLockService;
import com.quantlime.infra.python.PythonEngineClient;
import com.quantlime.infra.python.dto.SummarizeApiRequest;
import com.quantlime.infra.python.dto.SummarizeApiResponse;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import com.quantlime.telegramfeed.domain.TelegramDigest;
import com.quantlime.telegramfeed.domain.TelegramPost;
import com.quantlime.telegramfeed.domain.TelegramPostStatus;
import com.quantlime.telegramfeed.dto.TelegramDigestGenerateResult;
import com.quantlime.telegramfeed.event.TelegramDigestGenerationRequestedEvent;
import com.quantlime.telegramfeed.implement.TelegramDigestAppender;
import com.quantlime.telegramfeed.implement.TelegramDigestGenerator;
import com.quantlime.telegramfeed.implement.TelegramDigestReader;
import com.quantlime.telegramfeed.implement.TelegramPostReader;
import com.quantlime.telegramfeed.scheduler.TelegramDigestGenerationScheduler;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.Platform;
import com.quantlime.videofeed.domain.TelegramFilterConfig;
import com.quantlime.videofeed.implement.ChannelReader;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 2026-09-30 카프카 다도메인 확장 Phase 4 이후: {@code publishAll}/{@code
 * runAllExclusively}는 채널마다 이벤트를 발행만 하므로 여기서는 "발행 건수/
 * 대상"만 검증한다. 실제 생성 로직(글 결합·스킵·Gemini 호출)과 그 실패
 * 전파는 {@code generateForChannel(Long, LocalDate)}(Kafka 컨슈머가 호출)
 * 쪽에서 검증한다 - 이전엔 순차 루프 안에서 예외를 삼켜 장애를 격리했지만,
 * 이제는 이 메서드가 예외를 그대로 던져야 Kafka 재시도/DLT가 동작한다.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class TelegramDigestGenerationFacadeTest {

    @Mock
    private RedisLockService redisLockService;

    @Mock
    private ChannelReader channelReader;

    @Mock
    private TelegramPostReader telegramPostReader;

    @Mock
    private PythonEngineClient pythonEngineClient;

    @Mock
    private TelegramDigestAppender telegramDigestAppender;

    @Mock
    private TelegramDigestReader telegramDigestReader;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private TelegramDigestGenerationFacade telegramDigestGenerationFacade;

    // 대상 선정·저장(service)과 엔진 호출(implement)을 함께 검증한다 - 엔진 클라이언트만 mock.
    @BeforeEach
    void setUpService() {
        telegramDigestGenerationFacade = new TelegramDigestGenerationFacade(
            redisLockService, channelReader, telegramPostReader,
            new TelegramDigestGenerator(pythonEngineClient), telegramDigestAppender, telegramDigestReader, eventPublisher,
            Clock.systemDefaultZone());
    }

    private Channel channelOf(Long id, String handle) {
        Channel channel = Channel.ofTelegram(handle, "테스트 채널", 30,
            new TelegramFilterConfig(300, List.of()));
        ReflectionTestUtils.setField(channel, "id", id);
        return channel;
    }

    private TelegramPost postOf(Channel channel, long messageId, String content, LocalDateTime publishedAt) {
        return TelegramPost.of(channel, channel.getExternalChannelId() + "/" + messageId, messageId, content,
            publishedAt, 100L, LocalDateTime.now(), false);
    }

    @Test
    @DisplayName("[publishAll은 활성화된 채널마다 오늘 날짜로 다이제스트 생성 이벤트를 발행하고 채널 수를 반환한다]")
    void publishAll_publishesOneEventPerEnabledChannel() {
        // given
        Channel channel1 = channelOf(1L, "insidertracking");
        Channel channel2 = channelOf(2L, "donmaek");
        given(channelReader.findActive(Platform.TELEGRAM))
            .willReturn(List.of(channel1, channel2));

        // when
        int count = telegramDigestGenerationFacade.publishAll();

        // then
        assertThat(count).isEqualTo(2);
        verify(eventPublisher).publishEvent(new TelegramDigestGenerationRequestedEvent(1L, LocalDate.now()));
        verify(eventPublisher).publishEvent(new TelegramDigestGenerationRequestedEvent(2L, LocalDate.now()));
    }

    // 둘이 어긋나면 정상이었던 날도 누락으로 오인해 전날 다이제스트를 매번 다시 만들거나, 반대로 누락을 놓친다.
    @Test
    @DisplayName("[누락 판정 기준 시각은 스케줄러의 그날 마지막 회차와 같다]")
    void lastDailyRun_matchesLastScheduledRun() throws NoSuchMethodException {
        // given
        Method run = TelegramDigestGenerationScheduler.class.getMethod("run");
        LocalDateTime endOfDay = LocalDate.of(2026, 12, 22).atTime(LocalTime.MAX);

        // when
        LocalTime lastScheduledRun = Arrays.stream(run.getAnnotationsByType(Scheduled.class))
            .map(scheduled -> CronExpression.parse(scheduled.cron()))
            .flatMap(cron -> Stream.iterate(cron.next(endOfDay.minusDays(1)),
                next -> !next.isAfter(endOfDay), cron::next))
            .map(LocalDateTime::toLocalTime)
            .max(Comparator.naturalOrder())
            .orElseThrow();

        // then
        assertThat(lastScheduledRun).isEqualTo(TelegramDigestGenerationFacade.LAST_DAILY_RUN);
    }

    @Test
    @DisplayName("[전날 마지막 회차(20:05) 전에 수집됐는데 다이제스트에 반영되지 못한 글이 있으면 전날 날짜로도 다시 발행한다]")
    void publishAll_lastRunMissedYesterday_republishesYesterday() {
        // given
        Channel channel = channelOf(1L, "insidertracking");
        LocalDate yesterday = LocalDate.now().minusDays(1);
        TelegramDigest digest = TelegramDigest.of(channel, yesterday, "gemini", "{}", 10, 10);
        LocalDateTime updatedAt = yesterday.atTime(13, 31);
        ReflectionTestUtils.setField(digest, "updatedAt", updatedAt);
        given(channelReader.findActive(Platform.TELEGRAM)).willReturn(List.of(channel));
        given(telegramDigestReader.findByChannelAndDigestDate(channel, yesterday)).willReturn(Optional.of(digest));
        given(telegramPostReader.existsCollectedBetween(channel, TelegramPostStatus.SELECTED,
            yesterday.atStartOfDay(), yesterday.plusDays(1).atStartOfDay(), updatedAt, yesterday.atTime(20, 5)))
            .willReturn(true);

        // when
        int count = telegramDigestGenerationFacade.publishAll();

        // then
        assertThat(count).isEqualTo(1);
        verify(eventPublisher).publishEvent(new TelegramDigestGenerationRequestedEvent(1L, LocalDate.now()));
        verify(eventPublisher).publishEvent(new TelegramDigestGenerationRequestedEvent(1L, yesterday));
    }

    @Test
    @DisplayName("[전날 다이제스트가 마지막 회차 이후에 갱신됐으면 전날은 다시 만들지 않는다(Gemini 쿼터 보호)]")
    void publishAll_lastRunSucceededYesterday_doesNotRepublish() {
        // given
        Channel channel = channelOf(1L, "insidertracking");
        LocalDate yesterday = LocalDate.now().minusDays(1);
        TelegramDigest digest = TelegramDigest.of(channel, yesterday, "gemini", "{}", 10, 10);
        ReflectionTestUtils.setField(digest, "updatedAt", yesterday.atTime(20, 31));
        given(channelReader.findActive(Platform.TELEGRAM)).willReturn(List.of(channel));
        given(telegramDigestReader.findByChannelAndDigestDate(channel, yesterday)).willReturn(Optional.of(digest));

        // when
        telegramDigestGenerationFacade.publishAll();

        // then
        verify(eventPublisher, never()).publishEvent(new TelegramDigestGenerationRequestedEvent(1L, yesterday));
        verify(telegramPostReader, never()).existsCollectedBetween(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("[runAllExclusively는 락 획득에 실패하면 배치를 실행하지 않고 빈 Optional을 반환한다]")
    void runAllExclusively_whenLockNotAcquired_skipsBatch() {
        // given
        given(redisLockService.runExclusively(any(), any(), any())).willReturn(Optional.empty());

        // when
        Optional<Integer> result = telegramDigestGenerationFacade.runAllExclusively();

        // then
        assertThat(result).isEmpty();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("[runAllExclusively는 락을 획득하면 publishAll 결과(발행 건수)를 감싼 Optional을 반환한다]")
    void runAllExclusively_whenLockAcquired_returnsPublishedCount() {
        // given
        Channel channel = channelOf(1L, "insidertracking");
        given(channelReader.findActive(Platform.TELEGRAM))
            .willReturn(List.of(channel));
        given(redisLockService.runExclusively(any(), any(), any())).willAnswer(invocation -> {
            Supplier<Integer> task = invocation.getArgument(2);
            return Optional.of(task.get());
        });

        // when
        Optional<Integer> result = telegramDigestGenerationFacade.runAllExclusively();

        // then
        assertThat(result).contains(1);
    }

    @Test
    @DisplayName("[generateForChannel - 그날 SELECTED된 글이 여러 건이면 발행시각순으로 구분선(---)을 넣어 합쳐 한 번의 요약 호출로 다이제스트를 생성한다]")
    void generateForChannel_multiplePostsSameDay_combinesInPublishedOrderAndGeneratesOneDigest() {
        // given
        Channel channel = channelOf(1L, "insidertracking");
        LocalDate today = LocalDate.now();
        given(channelReader.findById(1L)).willReturn(Optional.of(channel));
        TelegramPost earlier = postOf(channel, 1L, "아침 게시글", LocalDateTime.of(2026, 8, 15, 8, 0));
        TelegramPost later = postOf(channel, 2L, "오후 게시글", LocalDateTime.of(2026, 8, 15, 14, 0));
        given(telegramPostReader.findPublishedBetween(
            eq(channel), eq(TelegramPostStatus.SELECTED), any(), any()))
            .willReturn(List.of(later, earlier));
        SummarizeApiResponse response = new SummarizeApiResponse(
            "오늘의 요약", List.of(), List.of(), List.of(), "고지", "gemini-3.5-flash-lite", 100, 50);
        given(pythonEngineClient.summarize(
            new SummarizeApiRequest(null, "테스트 채널", "아침 게시글\n\n---\n\n오후 게시글", "telegram")))
            .willReturn(response);

        // when
        TelegramDigestGenerateResult result = telegramDigestGenerationFacade.generateForChannel(1L, today);

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.sourcePostCount()).isEqualTo(2);
        verify(telegramDigestAppender).persistResult(eq(channel), eq(today), eq(response));
    }

    @Test
    @DisplayName("[generateForChannel - 그날 SELECTED된 글이 없으면 요약을 호출하지 않고 스킵 결과를 반환한다]")
    void generateForChannel_noEligiblePosts_skipsWithoutCallingSummarize() {
        // given
        Channel channel = channelOf(1L, "insidertracking");
        LocalDate today = LocalDate.now();
        given(channelReader.findById(1L)).willReturn(Optional.of(channel));
        given(telegramPostReader.findPublishedBetween(
            eq(channel), eq(TelegramPostStatus.SELECTED), any(), any()))
            .willReturn(List.of());

        // when
        TelegramDigestGenerateResult result = telegramDigestGenerationFacade.generateForChannel(1L, today);

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.reason()).isEqualTo("NO_ELIGIBLE_POSTS");
        verifyNoInteractions(pythonEngineClient, telegramDigestAppender);
    }

    @Test
    @DisplayName("[generateForChannel - 존재하지 않는 채널이면 NotFoundException을 던진다]")
    void generateForChannel_channelNotFound_throws() {
        // given
        given(channelReader.findById(99L)).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> telegramDigestGenerationFacade.generateForChannel(99L, LocalDate.now()))
            .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("[generateForChannel - Gemini 일일 예산이 소진돼 부르지 않았으면 던지지 않고 다음 회차로 미룬다(재시도·DLT 없음)]")
    void generateForChannel_dailyQuotaExceeded_defers() {
        // given
        Channel channel = channelOf(1L, "quota");
        given(channelReader.findById(1L)).willReturn(Optional.of(channel));
        given(telegramPostReader.findPublishedBetween(
            eq(channel), eq(TelegramPostStatus.SELECTED), any(), any()))
            .willReturn(List.of(postOf(channel, 1L, "본문", LocalDateTime.now())));
        given(pythonEngineClient.summarize(any()))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SUMMARY_DAILY_QUOTA_EXCEEDED));

        // when
        TelegramDigestGenerateResult result = telegramDigestGenerationFacade.generateForChannel(1L, LocalDate.now());

        // then: 다이제스트를 건드리지 않아야 다음 날 missedLastRun이 밀린 회차를 알아본다
        assertThat(result.success()).isFalse();
        assertThat(result.reason()).isEqualTo("DAILY_QUOTA_EXCEEDED");
        verifyNoInteractions(telegramDigestAppender);
    }

    @Test
    @DisplayName("[generateForChannel - 요약 생성 실패는 흡수하지 않고 그대로 던져 Kafka 재시도/DLT가 처리하게 한다]")
    void generateForChannel_summarizeFails_propagatesException() {
        // given
        Channel channel = channelOf(1L, "failing");
        given(channelReader.findById(1L)).willReturn(Optional.of(channel));
        given(telegramPostReader.findPublishedBetween(
            eq(channel), eq(TelegramPostStatus.SELECTED), any(), any()))
            .willReturn(List.of(postOf(channel, 1L, "본문", LocalDateTime.now())));
        given(pythonEngineClient.summarize(new SummarizeApiRequest(null, "테스트 채널", "본문", "telegram")))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SUMMARY_GENERATION_FAILED));

        // when & then
        assertThatThrownBy(() -> telegramDigestGenerationFacade.generateForChannel(1L, LocalDate.now()))
            .isInstanceOf(ExternalApiException.class);
        verifyNoInteractions(telegramDigestAppender);
    }
}
