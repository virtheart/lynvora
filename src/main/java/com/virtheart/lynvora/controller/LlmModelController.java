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

    /** 全局用量：tokens 与 Credits 都是消息表直接聚合，无汇总表、无缓存 */
    @GetMapping("/usage")
    public Result<Map<String, Object>> usage() {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage> wrapper =
            new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VhAgentMessage>()
                .select("COUNT(*) AS turns",
                    "COALESCE(SUM(input_tokens), 0) AS inputTokens",
                    "COALESCE(SUM(output_tokens), 0) AS outputTokens",
                    "COALESCE(SUM(credits), 0) AS credits")
                .eq("role", "assistant");
        Map<String, Object> row = messageMapper.selectMaps(wrapper).get(0);
        long turns = row.get("turns") instanceof Number n ? n.longValue() : 0;
        long input = row.get("inputTokens") instanceof Number n ? n.longValue() : 0;
        long output = row.get("outputTokens") instanceof Number n ? n.longValue() : 0;
        long credits = row.get("credits") instanceof Number n ? n.longValue() : 0;
        return Result.ok(Map.of(
            "turns", turns,
            "inputTokens", input,
            "outputTokens", output,
            "credits", credits));
    }
}
