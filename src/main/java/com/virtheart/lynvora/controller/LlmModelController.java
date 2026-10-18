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
import java.util.List;
import java.util.Map;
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
     * <p>days=7/30 为窗口，0=全部。成本按模型上配置的供应商价算；
     * 收入按当时实际扣的 Credits 折算（1 元 = 100 Credits）——历史上调过价的模型，
     * 这里的收入是「当时」的收入，做调价预演时前端拿 tokens 自己乘新价。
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
                    "COALESCE(SUM(credits), 0) AS credits")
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
            // 早期落库没记 modelCode 的行仍是真实消耗，归进「未记录」而不是显示 null
            String key = "null".equals(code) ? "未记录" : code;
            byModel.put(key, Map.of(
                "turns", turns, "inputTokens", input,
                "outputTokens", output, "credits", credits));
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
            long input = asLong(stat.get("inputTokens"));
            long output = asLong(stat.get("outputTokens"));
            long credits = asLong(stat.get("credits"));
            LlmModelVO config = configs.get(entry.getKey());
            java.math.BigDecimal cost = java.math.BigDecimal.ZERO;
            if (config != null) {
                cost = java.math.BigDecimal.valueOf(input).multiply(nvl(config.inputPrice()))
                    .add(java.math.BigDecimal.valueOf(output).multiply(nvl(config.outputPrice())))
                    .divide(CENTS.multiply(java.math.BigDecimal.valueOf(10_000)), 4,
                        java.math.RoundingMode.HALF_UP);
            }
            java.math.BigDecimal revenue = java.math.BigDecimal.valueOf(credits)
                .divide(CENTS, 4, java.math.RoundingMode.HALF_UP);
            totalCost = totalCost.add(cost);
            totalRevenue = totalRevenue.add(revenue);
            Map<String, Object> item = new java.util.LinkedHashMap<>(stat);
            item.put("modelCode", entry.getKey());
            item.put("displayName", config != null ? config.displayName()
                : "未记录".equals(entry.getKey()) ? "未记录" : entry.getKey());
            item.put("costYuan", cost);
            item.put("revenueYuan", revenue);
            item.put("profitYuan", revenue.subtract(cost));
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

    private static long asLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static java.math.BigDecimal nvl(java.math.BigDecimal value) {
        return value == null ? java.math.BigDecimal.ZERO : value;
    }
}
