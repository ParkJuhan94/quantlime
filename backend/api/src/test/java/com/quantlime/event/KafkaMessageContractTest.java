package com.quantlime.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.event.envelope.DomainEventEnvelope;
import com.quantlime.event.market.PriceRefreshRequestedMessage;
import com.quantlime.event.payment.PaymentWebhookReceivedMessage;
import com.quantlime.event.score.QuadrantAlertRequestedMessage;
import com.quantlime.event.subscription.SubscriptionRenewalDueMessage;
import com.quantlime.event.telegramfeed.TelegramDigestGenerationRequestedMessage;
import com.quantlime.event.videofeed.VideoSelectedMessage;
import com.quantlime.event.videofeed.VideoTranscribedMessage;
import com.quantlime.support.ApiTestSupport;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

/**
 * 모든 Kafka 메시지 타입이 <b>실제 애플리케이션 설정(application.yml의 직렬화기/역직렬화기/trusted
 * packages)</b>으로 왕복(직렬화 → 역직렬화)되는지 브로커 없이 검증한다(2026-10-01, Kafka 점검).
 *
 * <p>2026-09-30 {@code com.quantlime.event.payment} 패키지를 trusted packages에 추가하지 않아 컨슈머가
 * 메시지를 하나도 소비하지 못한 사고가 있었다 - 자동화 테스트가 아니라 라이브 호출 중에야 발견됐고,
 * 그때는 DLT 알림도 없었다. 새 메시지 타입이 추가되면 {@link #samples()}에도 추가하도록 아래 스캔
 * 테스트가 강제하므로, 새 패키지를 trusted packages에 빠뜨리면 CI에서 실패한다.
 *
 * <p>{@code LocalDate}/{@code Instant}/{@code UUID} 필드가 손실 없이 왕복되는지도 함께 확인한다.
 */
@Tag("integration")
class KafkaMessageContractTest extends ApiTestSupport {

    // Spring Kafka JacksonJsonSerializer가 붙이고 JacksonJsonDeserializer가 읽는 타입 헤더
    // (AbstractJavaTypeMapper.DEFAULT_CLASSID_FIELD_NAME). 이름을 직접 적어 두어야
    // 상수 값이 바뀌었을 때 이 테스트가 그 변화를 잡는다.
    private static final String TYPE_ID_HEADER = "__TypeId__";

    @Autowired
    private KafkaProperties kafkaProperties;

    // 새 DomainEventEnvelope 구현체(= Kafka 메시지)를 추가하면 여기에 샘플을 추가한다.
    private static List<Object> samples() {
        return List.of(
            VideoSelectedMessage.of(1L),
            VideoTranscribedMessage.of(2L),
            new PriceRefreshRequestedMessage(UUID.randomUUID(), Instant.now(), 1,
                "run-1", "005930", "domestic", LocalDate.of(2026, 9, 30)),
            // latestScoreDate는 nullable(스냅샷에 값이 없는 종목)
            new PriceRefreshRequestedMessage(UUID.randomUUID(), Instant.now(), 1,
                "run-1", "AAPL", "overseas", null),
            SubscriptionRenewalDueMessage.of(3L),
            SubscriptionRenewalDueMessage.of(3L, LocalDate.of(2026, 10, 31)),
            PaymentWebhookReceivedMessage.of("hash-1", "{\"eventType\":\"X\"}"),
            TelegramDigestGenerationRequestedMessage.of(4L, LocalDate.of(2026, 9, 30)),
            QuadrantAlertRequestedMessage.of(5L));
    }

    private static final UUID GOLDEN_EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    // 나노초까지 넣어 시간 정밀도·표기 변화도 잡는다
    private static final Instant GOLDEN_OCCURRED_AT = Instant.parse("2026-09-30T06:00:00.123456789Z");

    /**
     * 날짜 필드의 와이어 표기. 프로듀서는 Spring Kafka의 자체 매퍼(Boot ObjectMapper가 아님)를 쓴다.
     * <ul>
     *   <li>{@link #ISO}: 지금(Jackson 3, 2026-12~) 쓰는 표기. {@code JacksonMapperUtils.enhancedJsonMapper}의
     *       기본값이라 API·outbox JSON과 같다.</li>
     *   <li>{@link #LEGACY_NUMERIC}: Jackson 2 시절({@code JacksonUtils.enhancedObjectMapper}) 표기.
     *       Instant는 "초.나노초" 숫자, LocalDate는 [년,월,일] 배열. 배포 순간 브로커(토픽·DLT)에 남아
     *       있을 수 있어 읽기만 계속 검증한다.</li>
     * </ul>
     */
    private enum WireFormat {
        ISO("\"occurredAt\":\"2026-09-30T06:00:00.123456789Z\""),
        LEGACY_NUMERIC("\"occurredAt\":1790748000.123456789");

