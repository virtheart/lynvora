package com.virtheart.lynvora.core.exception;

import com.virtheart.lynvora.entity.vo.ResumeQuotaVO;
import lombok.Getter;

/**
 * 简历能力被会员/额度/只读状态挡住。
 *
 * <p>用 403 + {@code data.reason} 代替另立业务码字典：HTTP 已经表达类别，
 * reason 只负责前端该弹升级卡还是续费提示，额度数字随响应一起回去。
 */
@Getter
public class ResumeAccessException extends RuntimeException {

    public static final String QUOTA = "quota";
    public static final String VERSION_QUOTA = "version_quota";
    public static final String TEMPLATE_MEMBER_ONLY = "template_member_only";
    public static final String AI_MEMBER_ONLY = "ai_member_only";
    public static final String READONLY = "readonly";

    private final String reason;
    private final ResumeQuotaVO quota;

    public ResumeAccessException(String reason, String message, ResumeQuotaVO quota) {
        super(message);
        this.reason = reason;
        this.quota = quota;
    }
}
