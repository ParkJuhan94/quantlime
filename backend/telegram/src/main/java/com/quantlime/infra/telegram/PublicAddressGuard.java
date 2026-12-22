package com.quantlime.infra.telegram;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * 채널 글에 적힌 링크처럼 우리가 고르지 않은 주소를 서버가 열기 전에, 공인 인터넷 주소인지 확인한다(SSRF 방어).
 * 채널 글은 외부인이 쓰는 입력이라 EC2 메타데이터(169.254.169.254)나 내부 컨테이너 주소가 들어와도
 * 요청이 나가면 안 된다. 리다이렉트로 우회할 수 있어 이동할 때마다 다시 확인해야 한다.
 *
 * <p>확인 시점과 접속 시점의 DNS 응답이 달라질 수 있지만(DNS rebinding), JVM이 조회 결과를 기본 30초
 * 캐시해 바로 이어지는 접속은 같은 주소를 쓴다.
 */
@Component
public class PublicAddressGuard {

    public boolean isAllowed(URI uri) {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || uri.getUserInfo() != null) {
            return false;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        boolean defaultPort = switch (lowerScheme) {
            case "http" -> uri.getPort() == -1 || uri.getPort() == 80;
            case "https" -> uri.getPort() == -1 || uri.getPort() == 443;
            default -> false;
        };
        if (!defaultPort) {
            return false;
        }
        try {
            // 하나라도 내부 주소면 거부한다 - 어느 주소로 접속할지는 HTTP 클라이언트가 고른다
            return Arrays.stream(InetAddress.getAllByName(host)).allMatch(PublicAddressGuard::isPublic);
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
            || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        if (address instanceof Inet6Address) {
            // 공인 IPv6는 2000::/3뿐이다(fc00::/7 내부망, 64:ff9b::/96 IPv4 변환 주소 등이 함께 걸러진다).
            // 2002::/16(6to4)은 내부 IPv4를 감쌀 수 있어 뺀다
            return (first & 0xE0) == 0x20 && !(first == 0x20 && second == 0x02);
        }
        boolean carrierNat = first == 100 && (second & 0xC0) == 64;
        boolean benchmark = first == 198 && (second & 0xFE) == 18;
        return first != 0 && first < 240 && !carrierNat && !benchmark;
    }
}
