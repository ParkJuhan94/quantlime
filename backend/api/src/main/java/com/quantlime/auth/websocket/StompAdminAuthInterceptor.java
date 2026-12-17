package com.quantlime.auth.websocket;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.auth.jwt.JwtTokenProvider.ParsedToken;
import com.quantlime.common.exception.UnauthorizedException;
import com.quantlime.user.domain.UserRole;
import java.security.Principal;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

/**
 * 실시간 시세 웹소켓을 ADMIN만 쓰게 막는다. 토스증권 Open API 약관(제5조 3항)이 시세의 제3자 제공을 금지해
 * REST 시세와 같은 기준을 적용한다(2026-12-17 결정).
 *
 * <p>HTTP 경로({@code /ws/**})가 아니라 STOMP 프레임에서 검사하는 이유: SockJS 연결 요청에는
 * {@code Authorization} 헤더를 실을 수 없어 SecurityConfig로는 관리자 연결까지 막힌다.
 *
 * <p>거부할 때 예외를 던지지 않고 ERROR 프레임을 직접 보낸다. 예외로 거부하면 Spring의
 * StompSubProtocolHandler가 건마다 ERROR 로그를 남기는데, 재연결을 5초마다 반복하는 클라이언트 하나만 있어도
 * 운영 로그 알림(10분에 5건 초과)이 울린다. ERROR 프레임을 보내면 Spring이 세션을 닫는다.
 *
 * <p>토큰은 CONNECT 때 한 번만 검사한다 - 연결된 뒤 토큰이 만료돼도 그 연결은 끊길 때까지 유지된다.
 */
@Slf4j
@Component
public class StompAdminAuthInterceptor implements ChannelInterceptor {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final GrantedAuthority ADMIN_AUTHORITY =
        new SimpleGrantedAuthority("ROLE_" + UserRole.ADMIN.name());

    private final JwtTokenProvider jwtTokenProvider;
    // 채널 빈은 WebSocketConfig(이 인터셉터를 등록하는 쪽)를 거쳐 만들어지므로 바로 주입하면 순환 참조가 된다.
    private final ObjectProvider<MessageChannel> clientOutboundChannel;

    public StompAdminAuthInterceptor(
        JwtTokenProvider jwtTokenProvider,
        @Qualifier("clientOutboundChannel") ObjectProvider<MessageChannel> clientOutboundChannel) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.clientOutboundChannel = clientOutboundChannel;
    }

    @Override
    @Nullable
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        // 명령이 없는 메시지는 하트비트, DISCONNECT는 세션 종료 시 Spring이 직접 만들기도 하는 프레임이다.
        if (accessor == null || accessor.getCommand() == null || accessor.getCommand() == StompCommand.DISCONNECT) {
            return message;
        }
        if (accessor.getCommand() == StompCommand.CONNECT || accessor.getCommand() == StompCommand.STOMP) {
            Authentication admin = authenticateAdmin(accessor.getFirstNativeHeader(AUTHORIZATION_HEADER));
            if (admin == null) {
                return reject(accessor);
            }
            accessor.setUser(admin);
            return message;
        }
        return isAdmin(accessor.getUser()) ? message : reject(accessor);
    }

    @Nullable
    private Authentication authenticateAdmin(@Nullable String header) {
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        try {
            ParsedToken token = jwtTokenProvider.parseToken(header.substring(BEARER_PREFIX.length()));
            // 리프레시 토큰은 재발급 전용이다(JwtAuthenticationFilter와 같은 기준).
            if (token.isRefreshToken() || token.role() != UserRole.ADMIN) {
                return null;
            }
            return new UsernamePasswordAuthenticationToken(token.userId(), null, List.of(ADMIN_AUTHORITY));
        } catch (UnauthorizedException e) {
            return null;
        }
    }

    private boolean isAdmin(@Nullable Principal user) {
        return user instanceof Authentication authentication
            && authentication.getAuthorities().contains(ADMIN_AUTHORITY);
    }

    @Nullable
    private Message<?> reject(StompHeaderAccessor rejected) {
        log.debug("시세 웹소켓 거부(ADMIN 아님): command={}, sessionId={}", rejected.getCommand(), rejected.getSessionId());
        StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
        error.setSessionId(rejected.getSessionId());
        error.setMessage("Access denied");
        clientOutboundChannel.getObject()
            .send(MessageBuilder.createMessage(new byte[0], error.getMessageHeaders()));
        return null;
    }
}
