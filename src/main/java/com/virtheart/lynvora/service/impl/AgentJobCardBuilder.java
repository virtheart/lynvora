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
 * <p>目录（catalogId）由前端 registerCatalog 注册，组件名必须是
 * {@code lib/a2ui/catalog.ts} 里登记过的那些；这里多写一个目录外的组件，
 * 前端校验会直接报错而不是默默画不出来。
 */
final class AgentJobCardBuilder {

    private AgentJobCardBuilder() {
    }

    /** 目录标识，必须与前端 LYnvoraCatalog.catalogId 一致 */
    private static final String CATALOG_ID = "lynvora.chat.v1";

    /** 最多画几张卡：再多会把对话淹没，剩下的让模型在正文里说 */
    private static final int MAX_CARDS = 4;

    /** 生成播给前端的命令序列 */
    static List<Map<String, Object>> compose(List<JobHit> jobs, String surfaceId) {
        List<JobHit> picked = jobs.stream().limit(MAX_CARDS).toList();

        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of(
            "surfaceId", surfaceId,
            "catalogId", CATALOG_ID)));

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

            List<String> tagIds = new ArrayList<>();
            addTag(components, tagIds, "tag-city-" + index, "/jobs/" + index + "/city", "blue");
            addTag(components, tagIds, "tag-edu-" + index, "/jobs/" + index + "/education", "default");
            addTag(components, tagIds, "tag-batch-" + index, "/jobs/" + index + "/batch", "purple");
            addTag(components, tagIds, "tag-deadline-" + index, "/jobs/" + index + "/deadline", "orange");

            components.add(component(titleId, "Text", Map.of(
                "text", Map.of("path", "/jobs/" + index + "/label"),
                "variant", "h4")));
            components.add(component(tagsId, "Row", Map.of("children", tagIds, "gap", 6, "wrap", true)));
            components.add(component(infoId, "Column",
                Map.of("children", List.of(titleId, tagsId), "gap", 6)));

            List<String> actions = new ArrayList<>();
            String askId = "ask-" + index;
            components.add(component(askId, "Button", Map.of(
                "label", "问匹配度",
                "variant", "default",
                "size", "small",
                "action", Map.of("name", "ask", "context", Map.of("jobIndex", i)))));
            actions.add(askId);

            String recordId = "record-" + index;
            components.add(component(recordId, "Button", Map.of(
                "label", "记投递",
                "variant", "default",
                "size", "small",
                "action", Map.of("name", "prompt",
                    "context", Map.of("text", Map.of("path", "/jobs/" + index + "/recordPrompt"))))));
            actions.add(recordId);

            String tailorId = "tailor-" + index;
            components.add(component(tailorId, "Button", Map.of(
                "label", "定制简历",
                "variant", "primary",
                "size", "small",
                "action", Map.of("name", "prompt",
                    "context", Map.of("text", Map.of("path", "/jobs/" + index + "/resumePrompt"))))));
            actions.add(tailorId);

            // 没有原文链接就不给按钮：留一个点了没反应的按钮比没有更糟
            if (job.sourceUrl() != null && !job.sourceUrl().isBlank()) {
                String openId = "open-" + index;
                components.add(component(openId, "Button", Map.of(
                    "label", "看原公告",
                    "variant", "text",
                    "size", "small",
                    "action", Map.of("name", "open",
                        "context", Map.of("url", Map.of("path", "/jobs/" + index + "/url"))))));
                actions.add(openId);
            }
            components.add(component(actionId, "Row",
                Map.of("children", actions, "gap", 4, "wrap", true)));
            components.add(component(rowId, "Row", Map.of(
                "children", List.of(infoId, actionId),
                "gap", 12,
                "justify", "space-between",
                "align", "center")));
        }

        components.add(component("list", "Column", Map.of("children", jobRows, "gap", 10)));
        components.add(component("root", "Card", Map.of(
            "title", "推荐岗位",
            "subtitle", Map.of("path", "/summary"),
            "child", "list")));

        commands.add(command("updateComponents", Map.of(
            "surfaceId", surfaceId,
            "components", components)));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (JobHit job : picked) {
            String label = job.company().isBlank() ? job.title() : job.company() + " · " + job.title();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", label);
            row.put("city", job.city());
            row.put("education", job.education());
            row.put("batch", job.batch());
            row.put("deadline", "公告未注明".equals(job.deadline()) ? null : "截止 " + job.deadline());
            row.put("url", job.sourceUrl());
            row.put("recordPrompt", "把「" + label + "」（岗位 ID=" + job.id() + "）加入我的求职进展");
            row.put("resumePrompt", "针对「" + label + "」（岗位 ID=" + job.id()
                + "）帮我定制一份简历：先看我的个人信息和现有简历，再决定新建还是改写");
            rows.add(row);
        }
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId,
            "path", "/jobs",
            "value", rows)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId,
            "path", "/summary",
            "value", "共 " + picked.size() + " 个 · 点击按钮可继续追问")));

        return commands;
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
