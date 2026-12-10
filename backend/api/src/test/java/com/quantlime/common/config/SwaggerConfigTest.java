package com.quantlime.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.support.ApiTestSupport;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class SwaggerConfigTest extends ApiTestSupport {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private JsonNode docs(String group) throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs/" + group))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body);
    }

    @Test
    @DisplayName("관리자 그룹은 /api/admin 경로만 포함하고 401/403 에러 응답이 붙는다")
    void adminGroup() throws Exception {
        JsonNode paths = docs("2. 관리자").get("paths");

        paths.propertyNames().forEach(path -> assertThat(path).startsWith("/api/admin/"));
        JsonNode operation = paths.values().iterator().next().values().iterator().next();
        assertThat(operation.get("security").toString()).contains("bearerAuth");
        assertThat(operation.get("responses").has("401")).isTrue();
        assertThat(operation.get("responses").has("403")).isTrue();
    }

    @Test
    @DisplayName("관리자 환불 API는 관리자 그룹에 나오고, 처리 관리자 id(@LoginUser)는 요청 파라미터로 노출하지 않는다")
    void adminRefundApiIsDocumented() throws Exception {
        JsonNode paths = docs("2. 관리자").get("paths");

        JsonNode refund = paths.get("/api/admin/payments/{paymentId}/refund").get("post");
        assertThat(refund.get("summary").asText()).isEqualTo("결제 환불");
        assertThat(refund.get("parameters").toString()).contains("paymentId").doesNotContain("adminId");
        assertThat(refund.get("requestBody").toString()).contains("RefundPaymentRequest");
        assertThat(paths.has("/api/admin/payments/users")).isTrue();
        assertThat(docs("1. 사용자").get("paths").has("/api/admin/payments/{paymentId}/refund")).isFalse();
    }

    @Test
    @DisplayName("데이터 운영 API는 관리자 그룹에서 빠지고 자기 그룹에만 있다")
    void dataOpsGroup() throws Exception {
        JsonNode dataOps = docs("2-1. 관리자 - 데이터 운영").get("paths");
        JsonNode admin = docs("2. 관리자").get("paths");

        assertThat(dataOps.size()).isPositive();
        dataOps.propertyNames().forEach(path -> assertThat(path).startsWith("/api/admin/data/"));
        admin.propertyNames().forEach(path -> assertThat(path).doesNotStartWith("/api/admin/data/"));
    }

    @Test
    @DisplayName("사용자 그룹은 관리자/웹훅 경로를 제외하고, 로그인 파라미터를 요청 파라미터로 노출하지 않는다")
    void userGroup() throws Exception {
        JsonNode doc = docs("1. 사용자");
        JsonNode paths = doc.get("paths");

        paths.propertyNames().forEach(path ->
            assertThat(path).doesNotStartWith("/api/admin/").doesNotStartWith("/api/webhooks/"));
        assertThat(doc.at("/components/schemas/ErrorResponseTemplate").isMissingNode()).isFalse();

        JsonNode getWatchlist = paths.get("/api/watchlist").get("get");
        assertThat(getWatchlist.get("security").toString()).contains("bearerAuth");
        assertThat(getWatchlist.toString()).doesNotContain("\"name\":\"userId\"");
    }

    @Test
    @DisplayName("웹훅 그룹은 인증 요구가 붙지 않는다")
    void webhookGroup() throws Exception {
        JsonNode paths = docs("3. 웹훅").get("paths");

        paths.propertyNames().forEach(path -> assertThat(path).startsWith("/api/webhooks/"));
        assertThat(paths.toString()).doesNotContain("bearerAuth");
    }

    @Test
    @DisplayName("요청 DTO 필드에 설명과 예시가 문서에 노출된다")
    void requestSchemaHasDescriptionAndExample() throws Exception {
        JsonNode category = docs("1. 사용자").at("/components/schemas/CreateFeedPostRequest/properties/category");

        assertThat(category.get("description").asText()).contains("글 주제");
        assertThat(category.get("example").asText()).isEqualTo("국내주식토론");
        assertThat(category.get("enum")).hasSize(4);
    }

    @Test
    @DisplayName("에러 응답 스키마에 설명과 예시가 노출된다")
    void errorSchemaHasExample() throws Exception {
        JsonNode code = docs("1. 사용자").at("/components/schemas/ErrorResponseTemplate/properties/code");

        assertThat(code.get("example").asText()).isEqualTo("AU_000");
    }

    @Test
    @DisplayName("서버 URL은 상대 경로라 접속한 호스트로 요청이 나간다")
    void serverUrlIsRelative() throws Exception {
        assertThat(docs("1. 사용자").at("/servers/0/url").asText()).isEqualTo("/");
    }
}
