package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.entity.vo.ResumeListItemVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 简历域会话卡片：我的简历、模板选择、写入结果、投递创建。
 *
 * <p>卡片按钮只做两件事：{@code navigate} 跳到站内页面、{@code prompt} 把一句话发回会话。
 * 真正的写入仍由模型调工具、走 HITL 确认——卡片不是另一条写路径。
 *
 * <p>命令形状是 A2UI v0.9：createSurface → updateComponents → updateDataModel。
 * 组件树描述结构，文字与标签绑到数据模型；按钮动作按官方 {@code action.event}
 * 结构写在组件里，context 用字面值，不依赖数据模型。
 */
final class AgentResumeCardBuilder {

    private AgentResumeCardBuilder() {
    }

    private static final int MAX_CARDS = 4;

    private static final Map<String, String> LAYOUT_LABELS = Map.of(
        "single", "单栏", "sidebar-left", "左侧信息栏", "sidebar-right", "右侧信息栏",
        "header-band", "页头色带", "timeline", "时间线");

    /** 我的简历列表卡 */
    static List<Map<String, Object>> resumeList(List<ResumeListItemVO> source, String surfaceId) {
        List<ResumeListItemVO> rows = source.stream().limit(MAX_CARDS).toList();
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

        List<Map<String, Object>> components = new ArrayList<>();
        List<String> itemIds = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            addResumeRow(components, itemIds, i, "/resumes/" + i, rows.get(i));
        }
        components.add(AgentA2ui.component("list", "Column", Map.of("children", itemIds, "gap", 12)));
        components.add(AgentA2ui.component("root", "Card", Map.of(
            "title", "我的简历",
            "subtitle", AgentA2ui.bind("/summary"),
            "child", "list")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));

