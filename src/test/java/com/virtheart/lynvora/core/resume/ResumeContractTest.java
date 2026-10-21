package com.virtheart.lynvora.core.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.virtheart.lynvora.core.exception.BizException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 简历 JSON 契约：人工保存与 AI 写入都经这里，字段名、日期、枚举和数量上限
 * 一旦放宽或收紧，前后端与模型提示词都要同步，所以先钉死在这里。
 */
class ResumeContractTest {

    @Test
    @DisplayName("未知字段直接拒绝，避免拼错字段被静默丢弃")
    void rejectsUnknownField() {
        assertThatThrownBy(() -> ResumeJson.parseDataJson("{\"schemaVersion\":1,\"nickname\":\"张三\"}"))
            .isInstanceOf(BizException.class)
            .hasMessageContaining("未知字段：nickname");
    }

    @Test
    @DisplayName("trim、空条目丢弃、枚举与日期归一")
    void normalizesTextEnumsAndDates() {
        ResumeData data = ResumeJson.parseDataJson("""
            {
              "name": "  张三 ",
              "jobStatus": "在职",
              "graduationYear": "2027",
              "educations": [
                {"school": "  ", "major": ""},
                {"school": "浙江大学", "start": "2023/9", "end": "present"}
              ],
              "skills": [
                {"name": "Java", "level": "5"},
                {"name": "java", "level": "精通"},
                {"name": " "}
              ]
            }
            """);

        assertThat(data.getName()).isEqualTo("张三");
        assertThat(data.getEducations()).hasSize(1);
        assertThat(data.getEducations().get(0).getStart()).isEqualTo("2023-09");
        assertThat(data.getEducations().get(0).getEnd()).isEqualTo("至今");
        assertThat(data.getSkills()).hasSize(1);
        assertThat(data.getSkills().get(0).getName()).isEqualTo("Java");
        assertThat(data.getSkills().get(0).getLevel()).isEqualTo("精通");
    }

    @Test
    @DisplayName("schemaVersion 不是 1 直接拒绝")
    void rejectsWrongSchemaVersion() {
        assertThatThrownBy(() -> ResumeJson.parseDataJson("{\"schemaVersion\":2}"))
            .isInstanceOf(BizException.class)
            .hasMessageContaining("schemaVersion 必须是 1");
    }

    @Test
    @DisplayName("日期月份非法与格式不符都拒绝")
    void rejectsInvalidDates() {
        assertThatThrownBy(() -> ResumeJson.parseDataJson(
            "{\"educations\":[{\"school\":\"A\",\"start\":\"2023-13\"}]}"))
            .hasMessageContaining("月份不合法");
        assertThatThrownBy(() -> ResumeJson.parseDataJson(
            "{\"educations\":[{\"school\":\"A\",\"start\":\"2023年9月1日\"}]}"))
            .hasMessageContaining("日期格式");
    }

    @Test
    @DisplayName("列表超过上限直接拒绝，不静默截断")
    void rejectsOverLimitLists() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            rows.add("{\"school\":\"学校" + i + "\"}");
        }
        String json = "{\"educations\":[" + String.join(",", rows) + "]}";

        assertThatThrownBy(() -> ResumeJson.parseDataJson(json))
            .hasMessageContaining("educations 最多 6 条");
    }

    @Test
    @DisplayName("单字段超长直接拒绝")
    void rejectsOverlongText() {
        String summary = "字".repeat(1001);
        assertThatThrownBy(() -> ResumeJson.parseDataJson("{\"summary\":\"" + summary + "\"}"))
            .hasMessageContaining("summary 最多 1000 个字符");
    }

    @Test
    @DisplayName("photo 必须是已上传文件 ID，不接受外链")
    void photoMustBeFileId() {
        assertThatThrownBy(() -> ResumeJson.parseDataJson("{\"photo\":\"https://cdn/x.png\"}"))
            .hasMessageContaining("photo 必须是已上传文件的 ID");
    }

    @Test
    @DisplayName("JSON 超过 256KB 直接拒绝")
    void rejectsOversizedJson() {
        String json = "{\"summary\":\"" + "x".repeat(300_000) + "\"}";
        assertThatThrownBy(() -> ResumeJson.parseDataJson(json))
            .hasMessageContaining("256KB");
    }

    @Test
    @DisplayName("presentation 必须恰好包含 8 个不重复章节")
    void presentationRequiresEightUniqueSections() {
        assertThat(ResumeJson.parsePresentationJson(presentationJson(ResumeSections.KEYS))
            .getSections()).hasSize(8);

        assertThatThrownBy(() -> ResumeJson.parsePresentationJson(
            presentationJson(ResumeSections.KEYS.subList(0, 7))))
            .hasMessageContaining("必须包含全部 8 个章节");

        List<String> duplicated = new ArrayList<>(ResumeSections.KEYS);
        duplicated.set(7, ResumeSections.SKILLS);
        assertThatThrownBy(() -> ResumeJson.parsePresentationJson(presentationJson(duplicated)))
            .hasMessageContaining("章节重复");

        List<String> unknown = new ArrayList<>(ResumeSections.KEYS);
        unknown.set(7, "hobbies");
        assertThatThrownBy(() -> ResumeJson.parsePresentationJson(presentationJson(unknown)))
            .hasMessageContaining("不是支持的章节：hobbies");
    }

    @Test
    @DisplayName("默认展示设置沿用模板章节顺序与显隐")
    void defaultPresentationFollowsTemplate() {
        ResumeTemplateConfig config = new ResumeTemplateConfig();
        List<String> order = List.of(ResumeSections.SUMMARY, ResumeSections.INTENT,
            ResumeSections.EDUCATIONS, ResumeSections.EXPERIENCES, ResumeSections.PROJECTS,
            ResumeSections.SKILLS, ResumeSections.AWARDS, ResumeSections.CERTIFICATES);
        for (String key : order) {
            ResumeTemplateConfig.Section section = new ResumeTemplateConfig.Section();
            section.setKey(key);
            section.setTitle(ResumeSections.label(key));
            section.setVisible(!ResumeSections.INTENT.equals(key));
            config.getSections().add(section);
        }

        ResumePresentation presentation = ResumeDataSanitizer.defaultPresentation(config);

        assertThat(presentation.getSections()).extracting(ResumePresentation.Section::getKey)
            .containsExactlyElementsOf(order);
        assertThat(presentation.getSections().get(1).isVisible()).isFalse();
    }

    @Test
    @DisplayName("出参 Map 保留结构化字段，空串转 null")
    void toApiExposesStructuredData() {
        assertThat(ResumeJson.toApi("")).isNull();

        Object api = ResumeJson.toApi("{\"name\":\"张三\",\"educations\":[{\"school\":\"浙江大学\"}]}");
        assertThat(api).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) api;
        assertThat(map.get("name")).isEqualTo("张三");
        assertThat(map.get("educations")).isInstanceOf(List.class);
    }

    private static String presentationJson(List<String> keys) {
        List<String> rows = new ArrayList<>();
        for (String key : keys) {
            rows.add("{\"key\":\"" + key + "\",\"visible\":true}");
        }
        return "{\"sections\":[" + String.join(",", rows) + "]}";
    }
}
