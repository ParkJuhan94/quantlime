package com.quantlime.videofeed.domain.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.videofeed.domain.ChannelFilterConfig;
import com.quantlime.videofeed.domain.TelegramFilterConfig;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;

/**
 * 채널 필터 설정 컬럼(JSON)의 형태를 고정한다(2026-12-04, Boot 4 이전 0b 1단계).
 *
 * <p>두 컨버터는 애플리케이션 ObjectMapper 빈이 아니라 자체 {@code new ObjectMapper()}를 쓴다. 그래서
 * Jackson 기본값이 바뀌면 Boot 설정과 상관없이 그대로 영향을 받는다. 이 값은 DB에 영구히 남으므로,
 * 지금 쓰는 JSON과 이전에 저장된 JSON 읽기를 따로 고정한다. 골든은 Jackson 2에서 실제로 만들어진
 * 출력이다.
 */
@Tag("unit")
class FilterConfigConverterContractTest {

    private final ChannelFilterConfigConverter channelConverter = new ChannelFilterConfigConverter();
    private final TelegramFilterConfigConverter telegramConverter = new TelegramFilterConfigConverter();

    @Test
    @DisplayName("[유튜브 채널 필터 설정의 JSON 형태가 고정돼 있고, 같은 값으로 읽힌다]")
    void channelFilterConfigGolden() throws Exception {
        // given
        ChannelFilterConfig sample = new ChannelFilterConfig(600, 2.5, 3, List.of("쇼츠"), List.of());
        String golden = """
            {"min_duration_sec":600,"velocity_multiplier":2.5,"max_per_run":3,"title_exclude":["쇼츠"],\
            "title_include":[]}""";

        // when & then
        JSONAssert.assertEquals(golden, channelConverter.convertToDatabaseColumn(sample), JSONCompareMode.STRICT);
        assertThat(channelConverter.convertToEntityAttribute(golden)).isEqualTo(sample);
    }

    @Test
    @DisplayName("[title_include·title_exclude가 없거나 null인 이전 채널 필터 설정은 빈 목록으로 읽힌다]")
    void readsLegacyChannelFilterConfigWithoutTitleLists() {
        // given
        String missing = """
            {"min_duration_sec":600,"velocity_multiplier":2.5,"max_per_run":3}""";
        String explicitNull = """
            {"min_duration_sec":600,"velocity_multiplier":2.5,"max_per_run":3,"title_exclude":null,\
            "title_include":null}""";
        ChannelFilterConfig expected = new ChannelFilterConfig(600, 2.5, 3, List.of(), List.of());

        // when & then
        assertThat(channelConverter.convertToEntityAttribute(missing)).isEqualTo(expected);
        assertThat(channelConverter.convertToEntityAttribute(explicitNull)).isEqualTo(expected);
    }

    @Test
    @DisplayName("[유튜브 외 채널의 미사용 필터 설정(0 값)이 같은 JSON으로 쓰이고 읽힌다]")
    void unusedChannelFilterConfigGolden() throws Exception {
        // given
        ChannelFilterConfig sample = ChannelFilterConfig.unusedForNonYoutube();
        String golden = """
            {"min_duration_sec":0,"velocity_multiplier":0.0,"max_per_run":0,"title_exclude":[],\
            "title_include":[]}""";

        // when & then
        JSONAssert.assertEquals(golden, channelConverter.convertToDatabaseColumn(sample), JSONCompareMode.STRICT);
        assertThat(channelConverter.convertToEntityAttribute(golden)).isEqualTo(sample);
    }

    @Test
    @DisplayName("[텔레그램 필터 설정의 JSON 형태가 고정돼 있고, content_exclude·link_news가 없던 값도 읽힌다]")
    void telegramFilterConfigGolden() throws Exception {
        // given
        TelegramFilterConfig sample = new TelegramFilterConfig(200, List.of("광고"), true);
        String golden = """
            {"min_char_count":200,"content_exclude":["광고"],"link_news":true}""";
        // link_news 추가(2026-12-22) 전에 저장된 형태 - 운영의 기존 채널이 이 값을 갖고 있다
        String beforeLinkNews = """
            {"min_char_count":200,"content_exclude":["광고"]}""";
        String legacy = """
            {"min_char_count":200}""";

        // when & then
        JSONAssert.assertEquals(golden, telegramConverter.convertToDatabaseColumn(sample), JSONCompareMode.STRICT);
        assertThat(telegramConverter.convertToEntityAttribute(golden)).isEqualTo(sample);
        assertThat(telegramConverter.convertToEntityAttribute(beforeLinkNews))
            .isEqualTo(new TelegramFilterConfig(200, List.of("광고"), false));
        assertThat(telegramConverter.convertToEntityAttribute(legacy))
            .isEqualTo(new TelegramFilterConfig(200, List.of()));
    }
}
