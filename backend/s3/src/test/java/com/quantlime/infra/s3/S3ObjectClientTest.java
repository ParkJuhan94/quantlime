package com.quantlime.infra.s3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/** SDK를 목으로 바꾸지 않고 로컬 HTTP 서버에 실제로 요청해, 뺀 HTTP 클라이언트 없이도 동작하는지까지 본다. */
@Tag("unit")
class S3ObjectClientTest {

    private HttpServer server;
    private S3Client s3Client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s3Client = S3Client.builder()
            .region(Region.AP_NORTHEAST_2)
            .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
            .forcePathStyle(true)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("id", "secret")))
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();
        server.start();
    }

    @AfterEach
    void tearDown() {
        s3Client.close();
        server.stop(0);
    }

    @Test
    @DisplayName("[폴더 안 파일의 이름·ETag·크기를 읽고, 여러 페이지로 나뉘어도 모두 가져온다]")
    void list_readsAllPages() {
        // given
        respond("/bucket", query -> query.contains("continuation-token")
            ? page("opinions/2026-12-23.json", "b", 20, null)
            : page("opinions/2026-12-22.json", "a", 10, "next"));

        // when
        List<S3StoredObject> objects = clientOf("bucket").list("opinions/");

        // then
        assertThat(objects).containsExactly(
            new S3StoredObject("opinions/2026-12-22.json", "\"a\"", 10),
            new S3StoredObject("opinions/2026-12-23.json", "\"b\"", 20));
    }

    @Test
    @DisplayName("[파일 내용을 바이트 그대로 읽는다]")
    void read_returnsBytes() {
        // given
        respond("/bucket/opinions/2026-12-23.json", query -> "{\"date\":\"의견\"}");

        // when
        byte[] content = clientOf("bucket").read("opinions/2026-12-23.json");

        // then
        assertThat(new String(content, StandardCharsets.UTF_8)).isEqualTo("{\"date\":\"의견\"}");
    }

    @Test
    @DisplayName("[없는 파일을 읽으면 예외를 그대로 던진다]")
    void read_missingKey_throws() {
        // given
        respond("/bucket/none.json", 404,
            query -> "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>NoSuchKey</Code></Error>");

        // when & then
        assertThatThrownBy(() -> clientOf("bucket").read("none.json")).isInstanceOf(NoSuchKeyException.class);
    }

    @Test
    @DisplayName("[버킷이 비어 있으면 설정되지 않은 것으로 본다]")
    void isConfigured_blankBucket_false() {
        assertThat(clientOf("").isConfigured()).isFalse();
        assertThat(clientOf("bucket").isConfigured()).isTrue();
    }

    private S3ObjectClient clientOf(String bucket) {
        return new S3ObjectClient(s3Client, new S3Properties(bucket, "ap-northeast-2"));
    }

    private void respond(String path, UnaryOperator<String> body) {
        respond(path, 200, body);
    }

    private void respond(String path, int status, UnaryOperator<String> body) {
        server.createContext(path, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            byte[] bytes = body.apply(query == null ? "" : query).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    private static String page(String key, String etag, int size, String nextToken) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListBucketResult>"
            + "<IsTruncated>" + (nextToken != null) + "</IsTruncated>"
            + (nextToken == null ? "" : "<NextContinuationToken>" + nextToken + "</NextContinuationToken>")
            + "<Contents><Key>" + key + "</Key><ETag>&quot;" + etag + "&quot;</ETag><Size>" + size + "</Size></Contents>"
            + "</ListBucketResult>";
    }
}
