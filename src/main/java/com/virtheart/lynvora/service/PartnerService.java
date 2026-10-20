package com.virtheart.lynvora.service;

import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.dto.PartnerPayoutDTO;
import com.virtheart.lynvora.entity.vo.AdminPayoutVO;
import com.virtheart.lynvora.entity.vo.CommissionAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerCommissionVO;
import com.virtheart.lynvora.entity.vo.PartnerPayoutVO;
import com.virtheart.lynvora.entity.vo.PartnerProfileVO;
import java.math.BigDecimal;
import java.util.List;

/**
 * 推广伙伴（代理）：邀请码、归因、佣金。
 *
 * <p>归因只发生在注册这一次；佣金只发生在会员订单支付成功这一次。
 * 两个入口都必须「失败不影响主流程」——推广码写错了不能把注册挡住，
 * 计佣出错不能把已经付钱的订单卡住。
 */
public interface PartnerService {

    /** 个人面板：首次访问时懒创建伙伴行与邀请码 */
    PartnerProfileVO profile(Long userId);

    /** 自己的佣金流水，最近 limit 条 */
    List<PartnerCommissionVO> commissions(Long userId, int limit);

    /**
     * 绑定邀请关系。邀请码无效、自邀、已有归因都静默忽略。
     *
     * @param source 来源：web / app / miniprogram
     */
    void bindInviter(Long inviteeId, String inviteCode, String source);

    /** 会员订单支付成功后计佣（额度订单不计） */
    void recordMembershipCommission(VhOrder order);

    /** 订单退款时冲正佣金；没有佣金记录时静默返回 */
    void reverseCommission(String orderNo, String note);

    /** 可提现余额 = 已结算佣金 - 已申请提现（pending + paid） */
    BigDecimal availableAmount(Long partnerId);

    /** 我的提现记录，最近 limit 条 */
    List<PartnerPayoutVO> payouts(Long userId, int limit);

    /** 发起提现：金额不超过可提现余额，同一时间只允许一笔待打款 */
    PartnerPayoutVO requestPayout(Long userId, PartnerPayoutDTO dto);

    /* ===== 后台 ===== */

    PageResult<PartnerAdminVO> page(String keyword, long pageNum, long pageSize);

    PageResult<CommissionAdminVO> pageCommissions(String status, String keyword, long pageNum, long pageSize);

    /** 批量结算：只动 pending 的行，重复调用无副作用 */
    void settle(List<Long> ids);

    PageResult<AdminPayoutVO> pagePayouts(String status, String keyword, long pageNum, long pageSize);

    /** 标记已打款：运营在支付宝/微信/银行转完账后回填 */
    void markPayoutPaid(Long id, Long operatorId);

    /** 驳回提现：账号有误或不符合规则，金额回到可提现余额 */
    void rejectPayout(Long id, Long operatorId, String reason);
}
