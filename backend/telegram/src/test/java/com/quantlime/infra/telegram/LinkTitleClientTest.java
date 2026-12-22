package com.quantlime.infra.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.telegram.exception.TelegramApiErrorCode;
import java.net.URI;
import java.nio.charset.Charset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

@Tag("unit")
class LinkTitleClientTest {

    private static final String URL = "https://news.test/article/1";
    private static final MediaType HTML_UTF8 = MediaType.parseMediaType("text/html;charset=UTF-8");

    private final PublicAddressGuard guard = mock(PublicAddressGuard.class);
    private MockRestServiceServer server;
    private LinkTitleClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new LinkTitleClient(builder.build(), guard);
        given(guard.isAllowed(any())).willReturn(true);
    }

    private static String page(String title) {
        return "<html><head><meta property=\"og:title\" content=\"" + title + "\"/></head><body>본문</body></html>";
    }

    @Test
    @DisplayName("[og:title을 읽고 HTML 엔티티와 줄바꿈을 정리한다]")
    void fetchTitle_readsOgTitle() {
        server.expect(requestTo(URL)).andRespond(withSuccess(page("삼성전자,\n &quot;HBM4&quot; 공급"), HTML_UTF8));

        assertThat(client.fetchTitle(URL)).contains("삼성전자, \"HBM4\" 공급");
    }

    @Test
    @DisplayName("[헤더에 charset이 없으면 meta 태그의 charset(EUC-KR)으로 읽는다]")
    void fetchTitle_usesMetaCharset() {
        String html = "<html><head><meta charset=\"euc-kr\"><meta property=\"og:title\" content=\"코스피 상승\"></head></html>";
        server.expect(requestTo(URL))
            .andRespond(withSuccess(html.getBytes(Charset.forName("EUC-KR")), MediaType.TEXT_HTML));

        assertThat(client.fetchTitle(URL)).contains("코스피 상승");
    }

    @Test
    @DisplayName("[제목이 없거나 HTML이 아니면 빈 값이다]")
    void fetchTitle_noTitle() {
        server.expect(requestTo(URL)).andRespond(withSuccess("<html><head></head></html>", HTML_UTF8));
        server.expect(requestTo(URL)).andRespond(withSuccess(page("제목"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchTitle(URL)).isEmpty();
        assertThat(client.fetchTitle(URL)).isEmpty();
    }

    @Test
    @DisplayName("[긴 제목은 200자로 자른다]")
    void fetchTitle_truncatesLongTitle() {
        server.expect(requestTo(URL)).andRespond(withSuccess(page("가".repeat(500)), HTML_UTF8));

        assertThat(client.fetchTitle(URL)).hasValueSatisfying(title -> assertThat(title).hasSize(200));
    }

    @Test
    @DisplayName("[상대 경로 리다이렉트를 따라가 제목을 읽는다]")
    void fetchTitle_followsRedirect() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND).location(URI.create("/article/2")));
        server.expect(requestTo("https://news.test/article/2")).andRespond(withSuccess(page("옮긴 기사"), HTML_UTF8));

        assertThat(client.fetchTitle(URL)).contains("옮긴 기사");
        server.verify();
    }

    @Test
    @DisplayName("[리다이렉트가 내부 주소를 가리키면 요청하지 않는다]")
    void fetchTitle_redirectToInternalAddress_isNotRequested() {
        URI internal = URI.create("http://169.254.169.254/latest/meta-data/");
        given(guard.isAllowed(internal)).willReturn(false);
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND).location(internal));

        assertThat(client.fetchTitle(URL)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("[리다이렉트가 3회를 넘으면 멈추고 빈 값이다]")
    void fetchTitle_tooManyRedirects() {
        server.expect(times(4), requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND).location(URI.create(URL)));

        assertThat(client.fetchTitle(URL)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("[HTTP 오류는 LINK_TITLE_FETCH_FAILED로 바꾸고, 재시도 판정에 쓰는 원인 예외(5xx·4xx)를 남긴다]")
    void fetchTitle_httpError() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.fetchTitle(URL)).isInstanceOf(ExternalApiException.class)
            .hasCauseInstanceOf(HttpServerErrorException.class)
            .satisfies(t -> assertThat(((ExternalApiException) t).getCode())
                .isEqualTo(TelegramApiErrorCode.LINK_TITLE_FETCH_FAILED.getCode()));
        assertThatThrownBy(() -> client.fetchTitle(URL)).isInstanceOf(ExternalApiException.class)
            .hasCauseInstanceOf(HttpClientErrorException.class);
    }
}
