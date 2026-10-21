package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.entity.vo.ResumeListItemVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 简历域会话卡片：我的简历、模板选择、写入结果、投递创建。
 *
 * <p>卡片按钮只做两件事：{@code navigate} 跳到站内页面、{@code prompt} 把一句话发回会话。
 * 真正的写入仍由模型调工具、走 HITL 确认——卡片不是另一条写路径。
 */
final class AgentResumeCardBuilder {

    private AgentResumeCardBuilder() {
    }

    private static final String CATALOG_ID = "lynvora.chat.v1";

    private static final int MAX_CARDS = 4;

    private static final Map<String, String> LAYOUT_LABELS = Map.of(
        "single", "单栏", "sidebar-left", "左侧信息栏", "sidebar-right", "右侧信息栏",
        "header-band", "页头色带", "timeline", "时间线");

    /** 我的简历列表卡 */
    static List<Map<String, Object>> resumeList(List<ResumeListItemVO> source, String surfaceId) {
        List<ResumeListItemVO> rows = source.stream().limit(MAX_CARDS).toList();
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        List<String> itemIds = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            addResumeRow(components, itemIds, i, "/resumes/" + i);
        }
        components.add(component("list", "Column", Map.of("children", itemIds, "gap", 12)));
        components.add(component("root", "Card", Map.of(
            "title", "我的简历",
            "subtitle", Map.of("path", "/summary"),
            "child", "list")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));