        private final String occurredAtToken;

        WireFormat(String occurredAtToken) {
            this.occurredAtToken = occurredAtToken;
        }

        private String date(int year, int month, int day) {
            return this == ISO
                ? "\"%04d-%02d-%02d\"".formatted(year, month, day)
                : "[%d,%d,%d]".formatted(year, month, day);
        }

        private String envelopeJson(String bodyFields) {
            return "{\"eventId\":\"00000000-0000-0000-0000-000000000001\","
                + occurredAtToken + ",\"version\":1," + bodyFields + "}";
        }
    }

    /**
     * 메시지 타입별 고정 샘플과 그 실제 직렬화 결과(골든). 두 표기 모두 실제 출력에서 만들었다
     * (LEGACY_NUMERIC은 Boot 3.5.16 + Jackson 2, ISO는 Boot 4.1.3 + Jackson 3).
     *
     * <p>왕복 테스트는 직렬화기와 역직렬화기가 함께 바뀌면 포맷이 달라져도 통과한다. 그런데 배포 순간
     * 브로커(토픽·DLT)에는 이전 버전이 쓴 메시지가 남아 있다. 그래서 (1) 지금 쓰는 JSON이 골든과 같은지,
     * (2) 골든 바이트를 지금 설정으로 읽을 수 있는지를 따로 본다(2026-12-04, Boot 4 이전 0b 1단계).
     * 이 테스트가 깨지면 골든을 고치기 전에, 남아 있는 옛 메시지를 새 코드가 읽을 수 있는지부터 확인할 것.
     */
    private static List<GoldenMessage> goldenMessages(WireFormat f) {
        return List.of(
            new GoldenMessage(new VideoSelectedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1, 1L),
                f.envelopeJson("\"videoId\":1")),
            new GoldenMessage(new VideoTranscribedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1, 2L),
                f.envelopeJson("\"videoId\":2")),
            new GoldenMessage(new PriceRefreshRequestedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1,
                "run-1", "005930", "domestic", LocalDate.of(2026, 9, 30)),
                f.envelopeJson("\"runId\":\"run-1\",\"stockCode\":\"005930\",\"peerGroup\":\"domestic\","
                    + "\"latestScoreDate\":" + f.date(2026, 9, 30))),
            new GoldenMessage(new PriceRefreshRequestedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1,
                "run-1", "AAPL", "overseas", null),
                f.envelopeJson("\"runId\":\"run-1\",\"stockCode\":\"AAPL\",\"peerGroup\":\"overseas\","
                    + "\"latestScoreDate\":null")),
            new GoldenMessage(new SubscriptionRenewalDueMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1,
                3L, LocalDate.of(2026, 10, 31)),
                f.envelopeJson("\"subscriptionId\":3,\"billingDate\":" + f.date(2026, 10, 31))),
            new GoldenMessage(new PaymentWebhookReceivedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1,
                "hash-1", "{\"eventType\":\"X\"}"),
                f.envelopeJson("\"payloadHash\":\"hash-1\",\"payload\":\"{\\\"eventType\\\":\\\"X\\\"}\"")),
            new GoldenMessage(new TelegramDigestGenerationRequestedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1,
                4L, LocalDate.of(2026, 9, 30)),
                f.envelopeJson("\"channelId\":4,\"date\":" + f.date(2026, 9, 30))),
            new GoldenMessage(new QuadrantAlertRequestedMessage(GOLDEN_EVENT_ID, GOLDEN_OCCURRED_AT, 1, 5L),
                f.envelopeJson("\"userId\":5")));
    }

    private record GoldenMessage(Object sample, String json) {
    }

    private Object roundTrip(Object message) {
        JacksonJsonSerializer<Object> serializer = new JacksonJsonSerializer<>();
        serializer.configure(kafkaProperties.buildProducerProperties(), false);
        ErrorHandlingDeserializer<Object> deserializer = new ErrorHandlingDeserializer<>();
        deserializer.configure(kafkaProperties.buildConsumerProperties(), false);

        Headers headers = new RecordHeaders();
        byte[] bytes = serializer.serialize("contract-test-topic", headers, message);
        return deserializer.deserialize("contract-test-topic", headers, bytes);
    }

    @Test
    @DisplayName("[모든 메시지 타입이 실제 직렬화/역직렬화 설정(trusted packages 포함)으로 손실 없이 왕복된다]")
    void everyMessageTypeRoundTripsThroughProductionConfig() {
        for (Object sample : samples()) {
            // ErrorHandlingDeserializer는 실패 시 예외 대신 null을 돌려주고 헤더에 예외를 남긴다.
            assertThat(roundTrip(sample))
                .as("%s 왕복 - 실패했다면 trusted packages에 해당 패키지가 있는지 확인", sample.getClass().getSimpleName())
                .isEqualTo(sample);
        }
    }

    @Test
    @DisplayName("[DomainEventEnvelope을 구현한 모든 메시지 타입이 샘플에 포함돼 있다 - 새 타입을 추가하고 계약 테스트를 빠뜨리지 못하게 한다]")
    void samplesCoverEveryMessageType() {
        // given
        Set<String> declared = declaredMessageTypes();

        // when
        Set<String> covered = samples().stream().map(s -> s.getClass().getName()).collect(Collectors.toSet());

        // then - 스캔이 아무것도 못 찾아 조용히 통과하는 일을 막는 하한(현재 6종)
        assertThat(declared).hasSizeGreaterThanOrEqualTo(6);
        assertThat(covered).containsAll(declared);
    }

    @Test
    @DisplayName("[모든 메시지 타입의 와이어 JSON이 골든과 같고, 타입 헤더가 클래스 이름이다]")
    void everyMessageTypeSerializesToGoldenJson() throws Exception {
        JacksonJsonSerializer<Object> serializer = new JacksonJsonSerializer<>();
        serializer.configure(kafkaProperties.buildProducerProperties(), false);

        for (GoldenMessage golden : goldenMessages(WireFormat.ISO)) {
            // when
            Headers headers = new RecordHeaders();
            byte[] bytes = serializer.serialize("contract-test-topic", headers, golden.sample());

            // then
            String name = golden.sample().getClass().getSimpleName();
            String actualJson = new String(bytes, StandardCharsets.UTF_8);
            JSONAssert.assertEquals(name, golden.json(), actualJson, JSONCompareMode.STRICT);
            // JSONAssert는 숫자를 double로 비교해 나노초 손실을 못 잡으므로 원문 토큰을 따로 본다
            assertThat(actualJson).as("%s occurredAt 원문", name).contains(WireFormat.ISO.occurredAtToken);
            assertThat(new String(headers.lastHeader(TYPE_ID_HEADER).value(), StandardCharsets.UTF_8))
                .as("%s 타입 헤더", name)
                .isEqualTo(golden.sample().getClass().getName());
        }
    }

    @Test
    @DisplayName("[지금 표기와 이전 버전 표기(배포 순간 브로커에 남은 메시지)의 골든을 모두 같은 값으로 읽는다]")
    void everyGoldenMessageDeserializesWithProductionConfig() {
        ErrorHandlingDeserializer<Object> deserializer = new ErrorHandlingDeserializer<>();
        deserializer.configure(kafkaProperties.buildConsumerProperties(), false);

        for (WireFormat format : WireFormat.values()) {
            for (GoldenMessage golden : goldenMessages(format)) {
                // given - 프로듀서가 남긴 헤더와 바이트
                Headers headers = new RecordHeaders();
                headers.add(TYPE_ID_HEADER, golden.sample().getClass().getName().getBytes(StandardCharsets.UTF_8));

                // when
                Object actual = deserializer.deserialize("contract-test-topic", headers,
                    golden.json().getBytes(StandardCharsets.UTF_8));

                // then
                assertThat(actual).as("%s %s 골든 읽기", format, golden.sample().getClass().getSimpleName())
                    .isEqualTo(golden.sample());
            }
        }
    }

    @Test
    @DisplayName("[모든 메시지 타입에 골든이 있다]")
    void goldenMessagesCoverEveryMessageType() {
        Set<String> covered = goldenMessages(WireFormat.ISO).stream()
            .map(g -> g.sample().getClass().getName())
            .collect(Collectors.toSet());

        assertThat(covered).containsAll(declaredMessageTypes());
    }

    private static Set<String> declaredMessageTypes() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(DomainEventEnvelope.class));
        return scanner.findCandidateComponents("com.quantlime.event").stream()
            .map(BeanDefinition::getBeanClassName)
            .collect(Collectors.toSet());
    }
}
