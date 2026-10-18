package com.virtheart.lynvora.task;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.NotificationService;
import com.virtheart.lynvora.service.OrderService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 会员续订：每天 9:10 跑一次。
 *
 * <p>做两件事：
 * <ul>
 *   <li><b>到期前提醒</b>：选了自动续订且 N 天内到期的会员，站内 + 邮件告知</li>
 *   <li><b>到期备单</b>：已过期但仍开着自动续订的会员，自动创建续费订单并通知一键支付</li>
 * </ul>
 *
 * <p>「自动续订」在这里的含义是<b>系统替你备好订单、你来一键支付</b>，不是静默扣款——
 * 静默扣款需要用户事先与支付宝签周期扣款协议，那是另一套产品（签约页 + 扣款接口），
 * 对一年一付的会员来说授权成本远高于收益。真要接入时，把这里换成签约扣款即可，
 * 订单与会员模型不用动。
 *
 * <p>去重靠通知表的 bizKey（同一会员同一到期日只提醒/只备一次单）与
 * 「已有 pending 会员订单就不再备」双重保证，任务重跑不会刷屏。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MembershipRenewalTask {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final int DEFAULT_REMIND_DAYS = 7;

    private static final String TEMPLATE_CODE = "renewal_reminder";

    private final VhMembershipMapper membershipMapper;
    private final VhOrderMapper orderMapper;
    private final VhPlanMapper planMapper;
    private final VhUserMapper userMapper;
    private final NotificationService notificationService;
    private final MailService mailService;
    private final ConfigService configService;
    private final OrderService orderService;

    @Scheduled(cron = "0 10 9 * * ?")
    public void run() {
        int remindDays = configService.getInt("membership.renew_remind_days", DEFAULT_REMIND_DAYS);
        LocalDate today = LocalDate.now();
        LocalDate until = today.plusDays(remindDays);

        List<VhMembership> renewing = membershipMapper.selectList(Wrappers.<VhMembership>lambdaQuery()
            .eq(VhMembership::getAutoRenew, 1)
            .eq(VhMembership::getStatus, 1)
            .le(VhMembership::getEndTime, toDate(until.plusDays(1))));
        if (renewing.isEmpty()) {
            return;
        }

        // 批量取套餐与用户，别一个会员查两次库
        Map<Long, VhPlan> plans = new HashMap<>();
        for (VhMembership m : renewing) {
            plans.computeIfAbsent(m.getPlanId(), planMapper::selectById);
        }
        Map<Long, VhUser> users = new HashMap<>();

        int reminded = 0;
        int prepared = 0;
        for (VhMembership membership : renewing) {
            LocalDate endDate = toLocalDate(membership.getEndTime());
            if (endDate == null) {
                continue;
            }
            long daysLeft = Math.max(0, endDate.toEpochDay() - today.toEpochDay());
            VhPlan plan = plans.get(membership.getPlanId());
            String planName = plan == null ? "会员" : plan.getName();
            String amount = plan == null ? "—" : plan.getPrice().toPlainString();
            VhUser user = users.computeIfAbsent(membership.getUserId(), userMapper::selectById);
            String nickname = user == null || user.getNickname() == null ? "同学" : user.getNickname();

            // 1) 到期前提醒（同一天对同一会员只发一次）
            if (daysLeft > 0) {
                String bizKey = "renewal:" + membership.getId() + ":" + DAY.format(endDate);
                notificationService.push(membership.getUserId(), "membership",
                    "会员将在 " + daysLeft + " 天后到期",
                    planName + " 有效期至 " + DAY.format(endDate) + "，到期后功能将回到免费版。",
                    "/benefits", bizKey);
                if (user != null && user.getEmail() != null && !user.getEmail().isBlank()) {
                    mailService.sendQuietly(user.getEmail(), TEMPLATE_CODE, Map.of(
                        "nickname", nickname,
                        "endTime", DAY.format(endDate),
                        "daysLeft", String.valueOf(daysLeft),
                        "amount", amount));
                }
                reminded++;
                continue;
            }

            // 2) 已过期：备好续费订单。已有未付订单就不再备，避免每次跑都堆一张
            if (hasPendingOrder(membership.getUserId())) {
                continue;
            }
            VhOrder order = new VhOrder();
            order.setOrderNo(newOrderNo());
            order.setUserId(membership.getUserId());
            order.setKind("membership");
            order.setPlanId(membership.getPlanId());
            order.setAmountYuan(plan == null ? null : plan.getPrice());
            order.setAutoRenew(1);
            order.setStatus("pending");
            order.setChannel("alipay");
            orderMapper.insert(order);

            notificationService.push(membership.getUserId(), "membership",
                "续费订单已备好",
                planName + " 已到期，续费订单（" + amount + " 元）已备好，打开权益中心一键支付即可续期。",
                "/benefits", "renewal-order:" + membership.getId() + ":" + DAY.format(endDate));
            prepared++;
            log.info("会员续费备单: userId={} membershipId={} orderNo={}",
                membership.getUserId(), membership.getId(), order.getOrderNo());
        }
        if (reminded > 0 || prepared > 0) {
            log.info("会员续订任务完成: 提醒={} 备单={}", reminded, prepared);
        }
    }

    private boolean hasPendingOrder(Long userId) {
        return orderMapper.selectCount(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getUserId, userId)
            .eq(VhOrder::getKind, "membership")
            .eq(VhOrder::getStatus, "pending")) > 0;
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null
            : Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static Date toDate(LocalDate day) {
        return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    private static String newOrderNo() {
        String time = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        int suffix = (int) (Math.random() * 90000) + 10000;
        return "LV" + time + suffix;
    }
}