        List<Map<String, Object>> data = new ArrayList<>();
        for (ResumeListItemVO row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("title", row.title());
            item.put("template", row.templateName());
            item.put("version", "v" + row.versionCount());
            item.put("target", row.targetPositionLabel());
            item.put("meta", row.draftDirty() ? "有未保存修改" : "已保存");
            item.put("url", "/resume/" + row.id());
            item.put("prompt", "帮我看看《" + row.title() + "》（resumeId=" + row.id()
                + "）现在的内容，并给出下一步优化建议");
            data.add(item);
        }
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/resumes", "value", data)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/summary",
            "value", "共 " + source.size() + " 份" + (source.size() > MAX_CARDS ? "，显示前 " + MAX_CARDS + " 份" : ""))));
        return commands;
    }

    /** 单份简历卡：创建/更新成功后给一个打开入口 */
    static List<Map<String, Object>> resume(String surfaceId, String cardTitle, ResumeVO resume,
                                            String hint) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("name", "Text", Map.of(
            "text", Map.of("path", "/name"), "variant", "h4")));
        List<String> tagIds = new ArrayList<>();
        addTag(components, tagIds, "tag-template", "/template", "blue");
        addTag(components, tagIds, "tag-version", "/version", "purple");
        addTag(components, tagIds, "tag-target", "/target", "orange");
        components.add(component("tags", "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
        components.add(component("hint", "Text", Map.of(
            "text", Map.of("path", "/hint"), "variant", "caption", "color", "secondary")));

        List<String> actions = new ArrayList<>();
        components.add(component("open", "Button", Map.of(
            "label", "打开简历",
            "variant", "primary",
            "size", "small",
            "action", Map.of("name", "navigate",
                "context", Map.of("url", Map.of("path", "/url"))))));
        actions.add("open");
        components.add(component("ai", "Button", Map.of(
            "label", "继续让 AI 改",
            "variant", "text",
            "size", "small",
            "action", Map.of("name", "prompt",
                "context", Map.of("text", Map.of("path", "/prompt"))))));
        actions.add("ai");
        components.add(component("actions", "Row", Map.of("children", actions, "gap", 4, "wrap", true)));
        components.add(component("col", "Column", Map.of(
            "children", List.of("name", "tags", "hint", "actions"), "gap", 8)));
        components.add(component("root", "Card", Map.of("title", cardTitle, "child", "col")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/name",
            "value", resume.title())));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/template",
            "value", resume.templateName())));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/version",
            "value", "v" + resume.versionCount())));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/target",
            "value", resume.targetPositionLabel())));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/hint",
            "value", hint)));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/url",
            "value", "/resume/" + resume.id())));
        commands.add(command("updateDataModel", Map.of("surfaceId", surfaceId, "path", "/prompt",
            "value", "继续帮我优化《" + resume.title() + "》（resumeId=" + resume.id() + "）")));
        return commands;
    }

    /** 可选模板卡：免费用户超出权益的模板引导到会员页 */
    static List<Map<String, Object>> templates(List<ResumeTemplateVO> source, String surfaceId) {
        List<ResumeTemplateVO> rows = source.stream().limit(MAX_CARDS).toList();
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        List<String> itemIds = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            ResumeTemplateVO row = rows.get(i);
            String index = String.valueOf(i);
            String rowId = "template-" + index;
            String infoId = "info-" + index;
            String nameId = "name-" + index;
            String tagsId = "tags-" + index;
            String descId = "desc-" + index;
            String actionId = "action-" + index;
            itemIds.add(rowId);

            components.add(component(nameId, "Text", Map.of(
                "text", Map.of("path", "/templates/" + index + "/name"), "variant", "h4")));
            List<String> tagIds = new ArrayList<>();
            addTag(components, tagIds, "tag-category-" + index, "/templates/" + index + "/category", "cyan");
            addTag(components, tagIds, "tag-tier-" + index, "/templates/" + index + "/tier", "gold");
            addTag(components, tagIds, "tag-layout-" + index, "/templates/" + index + "/layout", "blue");
            components.add(component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
            components.add(component(descId, "Text", Map.of(
                "text", Map.of("path", "/templates/" + index + "/description"),
                "variant", "caption", "color", "secondary")));
            components.add(component(infoId, "Column",
                Map.of("children", List.of(nameId, tagsId, descId), "gap", 6)));

            List<String> actions = new ArrayList<>();
            String useId = "use-" + index;
            if (row.usable()) {
                components.add(component(useId, "Button", Map.of(
                    "label", "用这套新建",
                    "variant", "primary",
                    "size", "small",
                    "action", Map.of("name", "prompt",
                        "context", Map.of("text", Map.of("path", "/templates/" + index + "/prompt"))))));
            } else {
                components.add(component(useId, "Button", Map.of(
                    "label", "会员可用",
                    "variant", "default",
                    "size", "small",
                    "action", Map.of("name", "navigate",
                        "context", Map.of("url", "/benefits")))));
            }
            actions.add(useId);
            components.add(component(actionId, "Row", Map.of("children", actions, "gap", 4)));
            components.add(component(rowId, "Row", Map.of(
                "children", List.of(infoId, actionId),
                "gap", 12,
                "justify", "space-between",
                "align", "center",
                "wrap", true)));
        }
        components.add(component("list", "Column", Map.of("children", itemIds, "gap", 12)));
        components.add(component("root", "Card", Map.of(
            "title", "可用模板",
            "subtitle", Map.of("path", "/summary"),
            "child", "list")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));

        List<Map<String, Object>> data = new ArrayList<>();
        for (ResumeTemplateVO row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", row.name());
            item.put("category", row.categoryName());
            item.put("tier", "free".equals(row.tier()) ? "免费" : "会员");
            item.put("layout", LAYOUT_LABELS.getOrDefault(
                row.config().getLayout(), row.config().getLayout()));
            item.put("description", row.description());
            item.put("prompt", "用模板《" + row.name() + "》（templateId=" + row.id()
                + "）帮我新建一份简历，先从个人信息填充内容");
            data.add(item);
        }
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/templates", "value", data)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/summary", "value",
            "共 " + source.size() + " 套" + (source.size() > MAX_CARDS ? "，显示前 " + MAX_CARDS + " 套" : ""))));
        return commands;
    }

    /** 投递已创建：给「看进展」和「继续定制简历」两条去路 */
    static List<Map<String, Object>> applicationCreated(String surfaceId, Long applicationId,
                                                        String label) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("label", "Text", Map.of(
            "text", Map.of("path", "/label"), "variant", "h4")));
        components.add(component("hint", "Text", Map.of(
            "text", "已记入求职进展。接下来可以针对这个岗位定制简历。",
            "variant", "caption", "color", "secondary")));
        components.add(component("progress", "Button", Map.of(
            "label", "查看求职进展",
            "variant", "default",
            "size", "small",
            "action", Map.of("name", "navigate", "context", Map.of("url", "/progress")))));
        components.add(component("resume", "Button", Map.of(
            "label", "定制简历",
            "variant", "primary",
            "size", "small",
            "action", Map.of("name", "prompt",
                "context", Map.of("text", Map.of("path", "/prompt"))))));
        components.add(component("actions", "Row",
            Map.of("children", List.of("progress", "resume"), "gap", 6, "wrap", true)));
        components.add(component("col", "Column",
            Map.of("children", List.of("label", "hint", "actions"), "gap", 8)));
        components.add(component("root", "Card", Map.of("title", "已加入求职进展", "child", "col")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/label", "value", label)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/prompt",
            "value", "针对「" + label + "」（applicationId=" + applicationId
                + "）帮我定制一份简历")));
        return commands;
    }

    private static void addResumeRow(List<Map<String, Object>> components, List<String> itemIds,
                                     int index, String basePath) {
        String rowId = "resume-" + index;
        String infoId = "info-" + index;
        String titleId = "title-" + index;
        String tagsId = "tags-" + index;
        String metaId = "meta-" + index;
        String actionsId = "actions-" + index;
        itemIds.add(rowId);

        components.add(component(titleId, "Text", Map.of(
            "text", Map.of("path", basePath + "/title"), "variant", "h4")));
        List<String> tagIds = new ArrayList<>();
        addTag(components, tagIds, "tag-template-" + index, basePath + "/template", "blue");
        addTag(components, tagIds, "tag-version-" + index, basePath + "/version", "purple");
        addTag(components, tagIds, "tag-target-" + index, basePath + "/target", "orange");
        components.add(component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
        components.add(component(metaId, "Text", Map.of(
            "text", Map.of("path", basePath + "/meta"),
            "variant", "caption", "color", "secondary")));
        components.add(component(infoId, "Column",
            Map.of("children", List.of(titleId, tagsId, metaId), "gap", 6)));

        List<String> actions = new ArrayList<>();
        components.add(component("open-" + index, "Button", Map.of(
            "label", "打开",
            "variant", "primary",
            "size", "small",
            "action", Map.of("name", "navigate",
                "context", Map.of("url", Map.of("path", basePath + "/url"))))));
        actions.add("open-" + index);
        components.add(component("ai-" + index, "Button", Map.of(
            "label", "AI 修改",
            "variant", "text",
            "size", "small",
            "action", Map.of("name", "prompt",
                "context", Map.of("text", Map.of("path", basePath + "/prompt"))))));
        actions.add("ai-" + index);
        components.add(component(actionsId, "Row",
            Map.of("children", actions, "gap", 4, "wrap", true)));

        components.add(component(rowId, "Row", Map.of(
            "children", List.of(infoId, actionsId),
            "gap", 12,
            "justify", "space-between",
            "align", "center",
            "wrap", true)));
    }

    private static void addTag(List<Map<String, Object>> components, List<String> ids,
                               String id, String path, String color) {
        components.add(component(id, "Tag", Map.of(
            "text", Map.of("path", path),
            "color", color)));
        ids.add(id);
    }

    private static Map<String, Object> command(String name, Map<String, Object> body) {
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("version", "v0.9");
        command.put(name, body);
        return command;
    }

    private static Map<String, Object> component(String id, String component, Map<String, Object> props) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("component", component);
        node.putAll(props);
        return node;
    }
}
