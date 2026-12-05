package com.quantlime.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JSpecifyNullableModelConverterTest {

    record Child(@Nullable String memo) {
    }

    record Sample(
            @Nullable String name,
            String code,
            @Nullable Integer rank,
            @Nullable Child child,
            List<Child> children) {
    }

    @Test
    @DisplayName("@Nullable 필드만 null 타입이 추가되고, 참조 속성은 그대로 둔다")
    void addsNullTypeToNullableFields() {
        ModelConverters converters = new ModelConverters(true);
        converters.addConverter(new JSpecifyNullableModelConverter());

        Map<String, Schema> schemas = converters.readAll(Sample.class);

        Map<String, Schema> sample = properties(schemas.get("Sample"));
        assertThat(sample.get("name").getTypes()).containsExactlyInAnyOrder("string", "null");
        assertThat(sample.get("rank").getTypes()).containsExactlyInAnyOrder("integer", "null");
        assertThat(sample.get("code").getTypes()).containsExactly("string");
        assertThat(sample.get("child").get$ref()).isNotNull();
        assertThat(sample.get("child").getTypes()).isNull();
        assertThat(properties(schemas.get("Child")).get("memo").getTypes())
                .containsExactlyInAnyOrder("string", "null");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Schema> properties(Schema<?> schema) {
        return (Map<String, Schema>) (Map<?, ?>) schema.getProperties();
    }
}
