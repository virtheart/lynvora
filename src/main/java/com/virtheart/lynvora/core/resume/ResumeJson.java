package com.virtheart.lynvora.core.resume;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.virtheart.lynvora.core.exception.BizException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 简历 JSON 的唯一读写入口。内部用 Jackson 2（与项目里其它业务 JSON 一致），
 * HTTP 出参转成 Map，交给 Web 层自己的 Jackson 3 序列化。
 */
public final class ResumeJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ResumeJson() {
    }

    public static ResumeData parseData(Object raw) {
        if (raw == null) {
            throw ResumeDataSanitizer.invalid("内容不能为空");
        }
        try {
            JsonNode tree = raw instanceof JsonNode node ? node : MAPPER.valueToTree(raw);
            return ResumeDataSanitizer.sanitize(MAPPER.treeToValue(tree, ResumeData.class));
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumeData parseDataJson(String json) {
        checkSize(json);
        try {
            return ResumeDataSanitizer.sanitize(MAPPER.readValue(json, ResumeData.class));
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumePresentation parsePresentation(Object raw) {
        if (raw == null) {
            throw ResumeDataSanitizer.invalid("presentation 不能为空");
        }
        try {
            JsonNode tree = raw instanceof JsonNode node ? node : MAPPER.valueToTree(raw);
            return ResumeDataSanitizer.sanitizePresentation(
                MAPPER.treeToValue(tree, ResumePresentation.class));
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumePresentation parsePresentationJson(String json) {
        checkSize(json);
        try {
            return ResumeDataSanitizer.sanitizePresentation(
                MAPPER.readValue(json, ResumePresentation.class));
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumeTemplateConfig parseConfig(Object raw) {
        if (raw == null) {
            throw ResumeDataSanitizer.invalid("模板配置不能为空");
        }
        try {
            JsonNode tree = raw instanceof JsonNode node ? node : MAPPER.valueToTree(raw);
            return MAPPER.treeToValue(tree, ResumeTemplateConfig.class);
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumeTemplateConfig parseConfigJson(String json) {
        checkSize(json);
        try {
            return MAPPER.readValue(json, ResumeTemplateConfig.class);
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumeTemplateSnapshot parseSnapshot(String json) {
        checkSize(json);
        try {
            return MAPPER.readValue(json, ResumeTemplateSnapshot.class);
        } catch (JsonProcessingException ex) {
            throw translate(ex);
        }
    }

    public static ResumeTemplateSnapshot snapshot(String json) {
        try {
            return MAPPER.readValue(json, ResumeTemplateSnapshot.class);
        } catch (JsonProcessingException ex) {
            throw new BizException(500, "模板快照读取失败");
        }
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BizException(500, "内容无法序列化");
        }
    }

    /** 把库里存的对象转成 HTTP 可直接序列化的 Map；空串返回 null。 */
    public static Object toApi(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (JsonProcessingException ex) {
            throw new BizException(500, "简历内容读取失败");
        }
    }

    public static JsonNode readTree(String json, String label) {
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException ex) {
            throw ResumeDataSanitizer.invalid(label + " 不是合法 JSON");
        }
    }

    /** 把强类型对象转成树，给「只替换某一段」的编辑用。 */
    public static JsonNode tree(Object value) {
        return MAPPER.valueToTree(value);
    }

    public static void checkSize(String json) {
        if (json == null) {
            return;
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > ResumeDataSanitizer.MAX_JSON_BYTES) {
            throw ResumeDataSanitizer.invalid("内容超过 256KB");
        }
    }

    private static BizException translate(JsonProcessingException ex) {
        if (ex instanceof UnrecognizedPropertyException unknown) {
            return ResumeDataSanitizer.invalid("包含未知字段：" + unknown.getPropertyName());
        }
        if (ex instanceof JsonMappingException mapping) {
            String path = mapping.getPath().stream()
                .map(JsonMappingException.Reference::getFieldName)
                .filter(name -> name != null && !name.isBlank())
                .collect(Collectors.joining("."));
            if (!path.isEmpty()) {
                List<JsonMappingException.Reference> refs = mapping.getPath();
                boolean index = refs.stream().anyMatch(ref -> ref.getIndex() >= 0);
                return ResumeDataSanitizer.invalid("字段 " + path + (index ? " 的取值或类型不正确" : " 类型不正确"));
            }
        }
        return ResumeDataSanitizer.invalid("格式不正确");
    }
}
