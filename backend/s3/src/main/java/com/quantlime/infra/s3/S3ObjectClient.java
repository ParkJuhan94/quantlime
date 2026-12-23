package com.quantlime.infra.s3;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.s3.S3Client;

@Component
@RequiredArgsConstructor
public class S3ObjectClient {

    private final S3Client s3Client;
    private final S3Properties properties;

    /** 버킷이 설정됐는지. 로컬처럼 비워 둔 환경에서는 호출하지 않는다. */
    public boolean isConfigured() {
        return StringUtils.hasText(properties.getBucket());
    }

    public List<S3StoredObject> list(String prefix) {
        return s3Client.listObjectsV2Paginator(request -> request.bucket(properties.getBucket()).prefix(prefix))
            .contents().stream()
            .map(object -> new S3StoredObject(object.key(), object.eTag(), object.size()))
            .toList();
    }

    public byte[] read(String key) {
        return s3Client.getObjectAsBytes(request -> request.bucket(properties.getBucket()).key(key)).asByteArray();
    }
}
