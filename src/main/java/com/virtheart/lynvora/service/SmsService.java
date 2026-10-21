package com.virtheart.lynvora.service;

import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhSmsBlacklist;
import com.virtheart.lynvora.entity.VhSmsLog;
import java.util.Map;

/**
 * 短信能力：验证码发送（带风控）、校验、系统通知、后台记录与黑名单管理。
 *
 * <p>风控全部后台可配（vh_config sms.*）：发送间隔、单号时/天上限、单 IP 时/天上限、
 * 自动拉黑触发次数与时长。被风控拒绝累计到阈值自动进黑名单，等待配置的时长自动解封，
 * 管理员可随时手动解除。每封短信无论成败都写 vh_sms_log。
 *
 * <p>系统通知（{@link #sendNoticeQuietly}）与用户触发的验证码分开：不占验证码频控，
 * 失败不影响业务主流程。
 */
public interface SmsService {

    /**
     * 发送验证码（带完整风控）。
     *
     * @param phone  接收手机号
     * @param scene  场景：login / bind / unbind / password_reset（决定模板）
     * @param ip     发起请求的 IP（IP 维度风控）
     * @param userId 关联用户（登录后场景才有，可为 null）
     */
    void sendCode(String phone, String scene, String ip, Long userId);

    /**
     * 主动通知短信（非验证码）：会员到期这类系统提醒走这里。
     *
     * <p>不生成验证码、不占用验证码频控；通道未启用、模板未配置、手机号非法或命中黑名单
     * 都静默跳过，发送失败只记日志与 {@code vh_sms_log}，不向调用方抛异常。
     *
     * @param phone  接收手机号
     * @param scene  场景，决定模板：membership_expire
     * @param params 模板变量，如 planName / endTime / daysLeft
     * @param userId 关联用户
     */
    void sendNoticeQuietly(String phone, String scene, Map<String, String> params, Long userId);

    /**
     * 校验验证码（不销毁业务语义：验证通过后由调用方决定后续；本方法内部销毁验证码防重放）。
     *
     * @throws com.virtheart.lynvora.core.exception.BizException 过期 / 不正确 / 错误次数过多
     */
    void verify(String phone, String code);

    /** 发送记录分页（后台） */
    PageResult<VhSmsLog> pageLogs(String phone, long pageNum, long pageSize);

    /** 黑名单分页（后台） */
    PageResult<VhSmsBlacklist> pageBlacklist(long pageNum, long pageSize);

    /** 管理员手动拉黑 */
    void blacklist(String targetType, String target, String reason, int hours);

    /** 管理员手动解除黑名单 */
    void removeFromBlacklist(Long id);
}
