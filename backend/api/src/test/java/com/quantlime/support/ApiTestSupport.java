package com.quantlime.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.quantlime.QuantLimeApplication;
import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.user.domain.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@ActiveProfiles("test")
@SpringBootTest(classes = QuantLimeApplication.class)
@AutoConfigureMockMvc
public abstract class ApiTestSupport extends TestContainerSupport {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @Autowired
    private JwtTokenProvider tokenProvider;

    // 시세 API는 ADMIN만 호출할 수 있다(SecurityConfig). 권한은 JWT의 role 클레임으로만 판단해 사용자 행은 필요 없다.
    protected MockHttpServletRequestBuilder getAsAdmin(String uri, Object... uriVariables) {
        return get(uri, uriVariables).header("Authorization", bearer(UserRole.ADMIN));
    }

    protected String bearer(UserRole role) {
        return "Bearer " + tokenProvider.createAccessToken(1L, role);
    }

    @AfterEach
    void tearDown() {
        databaseCleaner.clean();
    }
}
