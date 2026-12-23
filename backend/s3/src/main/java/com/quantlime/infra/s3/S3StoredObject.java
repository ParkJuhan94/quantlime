package com.quantlime.infra.s3;

/** S3에 있는 파일 하나. {@code etag}는 내용이 바뀌면 달라진다. */
public record S3StoredObject(String key, String etag, long size) {
}
