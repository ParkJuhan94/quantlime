package com.quantlime.expertopinion.service;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.common.lock.RedisLockService;
import com.quantlime.expertopinion.implement.ExpertOpinionAppender;
import com.quantlime.expertopinion.implement.ExpertOpinionFile;
import com.quantlime.expertopinion.implement.ExpertOpinionFileReader;
import com.quantlime.expertopinion.implement.ExpertOpinionReader;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 영상 제작 때 정리해 S3에 올린 전문가 의견을 가져온다. 운영 서버는 밤에 꺼지고 의견은 주로 밤에 올라와, 보내는 쪽이 아니라
 * 서버가 켜져 있을 때 가져가는 쪽이 책임진다. 새 파일과 내용이 바뀐 파일만 읽는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExpertOpinionImportService {

    private static final String LOCK_KEY = "lock:expert-opinion-import";
    private static final Duration LOCK_TTL = Duration.ofMinutes(5);

    private final ExpertOpinionFileReader expertOpinionFileReader;
    private final ExpertOpinionReader expertOpinionReader;
    private final ExpertOpinionAppender expertOpinionAppender;
    private final RedisLockService redisLockService;
    // 형식이 틀린 파일은 고쳐 올릴 때까지 다시 읽지 않는다 - 안 그러면 주기마다 같은 ERROR가 쌓인다.
    private final Set<String> rejectedEtags = ConcurrentHashMap.newKeySet();

    /** @return 새로 저장하거나 바꾼 날짜 수 */
    public int importChanged() {
        if (!expertOpinionFileReader.isConfigured()) {
            return 0;
        }
        return redisLockService.runExclusively(LOCK_KEY, LOCK_TTL, this::importChangedFiles).orElse(0);
    }

    private int importChangedFiles() {
        Map<LocalDate, String> storedEtags = expertOpinionReader.findSourceEtags();
        int imported = 0;
        for (ExpertOpinionFile file : expertOpinionFileReader.findFiles()) {
            if (file.etag().equals(storedEtags.get(file.date())) || rejectedEtags.contains(file.etag())) {
                continue;
            }
            if (importFile(file)) {
                imported++;
            }
        }
        return imported;
    }

    // 한 파일이 잘못돼도 나머지 날짜는 가져온다.
    private boolean importFile(ExpertOpinionFile file) {
        try {
            expertOpinionAppender.upsert(expertOpinionFileReader.read(file), file.etag());
            log.info("전문가 의견을 가져옴: date={}", file.date());
            return true;
        } catch (ValidationException e) {
            rejectedEtags.add(file.etag());
            return false;
        } catch (RuntimeException e) {
            log.warn("전문가 의견을 가져오지 못함(다음 주기에 다시 시도): date={}, reason={}", file.date(), e.getMessage());
            return false;
        }
    }
}
