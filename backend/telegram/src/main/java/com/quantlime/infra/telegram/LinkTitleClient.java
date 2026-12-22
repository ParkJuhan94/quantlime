package com.quantlime.infra.telegram;

import com.quantlime.common.util.ExternalApiInvoker;
import com.quantlime.infra.telegram.exception.TelegramApiErrorCode;
import io.github.resilience4j.retry.annotation.Retry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/**
 * 채널 글에 걸린 기사 링크에서 제목({@code og:title})만 읽는다. 본문은 읽지도 저장하지도 않는다.
 *
 * <p>언론사가 여러 곳이라 허용 도메인 목록 대신 {@link PublicAddressGuard}로 내부 주소만 막는다.
 * 리다이렉트는 자동으로 따라가지 않고(JDK HttpClient 기본값) 이동할 주소를 매번 다시 확인한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LinkTitleClient {

    private static final int MAX_REDIRECTS = 3;
    // 실측(2026-12-22, 언론사 12곳)에서 og:title은 모두 앞쪽 3KB 안에 있었다 - 페이지 전체(50~300KB)를 받지 않는다
    private static final int MAX_READ_BYTES = 64 * 1024;
    private static final int MAX_TITLE_LENGTH = 200;

    private final RestClient linkTitleRestClient;
    private final PublicAddressGuard publicAddressGuard;

    /**
     * 제목이 없는 페이지나 열면 안 되는 주소는 빈 값, 접속 실패·4xx·5xx는
     * {@link com.quantlime.common.exception.ExternalApiException}이다.
     */
    @Retry(name = "telegram")
    public Optional<String> fetchTitle(String url) {
        return ExternalApiInvoker.call(TelegramApiErrorCode.LINK_TITLE_FETCH_FAILED, () -> {
            URI uri = URI.create(url);
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!publicAddressGuard.isAllowed(uri)) {
                    log.warn("기사 제목 조회 거부(허용하지 않는 주소): host={}", uri.getHost());
                    return Optional.empty();
                }
                PageResult result = open(uri);
                if (result.redirectTo() == null) {
                    return Optional.ofNullable(result.title());
                }
                uri = uri.resolve(result.redirectTo());
            }
            log.warn("기사 제목 조회 중단(리다이렉트 {}회 초과): host={}", MAX_REDIRECTS, uri.getHost());
            return Optional.empty();
        });
    }

    private PageResult open(URI uri) {
        return linkTitleRestClient.get().uri(uri).exchangeForRequiredValue((request, response) -> {
            if (response.getStatusCode().is3xxRedirection()) {
                return new PageResult(response.getHeaders().getLocation(), null);
            }
            if (response.getStatusCode().isError()) {
                throw response.createException();
            }
            return new PageResult(null, readTitle(response));
        });
    }

    @Nullable
    private String readTitle(ConvertibleClientHttpResponse response) throws IOException {
        MediaType contentType = response.getHeaders().getContentType();
        if (contentType == null || !contentType.isCompatibleWith(MediaType.TEXT_HTML)) {
            return null;
        }
        byte[] head = response.getBody().readNBytes(MAX_READ_BYTES);
        // 헤더에 charset이 없으면 null을 넘겨 Jsoup이 <meta charset>을 보고 정하게 한다(EUC-KR 언론사 대비)
        Charset charset = contentType.getCharset();
        Document document = Jsoup.parse(
            new ByteArrayInputStream(head), charset == null ? null : charset.name(), "");
        String title = document.select("meta[property=og:title]").attr("content")
            .replaceAll("\\s+", " ").trim();
        if (title.isEmpty()) {
            return null;
        }
        return title.length() > MAX_TITLE_LENGTH ? title.substring(0, MAX_TITLE_LENGTH) : title;
    }

    private record PageResult(@Nullable URI redirectTo, @Nullable String title) {
    }
}
