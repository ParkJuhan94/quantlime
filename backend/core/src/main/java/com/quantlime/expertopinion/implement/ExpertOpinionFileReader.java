package com.quantlime.expertopinion.implement;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.exception.ExpertOpinionErrorCode;
import com.quantlime.infra.s3.S3ObjectClient;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** {@code expert-opinions/yyyy-MM-dd.json}을 찾아 읽고, 화면에 내보내도 되는 형식인지 확인한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpertOpinionFileReader {

    static final String PREFIX = "expert-opinions/";
    // 하루치는 10KB 안팎이다. 잘못 올린 큰 파일을 메모리에 올리지 않는다.
    static final long MAX_BYTES = 512 * 1024;

    private static final Pattern KEY = Pattern.compile(PREFIX + "(\\d{4}-\\d{2}-\\d{2})\\.json");

    private final S3ObjectClient s3ObjectClient;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public boolean isConfigured() {
        return s3ObjectClient.isConfigured();
    }

    public List<ExpertOpinionFile> findFiles() {
        return s3ObjectClient.list(PREFIX).stream()
            .flatMap(object -> parseDate(object.key())
                .map(date -> new ExpertOpinionFile(date, object.key(), object.etag(), object.size())).stream())
            .toList();
    }

    public ExpertOpinionDocument read(ExpertOpinionFile file) {
        if (file.size() > MAX_BYTES) {
            throw invalid(file, "파일이 너무 큼(" + file.size() + "바이트)");
        }
        ExpertOpinionDocument document = parse(file, s3ObjectClient.read(file.key()));
        Set<ConstraintViolation<ExpertOpinionDocument>> violations = validator.validate(document);
        if (!violations.isEmpty()) {
            throw invalid(file, violations.stream()
                .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
                .sorted()
                .collect(Collectors.joining(", ")));
        }
        if (!file.date().equals(document.date())) {
            throw invalid(file, "파일 이름과 내용의 날짜가 다름(" + document.date() + ")");
        }
        return document;
    }

    private ExpertOpinionDocument parse(ExpertOpinionFile file, byte[] content) {
        try {
            ExpertOpinionDocument document = objectMapper.readValue(content, ExpertOpinionDocument.class);
            if (document == null) {
                throw invalid(file, "내용이 비어 있음");
            }
            return document;
        } catch (JacksonException e) {
            throw invalid(file, e.getOriginalMessage());
        }
    }

    private static Optional<LocalDate> parseDate(String key) {
        Matcher matcher = KEY.matcher(key);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(matcher.group(1)));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static ValidationException invalid(ExpertOpinionFile file, String reason) {
        log.error("전문가 의견 파일을 받아들일 수 없음: key={}, reason={}", file.key(), reason);
        return new ValidationException(ExpertOpinionErrorCode.INVALID_DOCUMENT);
    }
}
