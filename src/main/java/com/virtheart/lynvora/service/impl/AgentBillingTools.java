package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.MembershipService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可调用的会员与额度工具。
 *
 * <p>会员与额度是写操作的门槛：AI 写简历、记录投递这些能力都卡在会员权益上。
 * 把它们做成工具而不是在提示词里写死，模型才能在用户问「我是不是会员」时
 * 自己查，而不是靠猜。
 *
 * <p>get_* 只回数据；show_* 出卡片并结束本回合——卡片是结论，该不该给由模型决定。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentBillingTools {

    private final MembershipService membershipService;

    private final AgentCreditService creditService;

    private final AgentToolErrors errors;

    @Tool(name = "get_membership",
        description = "查询当前用户的会员状态：是否在有效期内、套餐名、到期时间。"
            + "用户问「我是不是会员」「会员到什么时候」时先调用，不要凭印象回答。"
            + "本工具只返回数据；要给用户看权益卡片时再调 show_membership。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock getMembership(AgentTurnContext ctx) {
        try {
            MembershipVO membership = membershipService.current(ctx.userId());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("active", membership != null && membership.active());
            result.put("planName", membership == null ? null : membership.planName());
            result.put("startTime", membership == null || membership.startTime() == null
                ? null : membership.startTime().toInstant().toString());
            result.put("endTime", membership == null || membership.endTime() == null
                ? null : membership.endTime().toInstant().toString());
            result.put("renewRemind", membership != null && membership.renewRemind());
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("查询会员状态失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "get_membership");
            return AgentToolResults.failure("FAILED", "查询会员状态失败：" + ex.getMessage());
        }
    }

    @Tool(name = "show_membership",
        description = "把会员权益做成卡片给用户看，说明当前能不能用会员能力并给出开通入口。"
            + "用户问会员权益、或某个功能因为不是会员用不了时调它。"
            + "调用后本回合就结束，先在正文里说清要点再调它。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showMembership(AgentTurnContext ctx) {
        try {
            boolean active = membershipService.isActive(ctx.userId());
            String reason = active
                ? "你的会员在有效期内，AI 写简历、改简历、定制简历都能直接用。"
                : "AI 直接改写简历、定制简历、按岗位生成内容是会员能力，开通后就能用。";
            List<java.util.Map<String, Object>> commands = AgentBillingCardBuilder.membership(
                AgentA2ui.surfaceId("membership"), "会员权益", reason, active);
            return AgentToolResults.presented(
                active ? "你的会员在有效期内。" : "当前还没有会员，开通后 AI 才能直接写简历。", commands);
        } catch (Exception ex) {
            log.warn("展示会员权益失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "show_membership");
            return AgentToolResults.failure("FAILED", "展示会员权益失败：" + ex.getMessage());
        }
    }

    @Tool(name = "get_credits",
        description = "查询当前用户的 AI 额度余额。余额为 0 时 AI 会话无法进行，"
            + "用户问「还有多少额度」「为什么用不了」时先调用。"
            + "本工具只返回数据；要给用户看额度卡片时再调 show_credits。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock getCredits(AgentTurnContext ctx) {
        try {
            return AgentToolResults.success(Map.of(
                "balance", creditService.balance(ctx.userId()),
                "unit", "Credits"));
        } catch (Exception ex) {
            log.warn("查询 AI 额度失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "get_credits");
            return AgentToolResults.failure("FAILED", "查询 AI 额度失败：" + ex.getMessage());
        }
    }

    @Tool(name = "show_credits",
        description = "把 AI 额度余额做成卡片给用户看，并给出购买入口。"
            + "用户问额度、或者因为额度不足用不了时调它。调用后本回合就结束。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showCredits(AgentTurnContext ctx) {
        try {
            int balance = creditService.balance(ctx.userId());
            List<java.util.Map<String, Object>> commands = AgentBillingCardBuilder.credits(
                AgentA2ui.surfaceId("credits"), "AI 额度", balance);
            return AgentToolResults.presented("当前余额 " + balance + " Credits。", commands);
        } catch (Exception ex) {
            log.warn("展示 AI 额度失败：{}", ex.getMessage());
            errors.report(ex, ctx.userId(), "show_credits");
            return AgentToolResults.failure("FAILED", "展示 AI 额度失败：" + ex.getMessage());
        }
    }
}
