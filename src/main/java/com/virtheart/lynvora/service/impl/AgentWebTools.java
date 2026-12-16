package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.service.impl.AgentRetrievalService.Source;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话的联网搜索工具。
 *
 * <p>只在用户开启「联网搜索」时才注册：搜不搜、什么时候搜由模型按问题决定，
 * 不再由会话层在每轮开头固定检索。检索失败返回一句可读的说明，不影响正常回答。
 *
 * <p>命中来源随工具结果一起交回（放在元数据里），会话层据此渲染来源面板，
 * 工具不需要知道自己被谁渲染。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentWebTools {

    private final AgentRetrievalService retrieval;

    private final AgentToolErrors errors;

    @Tool(name = "search_web",
        description = "联网搜索公开网页，用于最新招聘公告、公司动态、行业信息这类站内岗位库没有的内容。"
            + "只有需要外部公开信息时才用本工具。"
            + "搜到的网页不是站内岗位，不能当作推荐结果给用户：岗位推荐只从 search_jobs 的结果里选。"
            + "返回 title、url、summary，引用时数字与链接必须与结果一致。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock searchWeb(
        @ToolParam(name = "query", description = "检索词，尽量具体，如「2027 校招 产品经理 公告」")
        String query,
        @ToolParam(name = "count", description = "返回条数，默认 6，最多 10", required = false)
        Integer count,
        AgentTurnContext ctx) {
        if (query == null || query.isBlank()) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少检索词。请先明确要查的公司、岗位或公告主题。");
        }
        try {
            List<Source> sources = retrieval.searchWeb(query);
            if (sources.isEmpty()) {
                return AgentToolResults.failure("NOT_FOUND",
                    "联网搜索没有返回可用结果。不要编造链接或公告，向用户说明未查到即可。");
            }
            int limit = count == null ? 6 : Math.max(1, Math.min(10, count));
            List<Source> shown = sources.size() > limit ? sources.subList(0, limit) : sources;

            List<Map<String, Object>> rows = new ArrayList<>();
            List<Map<String, Object>> sourceItems = new ArrayList<>();
            for (Source source : shown) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("title", source.title());
                row.put("url", source.url());
                row.put("summary", isBlank(source.detail()) ? source.description() : source.detail());
                rows.add(row);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("key", source.key());
                item.put("title", source.title());
                item.put("url", source.url());
                item.put("description", source.description());
                item.put("kind", source.kind());
                sourceItems.add(item);
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put(AgentToolResults.META_SOURCES, sourceItems);
            return AgentToolResults.success(Map.of("results", rows), metadata);
        } catch (Exception ex) {
            log.warn("联网搜索失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "search_web");
            return AgentToolResults.failure("FAILED",
                "联网搜索失败，请稍后再试或改用站内岗位库。");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
