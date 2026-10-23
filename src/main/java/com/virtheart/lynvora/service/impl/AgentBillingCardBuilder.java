package com.virtheart.lynvora.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 会员与额度卡片。
 *
 * <p>两种卡都只给一个出口：去 {@code /benefits}。开通与购买都在站内完成，
 * 会话里不搞第二套支付入口。
 */
final class AgentBillingCardBuilder {

    private AgentBillingCardBuilder() {
    }

    /** 会员权益清单：卡上写清楚会员能做什么，比一句「请开通会员」有用 */
    private static final List<String> MEMBER_FEATURES = List.of(
        "AI 无限改写", "简历 20 份", "版本不限", "会员模板");

    private static final List<String> MEMBER_FEATURE_COLORS = List.of(
        "blue", "purple", "orange", "green");

    /** 会员卡：权益 + 开通入口 */
    static List<Map<String, Object>> membership(String surfaceId, String title, String reason,
                                                boolean active) {
        List<Map<String, Object>> components = new ArrayList<>();
        components.add(AgentA2ui.component("reason", "Text", Map.of(
            "text", AgentA2ui.bind("/reason"),
            "variant", "body")));

        List<String> featureIds = new ArrayList<>();
        for (int i = 0; i < MEMBER_FEATURES.size(); i++) {
            String id = "feature-" + i;
            featureIds.add(id);
            components.add(AgentA2ui.component(id, "Tag", Map.of(
                "text", MEMBER_FEATURES.get(i),
                "color", MEMBER_FEATURE_COLORS.get(i))));
        }
        components.add(AgentA2ui.component("features", "Row", Map.of(
            "children", featureIds,
            "gap", 6,
            "wrap", true)));

        components.add(AgentA2ui.component("status", "Text", Map.of(
            "text", AgentA2ui.bind("/status"),
            "variant", "caption",
            "color", "secondary")));
        components.add(AgentA2ui.component("open", "Button", Map.of(
            "label", active ? "查看会员" : "去开通会员",
            "variant", "primary",
            "size", "small",
            "action", AgentA2ui.action("navigate", Map.of("url", "/benefits")))));
        components.add(AgentA2ui.component("actions", "Row", Map.of(
            "children", List.of("open"),
            "gap", 6)));
        components.add(AgentA2ui.component("col", "Column", Map.of(
            "children", List.of("reason", "features", "status", "actions"),
            "gap", 8)));
        components.add(AgentA2ui.component("root", "Card", Map.of(
            "title", title == null || title.isBlank() ? "会员权益" : title,
            "child", "col")));

        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));
        commands.add(AgentA2ui.updateComponents(surfaceId, components));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/reason",
            reason == null || reason.isBlank() ? "会员才能让 AI 直接改写简历与定制简历。" : reason));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/status",
            active ? "会员有效期内，AI 写作不限次数。" : "当前未开通会员，开通后 AI 才能直接写入简历。"));
        return commands;
    }

    /** 额度卡：余额 + 购买入口 */
    static List<Map<String, Object>> credits(String surfaceId, String title, int balance) {
        List<Map<String, Object>> components = new ArrayList<>();
        components.add(AgentA2ui.component("balance", "Text", Map.of(
            "text", AgentA2ui.bind("/balance"),
            "variant", "h4")));
        components.add(AgentA2ui.component("hint", "Text", Map.of(
            "text", AgentA2ui.bind("/hint"),
            "variant", "caption",
            "color", "secondary")));
        components.add(AgentA2ui.component("open", "Button", Map.of(
            "label", "购买 Credits",
            "variant", "primary",
            "size", "small",
            "action", AgentA2ui.action("navigate", Map.of("url", "/benefits")))));
        components.add(AgentA2ui.component("actions", "Row", Map.of(
            "children", List.of("open"),
            "gap", 6)));
        components.add(AgentA2ui.component("col", "Column", Map.of(
            "children", List.of("balance", "hint", "actions"),
            "gap", 8)));
        components.add(AgentA2ui.component("root", "Card", Map.of(
            "title", title == null || title.isBlank() ? "AI 额度" : title,
            "child", "col")));

        List<Map<String, Object>> commands = new ArrayList<>();
        commands.add(AgentA2ui.createSurface(surfaceId));
        commands.add(AgentA2ui.updateComponents(surfaceId, components));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/balance", "当前余额 " + balance + " Credits"));
        commands.add(AgentA2ui.updateDataModel(surfaceId, "/hint",
            "AI 会话按实际用量计费，购买的额度立即到账。"));
        return commands;
    }
}
