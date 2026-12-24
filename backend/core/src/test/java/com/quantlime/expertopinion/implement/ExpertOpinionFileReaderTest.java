package com.quantlime.expertopinion.implement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.expertopinion.domain.Stance;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.infra.s3.S3ObjectClient;
import com.quantlime.infra.s3.S3StoredObject;
import jakarta.validation.Validation;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ExpertOpinionFileReaderTest {

    private static final String KEY = "expert-opinions/2026-12-23.json";
    private static final ExpertOpinionFile FILE =
        new ExpertOpinionFile(LocalDate.of(2026, 12, 23), KEY, "etag", 1000);
    // ai-video의 shared/quantlime.py가 만드는 파일과 같은 형태
    private static final String VALID = """
        {"date":"2026-12-23","summaries":[{"label":"겹친 말","text":"반도체 쏠림"}],
        "opinions":[{"name":"홍길동","stance":"NEUTRAL","stanceLabel":"단기 중립","saidAt":"12.23 16:00 생방송",
        "headline":"지금은 기다릴 때","pointLabel":"근거","point":"거래대금이 줄었다","details":["설명 문장"],
        "sources":[{"program":"삼프로TV","videoId":"abcdefghijk","seconds":[180,840]}]}]}""";

    @Mock
    private S3ObjectClient s3ObjectClient;

    private ExpertOpinionFileReader reader;

    @BeforeEach
    void setUp() {
        reader = new ExpertOpinionFileReader(s3ObjectClient, new ObjectMapper(),
            Validation.buildDefaultValidatorFactory().getValidator());
    }

    @Test
    @DisplayName("[날짜 이름의 JSON만 의견 파일로 보고 나머지는 무시한다]")
    void findFiles_ignoresOtherKeys() {
        // given
        given(s3ObjectClient.list("expert-opinions/")).willReturn(List.of(
            new S3StoredObject("expert-opinions/", "a", 0),
            new S3StoredObject(KEY, "etag", 1000),
            new S3StoredObject("expert-opinions/2026-02-30.json", "b", 10),
            new S3StoredObject("expert-opinions/old/2026-12-22.json", "c", 10),
            new S3StoredObject("expert-opinions/2026-12-22.json.bak", "d", 10)));

        // when & then
        assertThat(reader.findFiles()).containsExactly(FILE);
    }

    @Test
    @DisplayName("[형식이 맞는 파일은 의견 문서로 읽는다]")
    void read_validFile() {
        // given
        givenContent(VALID);

        // when
        ExpertOpinionDocument document = reader.read(FILE);

        // then
        assertThat(document.date()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(document.opinions().get(0).stance()).isEqualTo(Stance.NEUTRAL);
        assertThat(document.opinions().get(0).sources().get(0).seconds()).containsExactly(180, 840);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "영상 ID에 주소가 섞임|\"abcdefghijk\"|\"abc/../evil\"",
        "영상 ID가 null|\"abcdefghijk\"|null",
        "모르는 성향|\"NEUTRAL\"|\"BULLISH\"",
        "이름이 빔|\"홍길동\"|\" \"",
        "영상 속 시각이 음수|[180,840]|[-1]",
        "영상 속 시각이 null|[180,840]|[null]",
        "설명이 없음|[\"설명 문장\"]|null",
        "파일 이름과 다른 날짜|\"2026-12-23\"|\"2026-12-22\"",
        "JSON이 아님|{\"date\"|<html>"})
    @DisplayName("[형식이 틀린 파일은 받아들이지 않는다]")
    void read_invalidFile_throws(String reason, String from, String to) {
        // given
        assertThat(VALID).contains(from);
        givenContent(VALID.replace(from, to));

        // when & then
        assertThatThrownBy(() -> reader.read(FILE)).isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("[내용이 null뿐인 파일도 받아들이지 않는다]")
    void read_nullDocument_throws() {
        givenContent("null");

        assertThatThrownBy(() -> reader.read(FILE)).isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("[너무 큰 파일은 내려받지 않고 거절한다]")
    void read_tooLarge_doesNotDownload() {
        // given
        ExpertOpinionFile large =
            new ExpertOpinionFile(FILE.date(), KEY, "etag", ExpertOpinionFileReader.MAX_BYTES + 1);

        // when & then
        assertThatThrownBy(() -> reader.read(large)).isInstanceOf(ValidationException.class);
        verify(s3ObjectClient, never()).read(KEY);
    }

    private void givenContent(String content) {
        given(s3ObjectClient.read(KEY)).willReturn(content.getBytes(StandardCharsets.UTF_8));
    }
}
