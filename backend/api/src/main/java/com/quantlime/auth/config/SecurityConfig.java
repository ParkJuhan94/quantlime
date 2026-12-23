package com.quantlime.auth.config;

import com.quantlime.auth.exception.AuthErrorCode;
import com.quantlime.auth.filter.JwtAuthenticationFilter;
import com.quantlime.auth.filter.SyncApiKeyAuthenticationFilter;
import com.quantlime.common.exception.ErrorResponseTemplate;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String[] PERMIT_ALL_PATTERNS = {
        "/api/auth/**",
        "/api/health",
        // 경로 자체는 열어두되(비로그인도 요청은 도달), 실제 구독 여부
        // 판정은 BacktestController가 401이 아니라 403(SUB_006)으로
        // 응답한다 - 여기서 authenticated()로 올리면 비로그인 요청이
        // 401을 받아 프론트 인터셉터의 전체 페이지 리다이렉트가 트리거돼
        // 버린다(스코어와 동일한 이유, 아래 GET /api/dashboard/scores 참고).
        "/api/backtest/**",
        "/api/feedback",
        // 토스페이먼츠가 서버 대 서버로 호출하는 웹훅 - 사용자 인증(JWT)이
        // 아니라 PaymentService.handleWebhook 내부의 서명 검증으로 대체한다.
        "/api/webhooks/**",
        // 업로드된 이미지 열람은 인증 불필요 - Slack 언퍼널링, 비로그인
        // 피드 열람 등에서 그대로 불러와야 한다. 업로드(POST)는 별개로
        // UploadController에서 @LoginUser로 막는다.
        "/uploads/**",
        "/dev/**",
        "/swagger-ui/**",
        "/swagger-ui.html",
        "/v3/api-docs/**",
        // 연결 요청만 열어 둔다 - SockJS는 Authorization 헤더를 못 실어 여기서는 관리자를 구분할 수 없고,
        // ADMIN 검사는 STOMP 프레임에서 StompAdminAuthInterceptor가 한다.
        "/ws/**",
        // Prometheus 스크랩 대상(/actuator/prometheus) + health. nginx가
        // /actuator 경로를 프록시하지 않아(frontend/nginx.conf) 외부에서는
        // 애초에 도달 불가하고, docker 내부망의 Prometheus만 호출한다.
        "/actuator/**"
    };

    private static final String[] PUBLIC_STOCK_PATTERNS = {
        // 종목 상세(이름·시장·업종). 한 단계만 매칭해 /{code}/price 같은 하위 시세 경로는 포함하지 않는다.
        // /search·/popular도 이 패턴에 들어간다.
        "/api/stocks/*",
        "/api/stocks/*/score",
        "/api/stocks/*/score/history",
        "/api/stocks/*/flow-score",
        // 시총·PER 등 밸류에이션은 토스가 아니라 네이버 금융에서 받는 값이라 공개로 둔다(2026-12-17 결정).
        "/api/stocks/*/fundamentals"
    };

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final SyncApiKeyAuthenticationFilter syncApiKeyAuthenticationFilter;
    private final ObjectMapper objectMapper;

    @Value("${app.cors.allowed-origin:http://localhost:3001}")
    private String allowedOrigin;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .cors(Customizer.withDefaults())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(PERMIT_ALL_PATTERNS).permitAll()
                // 시세는 ADMIN만 본다(2026-12-17 결정) - 토스증권 Open API 약관 제5조 3항이 시세를 제3자에게
                // 제공하는 것을 비상업 용도까지 금지한다. 소셜 로그인만 하면 USER라 authenticated()로는 부족하다.
                // 새 경로가 실수로 공개되지 않게 /api/stocks·/api/market은 기본을 ADMIN으로 두고, 시세가 없는 GET만
                // 앞에서 연다(점수·수급 점수의 구독 판정은 각 컨트롤러가 403으로 한다).
                .requestMatchers(HttpMethod.GET, PUBLIC_STOCK_PATTERNS).permitAll()
                .requestMatchers("/api/stocks/**", "/api/market/**").hasRole("ADMIN")
                // 피드 글쓰기/좋아요/댓글 작성은 로그인이 필요하지만 조회는
                // 누구나 볼 수 있어야 해서 GET만 따로 permitAll한다(경로
                // 전체를 열면 글쓰기까지 비로그인으로 뚫림).
                .requestMatchers(HttpMethod.GET, "/api/feed/posts").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/feed/posts/*/comments").permitAll()
                // 스코어(대시보드 랭킹 포함)는 구독자 전용 기능으로 전환됐다
                // (2026-07-31) - 경로는 permitAll로 열어두고 ScoreController가
                // @OptionalLoginUser로 userId를 받아 구독 여부를 직접 403으로
                // 판정한다. authenticated()로 막으면 비로그인이 401을 받아
                // 프론트 인터셉터가 전체 페이지를 리다이렉트시켜버려(로그인
                // 안 한 사람이 홈에서 스코어 탭만 눌러도 튕기는 문제),
                // "누구나 요청은 가능하되 응답에서 걸러낸다"는 패턴을 유지한다.
                .requestMatchers(HttpMethod.GET, "/api/dashboard/scores", "/api/dashboard/score-map").permitAll()
                // 판매중인 구독 플랜 목록은 로그인 전에도(가입 유도 목적) 볼 수
                // 있어야 한다 - 구독 상태/결제/해지 등 나머지 /api/subscription/**
                // 는 여전히 인증 필요(anyRequest().authenticated()로 커버).
                .requestMatchers(HttpMethod.GET, "/api/subscription/plans").permitAll()
                // 공지 열람은 로그인 없이도 가능해야 한다(알림 링크·비로그인 방문자) - 등록·수정·삭제는
                // /api/admin/notices/**로 아래 hasRole("ADMIN") 규칙에 막혀 있고 여기서 여는 건 GET뿐이다.
                .requestMatchers(HttpMethod.GET, "/api/notices/**").permitAll()
                // 투자 콘텐츠 요약 피드(영상 요약) 열람은 커뮤니티 피드 글 조회와
                // 동일하게 누구나 볼 수 있어야 한다 - 수집/요약 트리거는 여전히
                // /api/admin/**로 막혀 있고 이건 조회 전용 GET만 연다.
                .requestMatchers(HttpMethod.GET, "/api/video-feed/**").permitAll()
                // 텔레그램 요약 피드(Phase 8 P7-5) 열람도 위 video-feed와 동일
                // 이유로 GET만 연다 - 수집/요약 트리거는 /api/admin/telegram-feed/**로 막혀 있음.
                .requestMatchers(HttpMethod.GET, "/api/telegram-feed/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/expert-opinions").permitAll()
                // 투자 콘텐츠 요약 피드 수집 수동 트리거 등 관리자 전용
                // API - UserRole.ADMIN인 사용자만(JwtAuthenticationFilter가
                // 부여하는 ROLE_ADMIN) 호출 가능하다.
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated())
            .exceptionHandling(handling -> handling
                .authenticationEntryPoint((request, response, e) ->
                    writeErrorResponse(response, HttpServletResponse.SC_UNAUTHORIZED,
                        AuthErrorCode.INVALID_TOKEN))
                .accessDeniedHandler((request, response, e) ->
                    writeErrorResponse(response, HttpServletResponse.SC_FORBIDDEN,
                        AuthErrorCode.INVALID_TOKEN)))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(syncApiKeyAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * 프론트엔드(Vite 개발 서버, 기본 포트 3001)가 별도 오리진에서
     * /api/**·/ws/**를 호출할 수 있도록 허용한다.
     *
     * <p>allowCredentials(true)가 필요한 이유: REST 인증 자체는 쿠키가
     * 아니라 Authorization 헤더를 쓰지만, SockJS 클라이언트의 XHR
     * 폴백 트랜스포트(/ws/stocks/info 등)가 기본적으로
     * withCredentials=true로 요청을 보낸다. 이 경우 브라우저는 응답에
     * Access-Control-Allow-Credentials: true가 없으면 오리진이 일치해도
     * 응답 자체를 차단한다. 오리진을 특정 값 하나로 고정해뒀으므로
     * (와일드카드가 아님) allowCredentials(true)와 조합해도 안전하다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(allowedOrigin));
        // PATCH는 관심 그룹 이름 변경/종목 그룹 이동 API에서 새로 쓰기
        // 시작하면서 추가 - 빠져 있으면 브라우저 프리플라이트(OPTIONS)가
        // 거부돼 CORS 에러로만 보이고 서버 로그엔 아무 단서도 안 남는다.
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private void writeErrorResponse(HttpServletResponse response, int status,
                                    AuthErrorCode errorCode) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(
            new ErrorResponseTemplate(errorCode.getMessage(), errorCode.getCode())));
    }
}
