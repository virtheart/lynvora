package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.exception.ResumeAccessException;
import com.virtheart.lynvora.service.MembershipService;
import io.agentscope.core.message.ToolResultBlock;
import io.sentry.Sentry;
import io.sentry.protocol.User;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 业务异常 → 工具失败结果的映射。
 *
 * <p>失败必须带错误码：模型据此判断是改参数重试、换方案，还是别再试。
 * 会员与额度类失败额外带一张开通入口的卡——这类失败用户自己解决不了，
 * 只回一句话等于把用户堵死。
 *
 * <p>工具把异常吃成「给模型看的失败结果」后，异常不再向上抛，MVC 边界与 Sentry 的
 * 异常解析器都看不到它。所以非业务异常必须在这里补一次 ERROR 日志：它经 sentry-logback
 * 桥变成事件，带上工具名与用户 ID，否则线上只剩模型收到的一句 FAILED。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentToolErrors {

    private final MembershipService membershipService;

    /**
     * @param ex     工具捕获到的原始异常
     * @param userId 当前登录用户；用于在 Sentry 事件上定位是谁的回合
     * @param tool   工具名，与 {@code @Tool(name=...)} 保持一致，作为事件 tag
     */
    public ToolResultBlock failure(Exception ex, Long userId, String tool) {
        if (ex instanceof ResumeAccessException access) {
            return AgentToolResults.failure(access.getReason(), access.getMessage(),
                membershipCard(userId, access.getMessage()));
        }
        if (ex instanceof BizException biz && biz.getStatus() == 403) {
            return AgentToolResults.failure("membership_required", biz.getMessage(),
                membershipCard(userId, biz.getMessage()));
        }
        if (ex instanceof BizException biz) {
            return AgentToolResults.failure(code(biz.getStatus()), biz.getMessage());
        }
        String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        report(ex, userId, tool);
        return AgentToolResults.failure("FAILED", message);
    }

    /**
     * 非业务异常：带工具 tag 记 ERROR，由 logback 桥上报。
     *
     * <p>用完还原 scope：回合级别的 user / conversation 标签还在同一个 scope 上，
     * 直接清空会把后续事件也一起丢了上下文。
     */
    void report(Exception ex, Long userId, String tool) {
        User[] previousUser = new User[1];
        Sentry.configureScope(scope -> {
            previousUser[0] = scope.getUser();
            scope.setTag("agent.tool", tool);
            if (userId != null) {
                User user = new User();
                user.setId(String.valueOf(userId));
                scope.setUser(user);
            }
        });
        try {
            log.error("Agent 工具执行异常: tool={} user={} type={}",
                tool, userId, ex.getClass().getName(), ex);
        } finally {
            Sentry.configureScope(scope -> {
                scope.removeTag("agent.tool");
                scope.setUser(previousUser[0]);
            });
        }
    }

    /** 会员卡：标题固定，理由用服务层给的那句话 */
    public List<Map<String, Object>> membershipCard(Long userId, String reason) {
        boolean active = membershipService.isActive(userId);
        return AgentBillingCardBuilder.membership(AgentA2ui.surfaceId("membership"),
            "开通会员", reason, active);
    }

    private static String code(int status) {
        return switch (status) {
            case 400 -> "INVALID_ARGUMENT";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            default -> "FAILED";
        };
    }
}
