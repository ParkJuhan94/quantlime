package com.quantlime.infra.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** DNS 조회 없이 확인하려고 IP 주소를 직접 쓴다. */
@Tag("unit")
class PublicAddressGuardTest {

    private final PublicAddressGuard guard = new PublicAddressGuard();

    @ParameterizedTest
    @ValueSource(strings = {"https://8.8.8.8/news", "http://8.8.8.8:80/", "https://8.8.8.8:443/",
        "https://[2001:4860:4860::8888]/"})
    @DisplayName("[공인 주소의 기본 포트는 허용한다]")
    void isAllowed_publicAddress(String url) {
        assertThat(guard.isAllowed(URI.create(url))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://169.254.169.254/latest/meta-data/", "http://127.0.0.1/", "http://localhost/", "http://0.0.0.0/",
        "http://10.0.0.5/", "http://172.17.0.2/", "http://192.168.0.1/", "http://100.64.0.1/", "http://198.18.0.1/",
        "http://224.0.0.1/", "http://255.255.255.255/", "http://[::1]/", "http://[fd00:ec2::254]/",
        "http://[::ffff:169.254.169.254]/", "http://[64:ff9b::a9fe:a9fe]/", "http://[2002:a9fe:a9fe::1]/"})
    @DisplayName("[메타데이터·내부망·루프백 주소는 거부한다]")
    void isAllowed_internalAddress(String url) {
        assertThat(guard.isAllowed(URI.create(url))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://8.8.8.8:8080/", "http://8.8.8.8:443/", "ftp://8.8.8.8/", "file:///etc/passwd",
        "https://user@8.8.8.8/", "/relative"})
    @DisplayName("[http(s)가 아니거나 기본 포트가 아니거나 계정 정보가 붙은 주소는 거부한다]")
    void isAllowed_unexpectedForm(String url) {
        assertThat(guard.isAllowed(URI.create(url))).isFalse();
    }
}
