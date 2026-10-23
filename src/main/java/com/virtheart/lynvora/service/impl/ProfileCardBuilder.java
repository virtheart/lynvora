package com.virtheart.lynvora.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 个人信息相关的 A2UI 卡片：待确认变更卡。
 *
 * <p>卡片用数据绑定：状态文案绑 {@code /status}、按钮可见性绑 {@code /pending}、
 * 按钮禁用态绑 {@code /busy}。用户点确认后前端补几条 updateDataModel 就能把卡片
 * 翻成「已应用」并锁住按钮，不需要重建组件树。
 */
final class ProfileCardBuilder {

    private ProfileCardBuilder() {
    }

    /**
     * 确认卡的文案。
     *
     * @param title        卡片标题，写清这是什么操作
     * @param tag          操作分类标签
     * @param confirmLabel 确认按钮文字，如「确认删除」
     * @param status       未确认时的状态提示
     * @param danger       是否是不可逆操作，确认按钮与标签改用警示色
     */
    record ConfirmCopy(String title, String tag, String confirmLabel, String status,
                       boolean danger) {
    }

    /** 一项待执行动作：标签写动作类别，摘要写这次具体改什么 */
    record ConfirmItem(String tag, String summary) {
    }

    /**
     * 待确认动作卡：确认 / 取消两个按钮，点了才真正执行。
     *
     * <p>一张卡列出本轮全部待执行动作——恢复回合时前端会一次性确认整批，
     * 卡片只显示第一项会让用户以为只改了一处。
     */
    static List<Map<String, Object>> confirmAction(String surfaceId, String actionId,
                                                   ConfirmCopy copy, List<ConfirmItem> items) {
        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));

        List<Map<String, Object>> components = new ArrayList<>();
        components.add(AgentA2ui.component("title", "Text", Map.of(
            "text", copy.title(),
            "variant", "h4")));
        components.add(AgentA2ui.component("section", "Tag", Map.of(
            "text", copy.tag(),
            "color", copy.danger() ? "red" : "blue")));

        List<String> contentIds = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            ConfirmItem item = items.get(index);
            String tagId = "item-tag-" + index;
            String textId = "item-text-" + index;
            String rowId = "item-" + index;
            components.add(AgentA2ui.component(tagId, "Tag", Map.of(
                "text", item.tag(),
                "color", "删除简历".equals(item.tag()) ? "red" : "blue")));
            components.add(AgentA2ui.component(textId, "Text", Map.of(
                "text", item.summary(),
                "variant", "body")));
            components.add(AgentA2ui.component(rowId, "Row", Map.of(
                "children", List.of(tagId, textId),
                "gap", 8,
                "align", "flex-start",
                "wrap", true)));
            contentIds.add(rowId);
        }

        components.add(AgentA2ui.component("status", "Text", Map.of(
            "text", AgentA2ui.bind("/status"),
            "variant", "caption",
            "color", "secondary")));

        List<String> actionIds = new ArrayList<>();
        components.add(AgentA2ui.component("confirm", "Button", Map.of(
            "label", copy.confirmLabel(),
            "variant", "primary",
            "danger", copy.danger(),
            "size", "small",
            "disabled", AgentA2ui.bind("/busy"),
            "action", AgentA2ui.action("confirm_action", Map.of("actionId", actionId)))));
        actionIds.add("confirm");
        components.add(AgentA2ui.component("cancel", "Button", Map.of(
            "label", "取消",
            "variant", "text",
            "size", "small",
            "disabled", AgentA2ui.bind("/busy"),
            "action", AgentA2ui.action("cancel_action", Map.of("actionId", actionId)))));
        actionIds.add("cancel");
        components.add(AgentA2ui.component("actions", "Row", Map.of(
            "children", actionIds,
            "gap", 8,
            "visible", AgentA2ui.bind("/pending"))));

        List<String> columnIds = new ArrayList<>();
        columnIds.add("title");
        columnIds.add("section");
        columnIds.addAll(contentIds);
        columnIds.add("status");
        columnIds.add("actions");
        components.add(AgentA2ui.component("col", "Column", Map.of("children", columnIds, "gap", 8)));
        components.add(AgentA2ui.component("root", "Card", Map.of("child", "col")));

        commands.add(AgentA2ui.updateComponents(surfaceId, components));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/status", copy.status()));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/pending", true));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/busy", false));
        return commands;
    }
}
