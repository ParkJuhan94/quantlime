package com.quantlime.auth.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.domain.UserRole;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 시세는 ADMIN만 본다(토스증권 Open API 약관 제5조 3항). 경로를 손으로 나열하지 않고 실제로 등록된 매핑을 전부
 * 읽어 확인하므로, /api/stocks·/api/market 아래에 새 조회 경로를 추가하면 공개 목록에 직접 넣기 전까지 막혀 있어야 한다.
 */
@Tag("integration")
class MarketDataAccessTest extends MockedServicesApiTestSupport {

    private static final Set<String> PUBLIC_PATHS = Set.of(
        "/api/stocks/{stockCode}",
        "/api/stocks/search",
        "/api/stocks/popular",
        "/api/stocks/{stockCode}/score",
        "/api/stocks/{stockCode}/score/history",
        "/api/stocks/{stockCode}/flow-score",
        "/api/stocks/{stockCode}/fundamentals");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Test
    @DisplayName("[시세 경로는 비로그인 401, 일반 사용자 403이고 ADMIN만 통과한다]")
    void marketData_onlyAdmin() throws Exception {
        // given
        Set<String> marketDataPaths = new TreeSet<>(stockAndMarketPaths());
        marketDataPaths.removeAll(PUBLIC_PATHS);
        assertThat(marketDataPaths).contains(
            "/api/stocks/{stockCode}/price", "/api/stocks/{stockCode}/investor-trading", "/api/market/ranking");

        // when & then
        for (String path : marketDataPaths) {
            assertThat(statusOf(path, null)).as("비로그인 %s", path).isEqualTo(401);
            assertThat(statusOf(path, UserRole.USER)).as("일반 사용자 %s", path).isEqualTo(403);
            assertThat(statusOf(path, UserRole.ADMIN)).as("ADMIN %s", path).isNotIn(401, 403);
        }
    }

    @Test
    @DisplayName("[시세가 없는 종목 경로는 비로그인도 인증에서 막히지 않는다]")
    void stockInfo_isPublic() throws Exception {
        assertThat(stockAndMarketPaths()).containsAll(PUBLIC_PATHS);
        for (String path : PUBLIC_PATHS) {
            // 점수 경로들은 구독 판정(SUB_006)으로 403이 날 수 있어 401만 아니면 된다
            assertThat(statusOf(path, null)).as("비로그인 %s", path).isNotEqualTo(401);
        }
    }

    private Set<String> stockAndMarketPaths() {
        Set<String> paths = new TreeSet<>();
        requestMappingHandlerMapping.getHandlerMethods().keySet().forEach(info ->
            info.getPatternValues().stream()
                .filter(path -> path.startsWith("/api/stocks") || path.startsWith("/api/market"))
                .forEach(paths::add));
        return paths;
    }

    private int statusOf(String path, UserRole role) throws Exception {
        var request = get(path.replaceAll("\\{\\w+}", "KOSPI"));
        if (role != null) {
            request.header("Authorization", bearer(role));
        }
        return mockMvc.perform(request).andReturn().getResponse().getStatus();
    }
}
