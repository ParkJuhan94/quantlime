package com.quantlime.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.notification.repository.NotificationRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.OAuthProvider;
import com.quantlime.user.domain.User;
import com.quantlime.user.domain.UserRole;
import com.quantlime.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

@Tag("integration")
class AdminNotificationControllerTest extends MockedServicesApiTestSupport {

    private static final String BODY = "{\"title\":\"점검 안내\",\"content\":\"내일 02시 점검\",\"linkUrl\":\"/\"}";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Test
    @DisplayName("[관리자가 공지를 발송하면 202이고 전체 사용자에게 인앱 알림이 저장된다]")
    void broadcast_asAdmin_returns202AndSavesForAllUsers() throws Exception {
        // given
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "admin"));
        userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u1"));
        userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u2"));
        String adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);

        // when & then
        mockMvc.perform(post("/api/admin/notifications/broadcast")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
            .andExpect(status().isAccepted());

        assertThat(notificationRepository.findAll()).hasSize(3)
            .allSatisfy(n -> assertThat(n.getTitle()).isEqualTo("점검 안내"));
    }

    @Test
    @DisplayName("[일반 사용자 토큰이면 403, 알림은 저장되지 않는다]")
    void broadcast_asNormalUser_returns403() throws Exception {
        User user = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u"));
        String userToken = jwtTokenProvider.createAccessToken(user.getId(), user.getRole());

        mockMvc.perform(post("/api/admin/notifications/broadcast")
                .header("Authorization", "Bearer " + userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
            .andExpect(status().isForbidden());

        assertThat(notificationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("[로그인 없이 호출하면 401 또는 403으로 거부된다]")
    void broadcast_withoutLogin_isRejected() throws Exception {
        mockMvc.perform(post("/api/admin/notifications/broadcast")
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
            .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 403));
    }

    @Test
    @DisplayName("[제목이 비어 있으면 400]")
    void broadcast_blankTitle_returns400() throws Exception {
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "admin"));
        String adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);

        mockMvc.perform(post("/api/admin/notifications/broadcast")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\",\"content\":\"내용\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("[테스트 발송은 호출한 관리자 본인에게만 인앱 알림이 저장된다]")
    void sendTest_asAdmin_savesOnlyForCaller() throws Exception {
        // given
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "admin"));
        userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u1"));
        userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u2"));
        String adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);

        // when & then
        mockMvc.perform(post("/api/admin/notifications/test")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
            .andExpect(status().isAccepted());

        assertThat(notificationRepository.findAll()).hasSize(1)
            .allSatisfy(n -> assertThat(n.getUser().getId()).isEqualTo(admin.getId()));
    }

    @Test
    @DisplayName("[일반 사용자 토큰으로 테스트 발송하면 403, 알림은 저장되지 않는다]")
    void sendTest_asNormalUser_returns403() throws Exception {
        User user = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "u"));
        String userToken = jwtTokenProvider.createAccessToken(user.getId(), user.getRole());

        mockMvc.perform(post("/api/admin/notifications/test")
                .header("Authorization", "Bearer " + userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
            .andExpect(status().isForbidden());

        assertThat(notificationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("[제목이 100자를 넘으면 400 - DB 컬럼 한도 초과로 500이 나지 않게 입력 단계에서 거른다]")
    void broadcast_titleTooLong_returns400() throws Exception {
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "admin"));
        String adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);
        String longTitle = "가".repeat(101);

        mockMvc.perform(post("/api/admin/notifications/broadcast")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"" + longTitle + "\",\"content\":\"내용\"}"))
            .andExpect(status().isBadRequest());
        assertThat(notificationRepository.findAll()).isEmpty();
    }

    // 값은 JSON 문자열 안에 그대로 들어간다 - "/\\\\x"는 역슬래시 하나, "\\t"는 탭이 된다
    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example", "//evil.example", "/\\\\evil.example", "/\\t/evil.example", "feed", ""})
    @DisplayName("[링크가 사이트 안 경로가 아니면 400이고 알림은 저장되지 않는다 - 푸시 클릭이 외부 주소를 열 수 있는 형태]")
    void broadcast_externalLinkUrl_returns400(String linkUrl) throws Exception {
        postBroadcast("{\"title\":\"제목\",\"content\":\"내용\",\"linkUrl\":\"" + linkUrl + "\"}")
            .andExpect(status().isBadRequest());

        assertThat(notificationRepository.findAll()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"/notices/1\"", "\"/stocks/005930?tab=flow\"", "null"})
    @DisplayName("[사이트 안 경로이거나 링크가 없으면 202다]")
    void broadcast_internalOrNoLinkUrl_returns202(String linkUrlJson) throws Exception {
        postBroadcast("{\"title\":\"제목\",\"content\":\"내용\",\"linkUrl\":" + linkUrlJson + "}")
            .andExpect(status().isAccepted());
    }

    private ResultActions postBroadcast(String body) throws Exception {
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "admin"));
        String adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);

        return mockMvc.perform(post("/api/admin/notifications/broadcast")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }
}
