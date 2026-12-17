package com.quantlime.auth.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.quantlime.auth.jwt.JwtConfig;
import com.quantlime.auth.jwt.JwtProperties;
import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.common.config.SimpleBrokerConfig;
import com.quantlime.common.config.WebSocketConfig;
import com.quantlime.user.domain.UserRole;
import java.lang.reflect.Type;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.tomcat.websocket.server.WsSci;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.ConnectionLostException;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * 실제 웹소켓 연결로 ADMIN 검사를 확인한다. DB·Kafka가 필요 없어 전체 앱 대신 웹소켓 설정만 올린다
 * (전체 컨텍스트를 하나 더 늘리지 않기 위해서다 - MockedServicesApiTestSupport 주석 참고).
 */
@Tag("integration")
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    classes = StompAdminAuthInterceptorTest.WebSocketOnlyConfig.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "jwt.secret=test-jwt-secret-key-for-integration-test-must-be-long-enough-1234567890",
        "jwt.access-token-validity=1800000",
        "jwt.refresh-token-validity=1209600000"
    })
class StompAdminAuthInterceptorTest {

    private static final String TOPIC = "/topic/price.005930";

    @Configuration
    @EnableWebMvc
    @Import({WebSocketConfig.class, SimpleBrokerConfig.class, StompAdminAuthInterceptor.class,
        JwtConfig.class, JwtTokenProvider.class})
    static class WebSocketOnlyConfig {

        @Bean
        TomcatServletWebServerFactory webServerFactory() {
            TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
            // 자동 구성을 쓰지 않으므로 Tomcat의 웹소켓 지원을 직접 켠다
            factory.addContextCustomizers(context -> context.addServletContainerInitializer(new WsSci(), null));
            return factory;
        }

        @Bean
        DispatcherServlet dispatcherServlet() {
            return new DispatcherServlet();
        }
    }

    @Autowired
    private Environment environment;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    private WebSocketStompClient client;

    @BeforeEach
    void setUp() {
        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new StringMessageConverter());
    }

    @AfterEach
    void tearDown() {
        client.stop();
    }

    @Test
    @DisplayName("[ADMIN 토큰으로 연결하면 시세 토픽을 구독해 메시지를 받는다]")
    void admin_receivesPrice() throws Exception {
        // given
        StompSession session = connect(jwtTokenProvider.createAccessToken(1L, UserRole.ADMIN)).get(5, TimeUnit.SECONDS);
        BlockingQueue<String> received = new LinkedBlockingQueue<>();
        session.subscribe(TOPIC, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return String.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                received.add((String) payload);
            }
        });

        // when: 구독 등록이 끝나는 시점을 알 수 없어 받을 때까지 다시 보낸다
        String message = null;
        for (int i = 0; i < 50 && message == null; i++) {
            messagingTemplate.convertAndSend(TOPIC, "71400");
            message = received.poll(100, TimeUnit.MILLISECONDS);
        }

        // then
        assertThat(message).contains("71400");
    }

    @Test
    @DisplayName("[토큰이 없거나 일반 사용자·리프레시·만료·위조 토큰이면 연결을 거부하고 ERROR 로그를 남기지 않는다]")
    void notAdmin_isRejectedQuietly(CapturedOutput output) {
        JwtTokenProvider expiredIssuer =
            new JwtTokenProvider(new JwtProperties(jwtProperties.getSecret(), -1_000, -1_000));

        assertRejected(null);
        assertRejected(jwtTokenProvider.createAccessToken(1L, UserRole.USER));
        assertRejected(jwtTokenProvider.createRefreshToken(1L));
        assertRejected(expiredIssuer.createAccessToken(1L, UserRole.ADMIN));
        assertRejected("not-a-jwt");

        // 운영 Loki 알림이 ERROR 로그 건수로 울리므로 거부가 ERROR로 남으면 안 된다
        assertThat(output.getAll()).doesNotContain(" ERROR ");
    }

    // 웹소켓은 열리고 STOMP 단계에서 서버가 세션을 닫아야 거부다 - HTTP 500이나 무응답(시간 초과)은 통과시키지 않는다
    private void assertRejected(String token) {
        assertThatThrownBy(() -> connect(token).get(5, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class)
            .hasCauseInstanceOf(ConnectionLostException.class);
    }

    private CompletableFuture<StompSession> connect(String token) {
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }
        return client.connectAsync("ws://localhost:" + environment.getProperty("local.server.port") + "/ws/stocks/websocket",
            new WebSocketHttpHeaders(), connectHeaders, new StompSessionHandlerAdapter() {
            });
    }
}
