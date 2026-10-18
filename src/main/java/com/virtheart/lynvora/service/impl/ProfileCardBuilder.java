package com.virtheart.lynvora.service.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人信息相关的 A2UI 卡片：待确认变更卡、资料补全卡。
 *
 * <p>两张卡都用数据绑定：变更卡的状态文案绑 {@code /status}、按钮可见性绑 {@code /pending}，
 * 用户点确认后前端补一条 updateDataModel 就能把卡片翻成「已应用」，不需要重建组件树。
 */
final class ProfileCardBuilder {

    private ProfileCardBuilder() {
    }

    private static final String CATALOG_ID = "lynvora.chat.v1";

    /** 待确认动作卡：确认 / 取消两个按钮，点了才真正执行 */
    static List<Map<String, Object>> confirmAction(String surfaceId, String actionId,
                                                   String kindLabel, String summary) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("title", "Text", Map.of(
            "text", "需要你确认的修改",
            "variant", "h4")));
        components.add(component("section", "Tag", Map.of(
            "text", kindLabel,
            "color", "blue")));
        components.add(component("summary", "Text", Map.of(
            "text", Map.of("path", "/summary"),
            "variant", "body")));
        components.add(component("status", "Text", Map.of(
            "text", Map.of("path", "/status"),
            "variant", "caption",
            "color", "secondary")));

        List<String> actionIds = new ArrayList<>();
        components.add(component("confirm", "Button", Map.of(
            "label", "确认写入",
            "variant", "primary",
            "size", "small",
            "action", Map.of("name", "confirm_action",
                "context", Map.of("actionId", actionId)))));
        actionIds.add("confirm");
        components.add(component("cancel", "Button", Map.of(
            "label", "取消",
            "variant", "text",
            "size", "small",
            "action", Map.of("name", "cancel_action",
                "context", Map.of("actionId", actionId)))));
        actionIds.add("cancel");
        components.add(component("actions", "Row", Map.of(
            "children", actionIds,
            "gap", 8,
            "visible", Map.of("path", "/pending"))));

        components.add(component("col", "Column", Map.of(
            "children", List.of("title", "section", "summary", "status", "actions"),
            "gap", 8)));
        components.add(component("root", "Card", Map.of("child", "col")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/summary", "value", summary)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/status", "value", "点「确认写入」后才会真正执行")));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/pending", "value", true)));
        return commands;
    }

    /** 资料补全卡：列出缺什么，给一个跳转个人中心的按钮 */
    static List<Map<String, Object>> completeProfile(String surfaceId, List<String> missing,
                                                     int completeness) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID)));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("title", "Text", Map.of(
            "text", "完善个人信息，推荐会更准",
            "variant", "h4")));
        components.add(component("hint", "Text", Map.of(
            "text", Map.of("path", "/hint"),
            "variant", "body")));
        components.add(component("progress", "Text", Map.of(
            "text", Map.of("path", "/progress"),
            "variant", "caption",
            "color", "secondary")));
        components.add(component("go", "Button", Map.of(
            "label", "去完善",
            "variant", "primary",
            "size", "small",
            "action", Map.of("name", "open", "context", Map.of("url", "/account/profile")))));
        components.add(component("actions", "Row", Map.of("children", List.of("go"), "gap", 8)));
        components.add(component("col", "Column", Map.of(
            "children", List.of("title", "hint", "progress", "actions"),
            "gap", 8)));
        components.add(component("root", "Card", Map.of("child", "col")));

        commands.add(command("updateComponents", Map.of("surfaceId", surfaceId, "components", components)));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/hint",
            "value", "还缺：" + String.join("、", missing))));
        commands.add(command("updateDataModel", Map.of(
            "surfaceId", surfaceId, "path", "/progress",
            "value", "当前完整度 " + completeness + "%")));
        return commands;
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
