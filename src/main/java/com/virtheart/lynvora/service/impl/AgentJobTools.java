package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.service.impl.AgentRetrievalService.JobHit;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可调用的岗位工具：站内检索与推荐卡片。
 *
 * <p>检索只回数据，出卡片是另一件事：搜到什么不等于推荐什么，模型先判断再挑出要展示的岗位，
 * 条数、标题和推荐理由都由模型给，站内库里不存在的位置摆不进来。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentJobTools {

    private final AgentRetrievalService retrieval;

    private final AgentToolErrors errors;

    @Tool(name = "search_jobs",
        description = "检索 Lynvora 站内岗位库，用于岗位匹配与后续的投递/定制简历。"
            + "keywords 用空格分隔，最多 4 个（例如“前端 杭州”“数据分析”）；limit 默认 5、最多 8。"
            + "返回 jobId、公司、岗位、城市、学历、批次、截止时间、经验要求和要求摘要。"
            + "本工具只返回数据，不产生卡片；要给用户看岗位时再调 show_jobs。"
            + "拿到 jobId 后可 create_application 加入求职进展，再 create_resume 定制简历。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock searchJobs(
        @ToolParam(name = "keywords", description = "检索词，空格分隔，最多 4 个") String keywords,
        @ToolParam(name = "limit", description = "返回条数，默认 5，最多 8", required = false)
        Integer limit,
        AgentTurnContext ctx) {
        List<String> words = splitKeywords(keywords);
        if (words.isEmpty()) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少检索词。请给出岗位方向与城市，例如“前端 杭州”。");
        }
        try {
            int size = limit == null ? 5 : Math.max(1, Math.min(8, limit));
            List<JobHit> jobs = retrieval.searchJobs(words, size);
            if (jobs.isEmpty()) {
                return AgentToolResults.failure("NOT_FOUND",
                    "站内岗位库没有命中。可以换个岗位方向或去掉城市再查；不要编造岗位。");
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            for (JobHit job : jobs) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("jobId", String.valueOf(job.id()));
                row.put("title", job.title());
                row.put("company", job.company());
                row.put("city", job.city());
                row.put("education", job.education());
                row.put("batch", job.batch());
                row.put("deadline", job.deadline());
                row.put("experience", job.experience());
                row.put("requirements", job.requirements());
                rows.add(row);
            }
            return AgentToolResults.success(Map.of("jobs", rows));
        } catch (Exception ex) {
            log.warn("检索岗位失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "search_jobs");
        }
    }

    /**
     * 把选好的岗位展示成一张推荐卡片。
     *
     * <p>卡片是结论不是检索副产品：搜到什么不等于推荐什么，模型先判断再挑出要展示的岗位，
     * 条数、标题和推荐理由都由模型给，站内库里不存在的位置摆不进来。
     */
    @Tool(name = "show_jobs",
        description = "把选好的岗位展示成推荐卡片。这是唯一能给用户看岗位卡片的动作："
            + "search_jobs 只负责查数据，不产生卡片。"
            + "position_ids 必须来自 search_jobs 返回的 jobId，按推荐顺序排列；"
            + "用户要一个岗位就只传一个，要几个才传几个，不要一次甩十个。"
            + "title 写卡片标题，reason 写清为什么推荐这几个。"
            + "调用后本回合就结束，先在正文里说清匹配点再调它。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showJobs(
        @ToolParam(name = "position_ids", description = "岗位 ID，逗号分隔，来自 search_jobs") String positionIds,
        @ToolParam(name = "title", description = "卡片标题，如“最匹配的岗位”", required = false) String title,
        @ToolParam(name = "reason", description = "一句话推荐理由", required = false) String reason,
        AgentTurnContext ctx) {
        List<Long> ids = parseIds(positionIds);
        if (ids.isEmpty()) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 position_ids。先调用 search_jobs 找到岗位，再把 jobId 传进来。");
        }
        try {
            List<JobHit> jobs = retrieval.jobsByIds(ids);
            if (jobs.isEmpty()) {
                return AgentToolResults.failure("NOT_FOUND",
                    "这些岗位在站内库里查不到了（已下架或已过截止日期）。重新调用 search_jobs。");
            }
            // 卡片最多画 4 个：截下来的部分要说清楚，不能让模型以为全上去了
            List<JobHit> picked = jobs.size() > AgentJobCardBuilder.MAX_CARDS
                ? jobs.subList(0, AgentJobCardBuilder.MAX_CARDS) : jobs;
            List<Map<String, Object>> commands = AgentJobCardBuilder.compose(picked,
                AgentA2ui.surfaceId("job-recommend"), title, reason);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (JobHit job : picked) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("jobId", String.valueOf(job.id()));
                row.put("label", job.company().isBlank() ? job.title() : job.company() + " · " + job.title());
                row.put("city", job.city());
                row.put("education", job.education());
                row.put("batch", job.batch());
                row.put("deadline", job.deadline());
                rows.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("shown", rows.size());
            result.put("jobs", rows);
            List<String> notes = new ArrayList<>();
            if (picked.size() < jobs.size()) {
                notes.add("卡片最多展示 " + AgentJobCardBuilder.MAX_CARDS
                    + " 个，其余 " + (jobs.size() - picked.size()) + " 个没有上卡");
            }
            if (picked.size() < ids.size()) {
                notes.add("有 " + (ids.size() - picked.size()) + " 个岗位在站内库里已下架，没有展示");
            }
            if (!notes.isEmpty()) {
                result.put("note", String.join("；", notes));
            }
            return AgentToolResults.presented("已展示 " + rows.size() + " 个岗位。", commands);
        } catch (Exception ex) {
            log.warn("展示岗位卡片失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "show_jobs");
        }
    }

    // ------------------------------------------------------------------ 工具函数

    /** 岗位 ID 列表：逗号或空格分隔，按出现顺序去重 */
    private static List<Long> parseIds(String value) {
        List<Long> ids = new ArrayList<>();
        if (value == null || value.isBlank()) {
            return ids;
        }
        for (String part : value.trim().split("[\\s,，、]+")) {
            if (part.isBlank()) {
                continue;
            }
            try {
                Long id = Long.parseLong(part.trim());
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 非数字的 ID 直接丢掉，不让模型用一个坏参数毁掉整次展示
            }
        }
        return ids;
    }

    private static List<String> splitKeywords(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> words = new ArrayList<>();
        for (String part : value.trim().split("[\\s,，、]+")) {
            if (!part.isBlank()) {
                words.add(part.trim().toLowerCase(Locale.ROOT));
            }
            if (words.size() >= 4) {
                break;
            }
        }
        return words;
    }
}
