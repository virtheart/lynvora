package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.entity.VhAgentAction;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.service.AgentActionService;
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
 * <p>读取直接返回，推荐/匹配类问题先查这里，别让用户反复报学历城市。
 * 写入只能「提议」：落到 vh_agent_action（pending），再由用户点确认卡片执行——
 * 模型没有直接改个人信息的路径。
 */
@Slf4j
@RequiredArgsConstructor
public class AgentProfileTools {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private static final Map<String, String> SECTION_LABELS = Map.of(
        "basic", "基本信息",
        "educations", "教育经历",
        "experiences", "工作/实习经历",
        "skills", "技能",
        "summary", "自我描述");

    private final UserProfileService profileService;

    private final AgentActionService actionService;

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

    @Tool(name = "propose_profile_update",
        description = "提议修改个人信息（不会立即生效，会生成一张确认卡片让用户点「确认写入」）。"
            + "section 取值：basic（对象，可含 realName/jobStatus/targetRole/targetCity/graduationYear 等）、"
            + "educations（数组 [{school,major,degree,startYear,endYear}]）、"
            + "experiences（数组 [{company,title,type,startDate,endDate,description}]）、"
            + "skills（数组 [{name,level}]，level 是 1–5 的整数，拿不准就不填，不要编个数字）、summary（字符串）。"
            + "payload 必须是 JSON 字符串，空白字段直接省略（不要写空字符串）；summary 用一句话描述这次改了什么，给用户核对。"
            + "已有内容时先说明「已有 X，是否更新」，得到用户同意再调用本工具。",
        readOnly = false,
        concurrencySafe = false)
    public String proposeProfileUpdate(
        @ToolParam(name = "section", description = "basic / educations / experiences / skills / summary")
        String section,
        @ToolParam(name = "payload", description = "要写入的内容，JSON 字符串")
        String payload,
        @ToolParam(name = "summary", description = "一句话说明改了什么，给用户核对")
        String summary) {
        try {
            VhAgentAction action = actionService.propose(userId, "profile_update",
                section, payload, summary);
            String label = SECTION_LABELS.getOrDefault(section, section);
            cardSink.accept(ProfileCardBuilder.confirmAction(
                "action-" + action.getId(), String.valueOf(action.getId()), label,
                action.getSummary() == null ? "更新" + label : action.getSummary()));
            return "已生成待确认的修改（actionId=" + action.getId() + "），已展示确认卡片，"
                + "等用户点击「确认写入」后才会生效。不要声称已经改好了。";
        } catch (Exception ex) {
            log.warn("提议个人信息修改失败：{}", ex.getMessage());
            return "生成待确认修改失败：" + ex.getMessage();
        }
    }
}
