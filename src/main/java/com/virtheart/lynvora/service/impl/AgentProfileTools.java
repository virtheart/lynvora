package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.service.UserProfileService;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 会话可用的个人信息工具。
 *
 * <p>get_profile 只读；update_profile 是真写入。写入不在工具里做「提议」——
 * 权限层（PermissionContextState 的 ASK 规则）会在执行前暂停整个回合、
 * 弹确认卡片，用户确认后工具才会真正执行，这是 AgentScope 的 HITL 正路。
 */
@Slf4j
@RequiredArgsConstructor
public class AgentProfileTools {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final UserProfileService profileService;

    private final Long userId;

    /** 把卡片命令推给当前回合的 SSE（由会话层注入） */
    private final Consumer<List<Map<String, Object>>> cardSink;

    @Tool(name = "get_profile",
        description = "读取当前用户的个人信息（学历、工作/实习经历、技能、求职意向、期望城市等）。"
            + "做岗位匹配、简历建议、求职规划前先调用，不要凭对话里零散的自我介绍去猜。"
            + "返回 profile 与 missing（还缺哪些段）两个字段。",
        readOnly = true,
        concurrencySafe = true)
    public String getProfile() {
        try {
            ProfileVO profile = profileService.get(userId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("profile", profile);
            result.put("missing", profile.missing());
            result.put("completeness", profile.completeness());

            // 资料不全时顺手推一张补全卡：用户可以直接点进去填，不用等下一轮
            if (!profile.missing().isEmpty()) {
                cardSink.accept(ProfileCardBuilder.completeProfile(
                    "profile-complete-" + System.currentTimeMillis(),
                    profile.missing(), profile.completeness()));
            }
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("读取个人信息失败：{}", ex.getMessage());
            return "读取个人信息失败：" + ex.getMessage();
        }
    }

    @Tool(name = "update_profile",
        description = "更新用户的个人信息。调用后不会立即生效：系统会弹出确认卡片，用户点「确认写入」后"
            + "才真正执行，工具结果会回到你手里。section 取值：basic（对象，可含 realName/jobStatus/"
            + "targetRole/targetCity/graduationYear 等）、educations（数组 [{school,major,degree,"
            + "startYear,endYear}]）、experiences（数组 [{company,title,type,startDate,endDate,"
            + "description}]）、skills（数组 [{name,level}]，level 是 1–5 的整数，拿不准就不填，"
            + "不要编个数字）、summary（字符串）。payload 必须是 JSON 字符串，空白字段直接省略"
            + "（不要写空字符串）；summary 用一句话描述这次改了什么，给用户在确认卡片上核对。"
            + "已有内容时先说明「已有 X，是否更新」。",
        readOnly = false,
        concurrencySafe = false)
    public String updateProfile(
        @ToolParam(name = "section", description = "basic / educations / experiences / skills / summary")
        String section,
        @ToolParam(name = "payload", description = "要写入的内容，JSON 字符串")
        String payload,
        @ToolParam(name = "summary", description = "一句话说明改了什么，给用户核对")
        String summary) {
        try {
            ProfileVO profile = profileService.applySection(userId, section, payload);
            return objectMapper.writeValueAsString(Map.of(
                "status", "updated",
                "section", section,
                "summary", summary == null ? "" : summary,
                "completeness", profile.completeness(),
                "missing", profile.missing()));
        } catch (Exception ex) {
            log.warn("更新个人信息失败：{}", ex.getMessage());
            return "更新个人信息失败：" + ex.getMessage() + "。请根据该错误修正参数后再试。";
        }
    }
}
