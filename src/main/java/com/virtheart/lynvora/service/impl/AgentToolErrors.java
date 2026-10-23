package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.exception.ResumeAccessException;
import com.virtheart.lynvora.service.MembershipService;
import io.agentscope.core.message.ToolResultBlock;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 业务异常 → 工具失败结果的映射。
 *
 * <p>失败必须带错误码：模型据此判断是改参数重试、换方案，还是别再试。
 * 会员与额度类失败额外带一张开通入口的卡——这类失败用户自己解决不了，
 * 只回一句话等于把用户堵死。
 */
@Component
@RequiredArgsConstructor
public class AgentToolErrors {

    private final MembershipService membershipService;

    public ToolResultBlock failure(Exception ex, Long userId) {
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
        return AgentToolResults.failure("FAILED", message);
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
