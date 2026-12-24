package com.quantlime.expertopinion.implement;

import java.time.LocalDate;

/** S3에 올라온 하루치 의견 파일 */
public record ExpertOpinionFile(LocalDate date, String key, String etag, long size) {
}
