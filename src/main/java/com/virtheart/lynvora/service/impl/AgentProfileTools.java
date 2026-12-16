package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.service.UserProfileService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可用的个人信息工具。
 *
 * <p>get_profile 只读；update_profile 是真写入。写入不在工具里做「提议」——
 * 权限层（PermissionContextState 的 ASK 规则）会在执行前暂停整个回合、
 * 弹确认卡片，用户确认后工具才会真正执行，这是 AgentScope 的 HITL 正路。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentProfileTools {

    private final UserProfileService profileService;

    private final AgentToolErrors errors;

    @Tool(name = "get_profile",
        description = "读取当前用户的个人信息（学历、工作/实习经历、技能、求职意向、期望城市等）。"
            + "做岗位匹配、简历建议、求职规划前先调用，不要凭对话里零散的自我介绍去猜。"
            + "返回 profile 与 missing（还缺哪些段）两个字段。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock getProfile(AgentTurnContext ctx) {
        try {
            ProfileVO profile = profileService.get(ctx.userId());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("profile", profile);
            result.put("missing", profile.missing());
            result.put("completeness", profile.completeness());
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("读取个人信息失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "get_profile");
            return AgentToolResults.failure("FAILED", "读取个人信息失败：" + ex.getMessage());
        }
    }

    @Tool(name = "update_profile",
        description = "更新用户的个人信息。调用后不会立即生效：系统会弹出确认卡片，用户确认后"
            + "才真正执行，工具结果会回到你手里。"
            + "sections 是一个 JSON 对象，键为段名、值为该段的新内容，本轮所有改动必须放进同一次调用："
            + "basic（对象，可含 realName/jobStatus/targetRole/targetCity/graduationYear/phone/"
            + "email/wechatId/qq 等）、educations（数组 [{school,major,degree,startYear,endYear}]）、"
            + "experiences（数组 [{company,title,type,startDate,endDate,description}]）、"
            + "skills（数组 [{name,level}]，level 是 1–5 的整数，拿不准就不填，不要编个数字）、"
            + "awards（数组 [{name,date,detail}]，荣誉奖项）、certificates（数组 [{name,date,detail}]，证书）、"
            + "summary（字符串）。空白字段直接省略（不要写空字符串）；date 用 YYYY-MM 或 YYYY。"
            + "summary 参数用一句话描述这次改了什么，给用户在确认卡片上核对。"
            + "不要按段拆成多次调用——那会让用户连续确认好几张卡。已有内容时先说明「已有 X，是否更新」。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock updateProfile(
        @ToolParam(name = "sections",
            description = "各段新内容的 JSON 对象，如 {\"basic\":{...},\"awards\":[...]}；一次带齐本轮全部改动")
        String sections,
        @ToolParam(name = "summary", description = "一句话说明改了什么，给用户核对")
        String summary,
        AgentTurnContext ctx) {
        try {
            JsonNode root = AgentToolResults.OBJECT_MAPPER.readTree(sections == null ? "" : sections);
            if (root == null || !root.isObject() || root.isEmpty()) {
                return AgentToolResults.failure("INVALID_ARGUMENT",
                    "更新个人信息失败：sections 必须是非空 JSON 对象。");
            }
            Map<String, String> payloads = new LinkedHashMap<>();
            var fields = root.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                payloads.put(entry.getKey(), AgentToolResults.OBJECT_MAPPER.writeValueAsString(entry.getValue()));
            }
            ProfileVO profile = profileService.applySections(ctx.userId(), payloads);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "updated");
            result.put("sections", new ArrayList<>(payloads.keySet()));
            result.put("summary", summary == null ? "" : summary);
            result.put("completeness", profile.completeness());
            result.put("missing", profile.missing());
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("更新个人信息失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "update_profile");
            return AgentToolResults.failure("FAILED",
                "更新个人信息失败：" + ex.getMessage() + "。请根据该错误修正参数后再试。");
        }
    }
}
