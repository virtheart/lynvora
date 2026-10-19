package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.VhAgentMessage;
import com.virtheart.lynvora.entity.dto.LlmModelUpsertDTO;
import com.virtheart.lynvora.entity.vo.LlmModelVO;
import com.virtheart.lynvora.mapper.VhAgentMessageMapper;
import com.virtheart.lynvora.service.LlmModelService;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模型管理后台：配置 CRUD 与全局用量聚合（仅管理员）。
 * api_key 只写不读，出参永远是掩码。
 */
@RestController
@RequestMapping("/llm")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class LlmModelController {

    private final LlmModelService llmModelService;

    private final VhAgentMessageMapper messageMapper;

    private final com.virtheart.lynvora.service.VhUserService userService;

    @GetMapping("/model")
    public Result<List<LlmModelVO>> list() {
        return Result.ok(llmModelService.listForAdmin());
    }

    @PostMapping("/model")
    public Result<Void> create(@Valid @RequestBody LlmModelUpsertDTO dto) {
        llmModelService.create(dto);
        return Result.ok();
    }

    @PutMapping("/model/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody LlmModelUpsertDTO dto) {
        llmModelService.update(id, dto);
        return Result.ok();
    }

    @DeleteMapping("/model/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        llmModelService.remove(id);
        return Result.ok();
    }

    /**
     * 全局用量与利润一览：messages 表直接聚合，无汇总表、无缓存。
     *
     * <p>days=7/30 为窗口，0=全部。收入按当时实际扣的 Credits 折算
     * （1 元 = 100 Credits）；成本用消息里的计价快照 cost_yuan——
     * 后台改过成本价/售出价的历史账不会被重算，口径永远对齐扣费那一刻。
     * 快照上线前的历史行没有快照，退回用模型当前配置价估算。
     */
    @GetMapping("/usage")
    public Result<Map<String, Object>> usage(
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "30") int days) {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage> wrapper =
            new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage>()
                .select("model_code AS modelCode",
                    "COUNT(*) AS turns",
                    "COALESCE(SUM(input_tokens), 0) AS inputTokens",
                    "COALESCE(SUM(output_tokens), 0) AS outputTokens",
                    "COALESCE(SUM(credits), 0) AS credits",
                    "COALESCE(SUM(cost_yuan), 0) AS snapCost",
                    // 快照缺失的历史行：把它们的 tokens 单独汇总，成本用当前配置价补算，
                    // 才不会出现「快照行和历史行只算一边」
                    "COALESCE(SUM(CASE WHEN cost_yuan IS NULL THEN input_tokens ELSE 0 END), 0) AS legacyInput",
                    "COALESCE(SUM(CASE WHEN cost_yuan IS NULL THEN output_tokens ELSE 0 END), 0) AS legacyOutput")
                .eq("role", "assistant")
                .groupBy("model_code");
        if (days > 0) {
            wrapper.ge("create_time",
                java.time.LocalDateTime.now().minusDays(days));
        }
        Map<String, Map<String, Object>> byModel = new java.util.LinkedHashMap<>();
        long[] totals = new long[4];
        for (Map<String, Object> row : messageMapper.selectMaps(wrapper)) {
            String code = String.valueOf(row.get("modelCode"));
            // MySQL COUNT/SUM 走来是 BigDecimal，转成 long 才不会以字符串下发
            long turns = asLong(row.get("turns"));
            long input = asLong(row.get("inputTokens"));
            long output = asLong(row.get("outputTokens"));
            long credits = asLong(row.get("credits"));
            java.math.BigDecimal snapCost = decimal(row.get("snapCost"));
            long legacyInput = asLong(row.get("legacyInput"));
            long legacyOutput = asLong(row.get("legacyOutput"));
            // 早期落库没记 modelCode 的行仍是真实消耗，归进「未记录」而不是显示 null
            String key = "null".equals(code) ? "未记录" : code;
            byModel.put(key, Map.of(
                "turns", turns, "inputTokens", input,
                "outputTokens", output, "credits", credits,
                "snapCost", snapCost == null ? java.math.BigDecimal.ZERO : snapCost,
                "legacyInput", legacyInput, "legacyOutput", legacyOutput));
            totals[0] += turns;
            totals[1] += input;
            totals[2] += output;
            totals[3] += credits;
        }

        // 成本/收入/毛利按模型算；模型已删除的行仍有真实消耗，成本按 0 计
        Map<String, LlmModelVO> configs = llmModelService.listForAdmin().stream()
            .collect(java.util.stream.Collectors.toMap(LlmModelVO::modelCode, vo -> vo,
                (a, b) -> a));
        java.math.BigDecimal CENTS = java.math.BigDecimal.valueOf(100);
        List<Map<String, Object>> models = new java.util.ArrayList<>();
        java.math.BigDecimal totalCost = java.math.BigDecimal.ZERO;
        java.math.BigDecimal totalRevenue = java.math.BigDecimal.ZERO;
        for (Map.Entry<String, Map<String, Object>> entry : byModel.entrySet()) {
            Map<String, Object> stat = entry.getValue();
            long credits = asLong(stat.get("credits"));
            LlmModelVO config = configs.get(entry.getKey());
            // 成本 = 快照行实收 + 历史行按当前配置价补算；两部分都计入，别只算一边
            java.math.BigDecimal cost = decimal(stat.get("snapCost"));
            if (cost == null) {
                cost = java.math.BigDecimal.ZERO;
            }
            boolean estimated = false;
            long legacyInput = asLong(stat.get("legacyInput"));
            long legacyOutput = asLong(stat.get("legacyOutput"));
            if ((legacyInput > 0 || legacyOutput > 0) && config != null) {
                estimated = true;
                cost = cost.add(java.math.BigDecimal.valueOf(legacyInput).multiply(nvl(config.inputPrice()))
                    .add(java.math.BigDecimal.valueOf(legacyOutput).multiply(nvl(config.outputPrice())))
                    .divide(java.math.BigDecimal.valueOf(1_000_000), 4, java.math.RoundingMode.HALF_UP));
            }
            java.math.BigDecimal revenue = java.math.BigDecimal.valueOf(credits)
                .divide(CENTS, 4, java.math.RoundingMode.HALF_UP);
            totalCost = totalCost.add(cost);
            totalRevenue = totalRevenue.add(revenue);
            Map<String, Object> item = new java.util.LinkedHashMap<>(stat);
            item.remove("snapCost");
            item.remove("legacyInput");
            item.remove("legacyOutput");
            item.put("modelCode", entry.getKey());
            item.put("displayName", config != null ? config.displayName()
                : "未记录".equals(entry.getKey()) ? "未记录" : entry.getKey());
            item.put("costYuan", cost);
            item.put("revenueYuan", revenue);
            item.put("profitYuan", revenue.subtract(cost));
            item.put("costEstimated", estimated);
            models.add(item);
        }

        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("days", days);
        result.put("turns", totals[0]);
        result.put("inputTokens", totals[1]);
        result.put("outputTokens", totals[2]);
        result.put("credits", totals[3]);
        result.put("costYuan", totalCost);
        result.put("revenueYuan", totalRevenue);
        result.put("profitYuan", totalRevenue.subtract(totalCost));
        result.put("models", models);
        return Result.ok(result);
    }

    /**
     * 调用明细：每次模型调用（一条 assistant 消息）一行。
     *
     * <p>明细存在的意义是「可审计」：改倍率（×2→×3）不会重算历史——
     * 每行带当时的售出价与成本快照，任何时候都能解释某笔钱是怎么扣出来的。
     */
    @GetMapping("/usage/detail")
    public Result<Map<String, Object>> usageDetail(
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "30") int days,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") long pageNum,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "15") long pageSize) {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage> wrapper =
            new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage>()
                .eq("role", "assistant")
                .orderByDesc("create_time");
        if (days > 0) {
            wrapper.ge("create_time", java.time.LocalDateTime.now().minusDays(days));
        }
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<VhAgentMessage> page =
            messageMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(
                Math.max(pageNum, 1), Math.min(Math.max(pageSize, 1), 100)), wrapper);

        // 昵称单独批量查：明细页要能看出「谁烧的钱」，但不为这一列把用户表 join 进来
        List<VhAgentMessage> rows = page.getRecords();
        Map<Long, String> nicknames = new java.util.HashMap<>();
        Map<String, LlmModelVO> configs = llmModelService.listForAdmin().stream()
            .collect(java.util.stream.Collectors.toMap(LlmModelVO::modelCode, vo -> vo, (a, b) -> a));
        if (!rows.isEmpty()) {
            Set<Long> ids = rows.stream().map(VhAgentMessage::getUserId).collect(
                java.util.stream.Collectors.toSet());
            userService.listByIds(ids).forEach(
                user -> nicknames.put(user.getId(), user.getNickname()));
        }
        java.math.BigDecimal CENTS = java.math.BigDecimal.valueOf(100);
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (VhAgentMessage row : rows) {
            long credits = row.getCredits() == null ? 0 : row.getCredits();
            java.math.BigDecimal revenue = java.math.BigDecimal.valueOf(credits)
                .divide(CENTS, 4, java.math.RoundingMode.HALF_UP);
            java.math.BigDecimal cost = row.getCostYuan();
            // 快照缺失 = 计价快照上线前的历史行：按模型当前成本价估算，页面标注「估」
            boolean estimated = cost == null;
            if (estimated) {
                LlmModelVO config = configs.get(row.getModelCode());
                if (config != null) {
                    long in = row.getInputTokens() == null ? 0 : row.getInputTokens();
                    long out = row.getOutputTokens() == null ? 0 : row.getOutputTokens();
                    cost = java.math.BigDecimal.valueOf(in).multiply(nvl(config.inputPrice()))
                        .add(java.math.BigDecimal.valueOf(out).multiply(nvl(config.outputPrice())))
                        .divide(java.math.BigDecimal.valueOf(1_000_000), 4,
                            java.math.RoundingMode.HALF_UP);
                } else {
                    cost = java.math.BigDecimal.ZERO;
                }
            }
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("id", String.valueOf(row.getId()));
            item.put("createTime", row.getCreateTime());
            item.put("userId", String.valueOf(row.getUserId()));
            item.put("nickname", nicknames.getOrDefault(row.getUserId(), "—"));
            item.put("conversationId", String.valueOf(row.getConversationId()));
            item.put("modelCode", row.getModelCode());
            item.put("inputTokens", row.getInputTokens() == null ? 0 : row.getInputTokens());
            item.put("outputTokens", row.getOutputTokens() == null ? 0 : row.getOutputTokens());
            item.put("credits", credits);
            item.put("creditInput", row.getCreditInput());
            item.put("creditOutput", row.getCreditOutput());
            item.put("costYuan", cost);
            item.put("revenueYuan", revenue);
            item.put("profitYuan", revenue.subtract(cost));
            item.put("costEstimated", estimated);
            list.add(item);
        }
        return Result.ok(Map.of(
            "list", list,
            "total", page.getTotal(),
            "pageNum", page.getCurrent(),
            "pageSize", page.getSize(),
            "pages", page.getPages()));
    }

    private static long asLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static java.math.BigDecimal decimal(Object value) {
        return value instanceof java.math.BigDecimal b ? b : null;
    }

    private static java.math.BigDecimal nvl(java.math.BigDecimal value) {
        return value == null ? java.math.BigDecimal.ZERO : value;
    }
}
