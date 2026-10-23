package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具结果的统一出口。
 *
 * <p>工具一次交回两样东西：一段给模型看的文本，和一份给会话层用的元数据。
 * 元数据里装的是 A2UI 卡片命令（前端渲染）、检索来源（来源面板）与业务错误码
 * （步骤展示），会话层从 {@code ToolResultEndEvent} 里取。
 *
 * <p>失败必须显式给 ERROR 状态：默认状态是成功，字符串形式的错误会被当成
 * 成功结果，用户看到的就是一片绿色的「已完成」。
 */
final class AgentToolResults {

    private AgentToolResults() {
    }

    static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** A2UI 卡片命令 */
    static final String META_A2UI = "a2ui";

    /** 检索来源 */
    static final String META_SOURCES = "sources";

    /** 业务错误码 */
    static final String META_ERROR_CODE = "errorCode";

    /** 业务错误说明 */
    static final String META_MESSAGE = "message";

    /** 成功：文本是 JSON，给模型读 */
    static ToolResultBlock success(Object payload) {
        return success(payload, Map.of());
    }

    /** 成功：文本是 JSON，元数据带卡片或来源 */
    static ToolResultBlock success(Object payload, Map<String, Object> metadata) {
        return ToolResultBlock.builder()
            .output(List.of(text(json(payload))))
            .metadata(metadata)
            .state(ToolResultState.SUCCESS)
            .build();
    }

    /**
     * 表现型工具的成功结果：短句直接作为本回合的最终回答。
     *
     * <p>卡片命令走元数据，会话层在回合末统一下发。
     */
    static ToolResultBlock presented(String message, List<Map<String, Object>> commands) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (commands != null && !commands.isEmpty()) {
            metadata.put(META_A2UI, commands);
        }
        return ToolResultBlock.builder()
            .output(List.of(text(message)))
            .metadata(metadata)
            .state(ToolResultState.SUCCESS)
            .build();
    }

    /**
     * 失败：带业务错误码，模型据此决定要不要重试。
     *
     * <p>错误码必须写进 output：模型只看得到 output，码放在元数据里它就分不清
     *「这是会员门槛，重试没用」和「参数写错了，改一下再来」。
     */
    static ToolResultBlock failure(String code, String message) {
        return failure(code, message, null);
    }

    /** 失败：错误也能带卡片，比如会员不足时直接把开通入口摆出来 */
    static ToolResultBlock failure(String code, String message, List<Map<String, Object>> commands) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(META_ERROR_CODE, code);
        metadata.put(META_MESSAGE, message);
        if (commands != null && !commands.isEmpty()) {
            metadata.put(META_A2UI, commands);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("errorCode", code);
        payload.put("message", message);
        return ToolResultBlock.builder()
            .output(List.of(text(json(payload))))
            .metadata(metadata)
            .state(ToolResultState.ERROR)
            .build();
    }

    private static ContentBlock text(String value) {
        return TextBlock.builder().text(value).build();
    }

    private static String json(Object payload) {
        try {
            return OBJECT_MAPPER.writeValueAsString(payload);
        } catch (Exception ex) {
            return String.valueOf(payload);
        }
    }
}
