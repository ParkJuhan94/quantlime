package com.quantlime.common.config;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.Field;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

// swagger-core는 선언 어노테이션 중 이름이 Nullable인 것만 읽는다. JSpecify의 @Nullable은 타입 어노테이션이라
// 보이지 않아, 그대로 두면 응답 필드의 null 허용 표기("type": ["string", "null"])가 문서에서 빠진다.
// 기본 변환 결과를 받아 필드 타입에 @Nullable이 붙은 속성에만 "null"을 덧붙인다($ref 속성은 type이 없어 제외).
public class JSpecifyNullableModelConverter implements ModelConverter {

    private static final String BASE_PACKAGE = "com.quantlime.";

    @Override
    @SuppressWarnings("rawtypes")
    public @Nullable Schema resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> rawClass = Json.mapper().constructType(type.getType()).getRawClass();
        if (schema != null && rawClass.getName().startsWith(BASE_PACKAGE)) {
            addNullType(rawClass, findModel(schema, context));
        }
        return schema;
    }

    @SuppressWarnings("rawtypes")
    private @Nullable Schema findModel(Schema<?> schema, ModelConverterContext context) {
        String ref = schema.get$ref();
        if (ref == null) {
            return schema;
        }
        return context.getDefinedModels().get(ref.substring(ref.lastIndexOf('/') + 1));
    }

    @SuppressWarnings("rawtypes")
    private void addNullType(Class<?> rawClass, @Nullable Schema model) {
        if (model == null || model.getProperties() == null) {
            return;
        }
        Map<?, ?> properties = model.getProperties();
        for (Field field : rawClass.getDeclaredFields()) {
            if (!field.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
                continue;
            }
            if (properties.get(field.getName()) instanceof Schema<?> property) {
                Set<String> types = property.getTypes();
                if (types != null && !types.isEmpty()) {
                    property.addType("null");
                }
            }
        }
    }
}
