package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhAgentCredit;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;
import com.virtheart.lynvora.entity.vo.CreditEntryVO;
import com.virtheart.lynvora.mapper.VhAgentCreditMapper;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.NotificationService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AgentCreditServiceImpl extends MPJBaseServiceImpl<VhAgentCreditMapper, VhAgentCredit>
    implements AgentCreditService {

    /** 新人赠送开关：后台可关，关了就不发放、前台也不展示 */
    private static final String CFG_WELCOME_ENABLED = "credit.welcome_enabled";

    /** 新人赠送数量：够试几次 AI 会话，不至于让人一进来就撞额度墙 */
    private static final String CFG_WELCOME_AMOUNT = "credit.welcome_amount";
    private static final int DEFAULT_WELCOME_AMOUNT = 200;

    /** 购买比例：10 元 = 1000 Credits */
    private static final int CREDITS_PER_YUAN = 100;

    private static final int MIN_PURCHASE_YUAN = 1;

    private static final String KIND_WELCOME = "welcome";
    private static final String KIND_PURCHASE = "purchase";
    private static final String KIND_GIFT = "gift";
    private static final String KIND_CONSUME = "consume";
    private static final String KIND_REFUND = "refund";
    private static final String KIND_REVOKE = "revoke";

    private static final int LEDGER_LIMIT = 20;

    private final NotificationService notificationService;
    private final ConfigService configService;

    @Override
    public int balance(Long userId) {
        List<Map<String, Object>> rows = listMaps(new QueryWrapper<VhAgentCredit>()
            .select("COALESCE(SUM(change_credits), 0) AS total")
            .eq("user_id", userId));
        if (rows.isEmpty()) {
            return 0;
        }
        Object total = rows.get(0).get("total");
        // 负余额只可能是历史异常：对外一律按 0 出参，别把账目问题变成用户体验问题
        long value = total instanceof Number number ? Math.max(number.longValue(), 0) : 0;
        return Math.toIntExact(Math.min(value, Integer.MAX_VALUE));
    }

    @Override
    public AgentCreditVO myCredits(Long userId) {
        // 首次访问时补发：这是唯一需要"每个用户都有"的入口，放在这里不漏人也不用改注册流程
        grantWelcome(userId);
        List<CreditEntryVO> ledger = list(Wrappers.<VhAgentCredit>lambdaQuery()
                .eq(VhAgentCredit::getUserId, userId)
                .orderByDesc(VhAgentCredit::getCreateTime)
                .orderByDesc(VhAgentCredit::getId)
                .last("LIMIT " + LEDGER_LIMIT))
            .stream().map(CreditEntryVO::of).toList();
        return new AgentCreditVO(balance(userId), ledger, welcomeGrant());
    }

    @Override
    public void purchase(Long userId, int amountYuan, String orderNo) {
        if (amountYuan < MIN_PURCHASE_YUAN) {
            throw new BizException("最低购买 " + MIN_PURCHASE_YUAN + " 元");
        }
        // 只从支付回调或后台线下收款进来：钱已确认收到，才写这条流水
        int credits = amountYuan * CREDITS_PER_YUAN;
        VhAgentCredit credit = new VhAgentCredit();
        credit.setUserId(userId);
        credit.setChangeCredits(credits);
        credit.setKind(KIND_PURCHASE);
        credit.setAmountYuan(BigDecimal.valueOf(amountYuan));
        credit.setOrderNo(orderNo);
        credit.setRemark("购买 " + amountYuan + " 元 / " + credits + " Credits");
        save(credit);
        notifyPurchased(userId, credit.getId(), amountYuan, credits);
    }

    @Override
    public void gift(Long userId, int credits, String orderNo) {
        if (credits <= 0) {
            throw new BizException("赠送额度必须大于 0");
        }
        VhAgentCredit credit = new VhAgentCredit();
        credit.setUserId(userId);
        credit.setChangeCredits(credits);
        credit.setKind(KIND_GIFT);
        credit.setOrderNo(orderNo);
        credit.setRemark("平台赠送 " + credits + " Credits");
        save(credit);
        notificationService.push(userId, "credit", "额度已到账",
            "平台赠送 " + credits + " Credits，当前余额已更新。",
            "/benefits", "credit:" + credit.getId());
    }

    /**
     * 购买成功给本人留一条站内信。
     *
     * <p>bizKey 用流水 id：同一笔入账只通知一次。支付回调重放时按 id 挡住，
     * 不会因为渠道重试就给人连发几条。
     */
    private void notifyPurchased(Long userId, Long ledgerId, int amountYuan, int credits) {
        notificationService.push(userId, "credit", "额度已到账",
            "购买 " + amountYuan + " 元获得 " + credits + " Credits，当前余额已更新。",
            "/benefits", "credit:" + ledgerId);
    }

    @Override
    public void grantWelcome(Long userId) {
        if (!configService.getBool(CFG_WELCOME_ENABLED, true)) {
            // 运营关掉了赠送：什么都不发。已发过的不追回
            return;
        }
        int amount = Math.max(0, configService.getInt(CFG_WELCOME_AMOUNT, DEFAULT_WELCOME_AMOUNT));
        if (amount == 0) {
            return;
        }
        VhAgentCredit credit = new VhAgentCredit();
        credit.setUserId(userId);
        credit.setChangeCredits(amount);
        credit.setKind(KIND_WELCOME);
        credit.setRemark("新人赠送 " + amount + " Credits");
        try {
            save(credit);
        } catch (DuplicateKeyException ignored) {
            // 生成列 welcome_key 的唯一索引挡住了重复发放：已经领过，什么也不用做
        }
    }

    /** 当前新人赠送配置，随额度一起下发：前台据此展示/隐藏赠送说明 */
    private AgentCreditVO.WelcomeGrant welcomeGrant() {
        boolean enabled = configService.getBool(CFG_WELCOME_ENABLED, true);
        int amount = enabled
            ? Math.max(0, configService.getInt(CFG_WELCOME_AMOUNT, DEFAULT_WELCOME_AMOUNT))
            : 0;
        return new AgentCreditVO.WelcomeGrant(enabled, amount);
    }

    @Override
    public int consume(Long userId, int credits, String description) {
        if (credits <= 0) {
            return balance(userId); // 0/负扣费没有意义：直接返回余额，不写流水
        }
        VhAgentCredit entry = new VhAgentCredit();
        entry.setUserId(userId);
        entry.setChangeCredits(-credits);
        entry.setKind(KIND_CONSUME);
        entry.setRemark(description);
        save(entry);
        return balance(userId);
    }

    @Override
    public void refund(Long userId, int credits, String orderNo) {
        if (credits <= 0) {
            return;
        }
        VhAgentCredit entry = new VhAgentCredit();
        entry.setUserId(userId);
        entry.setChangeCredits(-credits);
        entry.setKind(KIND_REFUND);
        entry.setOrderNo(orderNo);
        entry.setRemark("订单退款冲正 " + orderNo);
        save(entry);
    }

    @Override
    public void revokeGift(Long userId, int credits, String orderNo) {
        if (credits <= 0) {
            return;
        }
        VhAgentCredit entry = new VhAgentCredit();
        entry.setUserId(userId);
        entry.setChangeCredits(-credits);
        entry.setKind(KIND_REVOKE);
        entry.setOrderNo(orderNo);
        entry.setRemark("赠送撤销冲正 " + orderNo);
        save(entry);
    }
}