        List<Map<String, Object>> data = new ArrayList<>();
        for (ResumeListItemVO row : rows) {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("title", row.title());
            item.put("template", row.templateName());
            item.put("version", "v" + row.versionCount());
            item.put("target", row.targetPositionLabel());
            item.put("meta", row.draftDirty() ? "有未保存修改" : "已保存");
            data.add(item);
        }
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/resumes", data));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/summary",
            "共 " + source.size() + " 份" + (source.size() > MAX_CARDS ? "，显示前 " + MAX_CARDS + " 份" : "")));
        return commands;
    }

    /** 单份简历卡：创建/更新成功后给一个打开入口 */
    static List<Map<String, Object>> resume(String surfaceId, String cardTitle, ResumeVO resume,
                                            String hint) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(AgentA2ui.component("name", "Text", Map.of(
            "text", AgentA2ui.bind("/name"), "variant", "h4")));
        List<String> tagIds = new ArrayList<>();
        addTag(components, tagIds, "tag-template", "/template", "blue");
        addTag(components, tagIds, "tag-version", "/version", "purple");
        addTag(components, tagIds, "tag-target", "/target", "orange");
        components.add(AgentA2ui.component("tags", "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
        components.add(AgentA2ui.component("hint", "Text", Map.of(
            "text", AgentA2ui.bind("/hint"), "variant", "caption", "color", "secondary")));

        List<String> actions = new ArrayList<>();
        components.add(AgentA2ui.component("open", "Button", Map.of(
            "label", "打开简历",
            "variant", "primary",
            "size", "small",
            "action", AgentA2ui.action("navigate", Map.of("url", "/resume/" + resume.id())))));
        actions.add("open");
        components.add(AgentA2ui.component("ai", "Button", Map.of(
            "label", "继续让 AI 改",
            "variant", "text",
            "size", "small",
            "action", AgentA2ui.action("prompt", Map.of(
                "text", "继续帮我优化《" + resume.title() + "》（resumeId=" + resume.id() + "）")))));
        actions.add("ai");
        components.add(AgentA2ui.component("actions", "Row", Map.of("children", actions, "gap", 4, "wrap", true)));
        components.add(AgentA2ui.component("col", "Column", Map.of(
            "children", List.of("name", "tags", "hint", "actions"), "gap", 8)));
        components.add(AgentA2ui.component("root", "Card", Map.of("title", cardTitle, "child", "col")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/name", resume.title()));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/template", resume.templateName()));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/version", "v" + resume.versionCount()));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/target", resume.targetPositionLabel()));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/hint", hint));
        return commands;
    }

    /** 可选模板卡：免费用户超出权益的模板引导到会员页 */
    static List<Map<String, Object>> templates(List<ResumeTemplateVO> source, String surfaceId) {
        List<ResumeTemplateVO> rows = source.stream().limit(MAX_CARDS).toList();
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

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

            components.add(AgentA2ui.component(nameId, "Text", Map.of(
                "text", AgentA2ui.bind("/templates/" + index + "/name"), "variant", "h4")));
            List<String> tagIds = new ArrayList<>();
            addTag(components, tagIds, "tag-category-" + index, "/templates/" + index + "/category", "cyan");
            addTag(components, tagIds, "tag-tier-" + index, "/templates/" + index + "/tier", "gold");
            addTag(components, tagIds, "tag-layout-" + index, "/templates/" + index + "/layout", "blue");
            components.add(AgentA2ui.component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
            components.add(AgentA2ui.component(descId, "Text", Map.of(
                "text", AgentA2ui.bind("/templates/" + index + "/description"),
                "variant", "caption", "color", "secondary")));
            components.add(AgentA2ui.component(infoId, "Column",
                Map.of("children", List.of(nameId, tagsId, descId), "gap", 6)));

            List<String> actions = new ArrayList<>();
            String useId = "use-" + index;
            if (row.usable()) {
                components.add(AgentA2ui.component(useId, "Button", Map.of(
                    "label", "用这套新建",
                    "variant", "primary",
                    "size", "small",
                    "action", AgentA2ui.action("prompt", Map.of(
                        "text", "用模板《" + row.name() + "》（templateId=" + row.id()
                            + "）帮我新建一份简历，先从个人信息填充内容")))));
            } else {
                components.add(AgentA2ui.component(useId, "Button", Map.of(
                    "label", "会员可用",
                    "variant", "default",
                    "size", "small",
                    "action", AgentA2ui.action("navigate", Map.of("url", "/benefits")))));
            }
            actions.add(useId);
            components.add(AgentA2ui.component(actionId, "Row", Map.of("children", actions, "gap", 4)));
            components.add(AgentA2ui.component(rowId, "Row", Map.of(
                "children", List.of(infoId, actionId),
                "gap", 12,
                "justify", "space-between",
                "align", "center",
                "wrap", true)));
        }
        components.add(AgentA2ui.component("list", "Column", Map.of("children", itemIds, "gap", 12)));
        components.add(AgentA2ui.component("root", "Card", Map.of(
            "title", "可用模板",
            "subtitle", AgentA2ui.bind("/summary"),
            "child", "list")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));

        List<Map<String, Object>> data = new ArrayList<>();
        for (ResumeTemplateVO row : rows) {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("name", row.name());
            item.put("category", row.categoryName());
            item.put("tier", "free".equals(row.tier()) ? "免费" : "会员");
            item.put("layout", LAYOUT_LABELS.getOrDefault(
                row.config().getLayout(), row.config().getLayout()));
            item.put("description", row.description());
            data.add(item);
        }
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/templates", data));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/summary",
            "共 " + source.size() + " 套" + (source.size() > MAX_CARDS ? "，显示前 " + MAX_CARDS + " 套" : "")));
        return commands;
    }

    /** 投递已创建：给「看进展」和「继续定制简历」两条去路 */
    static List<Map<String, Object>> applicationCreated(String surfaceId, Long applicationId,
                                                        String label) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(AgentA2ui.component("label", "Text", Map.of(
            "text", AgentA2ui.bind("/label"), "variant", "h4")));
        components.add(AgentA2ui.component("hint", "Text", Map.of(
            "text", "已记入求职进展。接下来可以针对这个岗位定制简历。",
            "variant", "caption", "color", "secondary")));
        components.add(AgentA2ui.component("progress", "Button", Map.of(
            "label", "查看求职进展",
            "variant", "default",
            "size", "small",
            "action", AgentA2ui.action("navigate", Map.of("url", "/progress")))));
        components.add(AgentA2ui.component("resume", "Button", Map.of(
            "label", "定制简历",
            "variant", "primary",
            "size", "small",
            "action", AgentA2ui.action("prompt", Map.of(
                "text", "针对「" + label + "」（applicationId=" + applicationId + "）帮我定制一份简历")))));
        components.add(AgentA2ui.component("actions", "Row",
            Map.of("children", List.of("progress", "resume"), "gap", 6, "wrap", true)));
        components.add(AgentA2ui.component("col", "Column",
            Map.of("children", List.of("label", "hint", "actions"), "gap", 8)));
        components.add(AgentA2ui.component("root", "Card", Map.of("title", "已加入求职进展", "child", "col")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/label", label));
        return commands;
    }

    private static void addResumeRow(List<Map<String, Object>> components, List<String> itemIds,
                                     int index, String basePath, ResumeListItemVO row) {
        String rowId = "resume-" + index;
        String infoId = "info-" + index;
        String titleId = "title-" + index;
        String tagsId = "tags-" + index;
        String metaId = "meta-" + index;
        String actionsId = "actions-" + index;
        itemIds.add(rowId);

        components.add(AgentA2ui.component(titleId, "Text", Map.of(
            "text", AgentA2ui.bind(basePath + "/title"), "variant", "h4")));
        List<String> tagIds = new ArrayList<>();
        addTag(components, tagIds, "tag-template-" + index, basePath + "/template", "blue");
        addTag(components, tagIds, "tag-version-" + index, basePath + "/version", "purple");
        addTag(components, tagIds, "tag-target-" + index, basePath + "/target", "orange");
        components.add(AgentA2ui.component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
        components.add(AgentA2ui.component(metaId, "Text", Map.of(
            "text", AgentA2ui.bind(basePath + "/meta"),
            "variant", "caption", "color", "secondary")));
        components.add(AgentA2ui.component(infoId, "Column",
            Map.of("children", List.of(titleId, tagsId, metaId), "gap", 6)));

        List<String> actions = new ArrayList<>();
        components.add(AgentA2ui.component("open-" + index, "Button", Map.of(
            "label", "打开",
            "variant", "primary",
            "size", "small",
            "action", AgentA2ui.action("navigate", Map.of("url", "/resume/" + row.id())))));
        actions.add("open-" + index);
        components.add(AgentA2ui.component("ai-" + index, "Button", Map.of(
            "label", "AI 修改",
            "variant", "text",
            "size", "small",
            "action", AgentA2ui.action("prompt", Map.of(
                "text", "帮我看看《" + row.title() + "》（resumeId=" + row.id()
                    + "）现在的内容，并给出下一步优化建议")))));
        actions.add("ai-" + index);
        components.add(AgentA2ui.component(actionsId, "Row",
            Map.of("children", actions, "gap", 4, "wrap", true)));

        components.add(AgentA2ui.component(rowId, "Row", Map.of(
            "children", List.of(infoId, actionsId),
            "gap", 12,
            "justify", "space-between",
            "align", "center",
            "wrap", true)));
    }

    private static void addTag(List<Map<String, Object>> components, List<String> ids,
                               String id, String path, String color) {
        components.add(AgentA2ui.component(id, "Tag", Map.of(
            "text", AgentA2ui.bind(path),
            "color", color)));
        ids.add(id);
    }
}
