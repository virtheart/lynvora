package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.service.impl.AgentRetrievalService.JobHit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 岗位推荐卡片的 A2UI v0.9 命令组装。
 *
 * <p>按官方命令集输出四类消息：createSurface → updateComponents → updateDataModel。
 * 卡片里的文字与标签全部用 {@code {"path": "/jobs/0/label"}} 绑定到数据模型，
 * 组件只描述结构，数据只出现在 updateDataModel 里——这样同一份组件树可以换数据重渲染，
 * 也和服务端“生成 UI、客户端给数据”的分工一致。
 *
 * <p>按钮动作按官方 {@code action.event} 结构写在组件里，context 是字面的一句话：
 * 前端拿到就能直接发回会话，不需要再回查数据模型。
 *
 * <p>目录（catalogId）由前端 registerCatalog 注册，组件名必须是
 * {@code lib/a2ui/catalog.ts} 里登记过的那些；这里多写一个目录外的组件，
 * 前端校验会直接报错而不是默默画不出来。
 */
final class AgentJobCardBuilder {

    private AgentJobCardBuilder() {
    }

    /** 最多画几张卡：再多会把对话淹没，剩下的让模型在正文里说 */
    static final int MAX_CARDS = 4;

    /**
     * 生成播给前端的命令序列。
     *
     * <p>卡上的岗位是模型挑好之后给的，条数由模型定；标题与副标题也是模型写的，
     * 服务端只在模型没写的时候兜一个默认文案。
     */
    static List<Map<String, Object>> compose(List<JobHit> jobs, String surfaceId,
                                             String title, String subtitle) {
        List<JobHit> picked = jobs.stream().limit(MAX_CARDS).toList();

        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

        List<Map<String, Object>> components = new ArrayList<>();
        List<String> jobRows = new ArrayList<>();

        for (int i = 0; i < picked.size(); i++) {
            JobHit job = picked.get(i);
            String index = String.valueOf(i);
            String rowId = "job-" + index;
            String infoId = "info-" + index;
            String titleId = "title-" + index;
            String tagsId = "tags-" + index;
            String actionId = "actions-" + index;
            jobRows.add(rowId);
            String label = label(job);

            List<String> tagIds = new ArrayList<>();
            addTag(components, tagIds, "tag-city-" + index, "/jobs/" + index + "/city", "blue");
            addTag(components, tagIds, "tag-edu-" + index, "/jobs/" + index + "/education", "default");
            addTag(components, tagIds, "tag-batch-" + index, "/jobs/" + index + "/batch", "purple");
            addTag(components, tagIds, "tag-deadline-" + index, "/jobs/" + index + "/deadline", "orange");

            components.add(AgentA2ui.component(titleId, "Text", Map.of(
                "text", AgentA2ui.bind("/jobs/" + index + "/label"),
                "variant", "h4")));
            components.add(AgentA2ui.component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
            components.add(AgentA2ui.component(infoId, "Column",
                Map.of("children", List.of(titleId, tagsId), "gap", 6)));

            List<String> actions = new ArrayList<>();
            String askId = "ask-" + index;
            components.add(AgentA2ui.component(askId, "Button", Map.of(
                "label", "问匹配度",
                "variant", "default",
                "size", "small",
                "action", AgentA2ui.action("prompt", Map.of(
                    "text", "帮我分析「" + label + "」这个岗位和我的匹配度，以及该怎么准备")))));
            actions.add(askId);

            String recordId = "record-" + index;
            components.add(AgentA2ui.component(recordId, "Button", Map.of(
                "label", "记投递",
                "variant", "default",
                "size", "small",
                "action", AgentA2ui.action("prompt", Map.of(
                    "text", "把「" + label + "」（岗位 ID=" + job.id() + "）加入我的求职进展")))));
            actions.add(recordId);

            String tailorId = "tailor-" + index;
            components.add(AgentA2ui.component(tailorId, "Button", Map.of(
                "label", "定制简历",
                "variant", "primary",
                "size", "small",
                "action", AgentA2ui.action("prompt", Map.of(
                    "text", "针对「" + label + "」（岗位 ID=" + job.id()
                        + "）帮我定制一份简历：先看我的个人信息和现有简历，再决定新建还是改写")))));
            actions.add(tailorId);

            // 没有原文链接就不给按钮：留一个点了没反应的按钮比没有更糟
            if (job.sourceUrl() != null && !job.sourceUrl().isBlank()) {
                String openId = "open-" + index;
                components.add(AgentA2ui.component(openId, "Button", Map.of(
                    "label", "看原公告",
                    "variant", "text",
                    "size", "small",
                    "action", AgentA2ui.action("open", Map.of("url", job.sourceUrl())))));
                actions.add(openId);
            }
            components.add(AgentA2ui.component(actionId, "Row",
                Map.of("children", actions, "gap", 4, "wrap", true)));
            components.add(AgentA2ui.component(rowId, "Row", Map.of(
                "children", List.of(infoId, actionId),
                "gap", 12,
                "justify", "space-between",
                "align", "center")));
        }

        components.add(AgentA2ui.component("list", "Column", Map.of("children", jobRows, "gap", 10)));
        components.add(AgentA2ui.component("root", "Card", Map.of(
            "title", title == null || title.isBlank() ? "推荐岗位" : title,
            "subtitle", AgentA2ui.bind("/summary"),
            "child", "list")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (JobHit job : picked) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", label(job));
            row.put("city", job.city());
            row.put("education", job.education());
            row.put("batch", job.batch());
            row.put("deadline", "公告未注明".equals(job.deadline()) ? null : "截止 " + job.deadline());
            rows.add(row);
        }
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/jobs", rows));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/summary",
            subtitle == null || subtitle.isBlank()
                ? "共 " + picked.size() + " 个 · 点击按钮可继续追问" : subtitle));

        return commands;
    }

    private static String label(JobHit job) {
        return job.company().isBlank() ? job.title() : job.company() + " · " + job.title();
    }

    private static void addTag(List<Map<String, Object>> components, List<String> ids,
                               String id, String path, String color) {
        components.add(AgentA2ui.component(id, "Tag", Map.of(
            "text", AgentA2ui.bind(path),
            "color", color)));
        ids.add(id);
    }
}
