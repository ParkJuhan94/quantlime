package com.quantlime.expertopinion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.common.lock.RedisLockService;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.exception.ExpertOpinionErrorCode;
import com.quantlime.expertopinion.implement.ExpertOpinionAppender;
import com.quantlime.expertopinion.implement.ExpertOpinionFile;
import com.quantlime.expertopinion.implement.ExpertOpinionFileReader;
import com.quantlime.expertopinion.implement.ExpertOpinionReader;
import com.quantlime.expertopinion.support.ExpertOpinionFixture;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ExpertOpinionImportServiceTest {

    private static final LocalDate DAY_1 = LocalDate.of(2026, 12, 22);
    private static final LocalDate DAY_2 = LocalDate.of(2026, 12, 23);

    @Mock
    private ExpertOpinionFileReader expertOpinionFileReader;

    @Mock
    private ExpertOpinionReader expertOpinionReader;

    @Mock
    private ExpertOpinionAppender expertOpinionAppender;

    @Mock
    private RedisLockService redisLockService;

    @InjectMocks
    private ExpertOpinionImportService service;

    @BeforeEach
    void setUp() {
        lenient().when(expertOpinionFileReader.isConfigured()).thenReturn(true);
        lenient().when(redisLockService.runExclusively(any(), any(), any()))
            .thenAnswer(invocation -> Optional.of(invocation.<Supplier<?>>getArgument(2).get()));
    }

    @Test
    @DisplayName("[새 파일과 내용이 바뀐 파일만 가져오고, 그대로인 파일은 읽지 않는다]")
    void importChanged_onlyNewOrChanged() {
        // given
        ExpertOpinionFile unchanged = fileOf(DAY_1.minusDays(1), "same");
        ExpertOpinionFile changed = fileOf(DAY_1, "new");
        ExpertOpinionFile added = fileOf(DAY_2, "first");
        given(expertOpinionFileReader.findFiles()).willReturn(List.of(unchanged, changed, added));
        given(expertOpinionReader.findSourceEtags()).willReturn(Map.of(unchanged.date(), "same", DAY_1, "old"));
        ExpertOpinionDocument changedDocument = givenDocument(changed);
        ExpertOpinionDocument addedDocument = givenDocument(added);

        // when
        int imported = service.importChanged();

        // then
        assertThat(imported).isEqualTo(2);
        verify(expertOpinionFileReader, never()).read(unchanged);
        verify(expertOpinionAppender).upsert(changedDocument, "new");
        verify(expertOpinionAppender).upsert(addedDocument, "first");
    }

    @Test
    @DisplayName("[형식이 틀린 파일이 있어도 나머지는 가져오고, 그 파일은 고쳐 올릴 때까지 다시 읽지 않는다]")
    void importChanged_invalidFile_isSkippedUntilChanged() {
        // given
        ExpertOpinionFile broken = fileOf(DAY_1, "broken");
        ExpertOpinionFile fixed = fileOf(DAY_1, "fixed");
        ExpertOpinionFile valid = fileOf(DAY_2, "ok");
        given(expertOpinionFileReader.findFiles())
            .willReturn(List.of(broken, valid), List.of(broken, valid), List.of(fixed, valid));
        given(expertOpinionReader.findSourceEtags()).willReturn(Map.of(), Map.of(DAY_2, "ok"), Map.of(DAY_2, "ok"));
        given(expertOpinionFileReader.read(broken))
            .willThrow(new ValidationException(ExpertOpinionErrorCode.INVALID_DOCUMENT));
        givenDocument(valid);
        givenDocument(fixed);

        // when & then
        assertThat(service.importChanged()).isEqualTo(1);
        assertThat(service.importChanged()).isZero();
        assertThat(service.importChanged()).isEqualTo(1);
        verify(expertOpinionFileReader, times(1)).read(broken);
    }

    @Test
    @DisplayName("[일시적인 읽기 실패는 다음 주기에 다시 시도한다]")
    void importChanged_transientFailure_isRetried() {
        // given
        ExpertOpinionFile file = fileOf(DAY_2, "etag");
        given(expertOpinionFileReader.findFiles()).willReturn(List.of(file));
        given(expertOpinionReader.findSourceEtags()).willReturn(Map.of());
        given(expertOpinionFileReader.read(file)).willThrow(new IllegalStateException("timeout"))
            .willReturn(ExpertOpinionFixture.documentOf(DAY_2, "의견"));

        // when & then
        assertThat(service.importChanged()).isZero();
        assertThat(service.importChanged()).isEqualTo(1);
    }

    @Test
    @DisplayName("[버킷이 설정되지 않은 환경에서는 아무것도 하지 않는다]")
    void importChanged_notConfigured_doesNothing() {
        // given
        given(expertOpinionFileReader.isConfigured()).willReturn(false);

        // when & then
        assertThat(service.importChanged()).isZero();
        verifyNoInteractions(redisLockService, expertOpinionAppender);
    }

    private ExpertOpinionDocument givenDocument(ExpertOpinionFile file) {
        ExpertOpinionDocument document = ExpertOpinionFixture.documentOf(file.date(), file.etag());
        given(expertOpinionFileReader.read(file)).willReturn(document);
        return document;
    }

    private static ExpertOpinionFile fileOf(LocalDate date, String etag) {
        return new ExpertOpinionFile(date, "expert-opinions/" + date + ".json", etag, 1000);
    }
}
