package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhAgentCredit;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;
import com.virtheart.lynvora.entity.vo.CreditEntryVO;
import com.virtheart.lynvora.entity.vo.CreditPurchaseVO;
import com.virtheart.lynvora.mapper.VhAgentCreditMapper;
import com.virtheart.lynvora.service.AgentCreditService;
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

    /** 新人赠送：够试几次 AI 会话，不至于让人一进来就撞额度墙 */
    private static final int WELCOME_CREDITS = 200;

    /** 购买比例：10 元 = 1000 Credits */
    private static final int CREDITS_PER_YUAN = 100;

    private static final int MIN_PURCHASE_YUAN = 1;

    private static final String KIND_WELCOME = "welcome";
    private static final String KIND_PURCHASE = "purchase";

    private static final int LEDGER_LIMIT = 20;

    private final NotificationService notificationService;

    @Override
    public long balance(Long userId) {
        List<Map<String, Object>> rows = listMaps(new QueryWrapper<VhAgentCredit>()
            .select("COALESCE(SUM(change_credits), 0) AS total")
            .eq("user_id", userId));
        if (rows.isEmpty()) {
            return 0;
        }
        Object total = rows.get(0).get("total");
        // 负余额只可能是历史异常：对外一律按 0 出参，别把账目问题变成用户体验问题
        return total instanceof Number value ? Math.max(value.longValue(), 0) : 0;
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
        return new AgentCreditVO(balance(userId), ledger);
    }

    @Override
    public CreditPurchaseVO purchase(Long userId, int amountYuan) {
        if (amountYuan < MIN_PURCHASE_YUAN) {
            throw new BizException("最低购买 " + MIN_PURCHASE_YUAN + " 元");
        }
        // 目前没有接支付网关：这里直接入账，属于开发期行为。
        // 接支付后必须改成「下单 → 支付回调确认 → 才写这条流水」，否则等于免费发额度。
        int credits = amountYuan * CREDITS_PER_YUAN;
        VhAgentCredit credit = new VhAgentCredit();
        credit.setUserId(userId);
        credit.setChangeCredits(credits);
        credit.setKind(KIND_PURCHASE);
        credit.setAmountYuan(BigDecimal.valueOf(amountYuan));
        credit.setRemark("购买 " + amountYuan + " 元 / " + credits + " Credits");
        save(credit);
        notifyPurchased(userId, credit.getId(), amountYuan, credits);
        return new CreditPurchaseVO(balance(userId), credits, BigDecimal.valueOf(amountYuan));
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
        VhAgentCredit credit = new VhAgentCredit();
        credit.setUserId(userId);
        credit.setChangeCredits(WELCOME_CREDITS);
        credit.setKind(KIND_WELCOME);
        credit.setRemark("新人赠送");
        try {
            save(credit);
        } catch (DuplicateKeyException ignored) {
            // 生成列 welcome_key 的唯一索引挡住了重复发放：已经领过，什么也不用做
        }
    }
}
