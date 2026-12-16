package com.virtheart.lynvora.service.impl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A2UI v0.9 命令组装的公共部件。
 *
 * <p>命令形状固定为 createSurface → updateComponents → updateDataModel：
 * 组件树只描述结构，文字与标签放在数据模型里，用 {@code {path}} 绑定。
 *
 * <p>按钮动作统一用官方的 {@code action.event} 结构，context 写字面值——
 * 前端组件只负责透传事件名，配置里的 context 由 XCard 在触发时合并。
 */
final class AgentA2ui {

    private AgentA2ui() {
    }

    /** 目录标识，必须与前端 registerCatalog 注册的 catalogId 一致 */
    static final String CATALOG_ID = "lynvora.chat.v1";

    /**
     * 新的 surfaceId。
     *
     * <p>同一毫秒里出两张卡是常事（失败卡 + 后续的会员卡），用毫秒时间戳会撞 id：
     * 前端按 id 折叠 surface，撞了就会吞掉一张卡。带一段随机后缀就不会撞。
     */
    static String surfaceId(String prefix) {
        return prefix + "-" + java.util.UUID.randomUUID().toString().substring(0, 8);
    }

    static Map<String, Object> createSurface(String surfaceId) {
        return command("createSurface", Map.of("surfaceId", surfaceId, "catalogId", CATALOG_ID));
    }

    static Map<String, Object> updateComponents(String surfaceId, List<Map<String, Object>> components) {
        return command("updateComponents", Map.of("surfaceId", surfaceId, "components", components));
    }

    static Map<String, Object> updateDataModel(String surfaceId, String path, Object value) {
        // value 允许为 null（例如简历没有目标岗位）：Map.of 会直接 NPE，数据模型本身支持 null
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("surfaceId", surfaceId);
        body.put("path", path);
        body.put("value", value);
        return command("updateDataModel", body);
    }

    static Map<String, Object> component(String id, String component, Map<String, Object> props) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("component", component);
        node.putAll(props);
        return node;
    }

    /**
     * 按钮的 {@code action} 属性值：只返回 {@code event} 这一层。
     *
     * <p>调用处已经把它放在组件的 {@code "action"} 键下，这里再包一层会让前端
     * 读到 {@code action.action.event}，事件名解析为空——按钮点了毫无反应。
     */
    static Map<String, Object> action(String eventName, Map<String, Object> context) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("name", eventName);
        event.put("context", context);
        return Map.of("event", event);
    }

    /** 数据绑定：{@code {path: "/jobs/0/city"}} */
    static Map<String, Object> bind(String path) {
        return Map.of("path", path);
    }

    /** 组件属性里放一个数据绑定 */
    static Map<String, Object> prop(String name, Object value) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put(name, value);
        return props;
    }

    private static Map<String, Object> command(String name, Map<String, Object> body) {
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("version", "v0.9");
        command.put(name, body);
        return command;
    }
}
