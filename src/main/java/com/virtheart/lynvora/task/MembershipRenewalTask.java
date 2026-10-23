package com.virtheart.lynvora.task;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.NotificationService;
import com.virtheart.lynvora.service.SmsService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 会员到期提醒：每天 9:10 给开启提醒、N 天内到期的会员发通知。
 *
 * <p>站内信始终发；邮件和短信只在用户已绑定邮箱/手机号时发，未绑定就只发站内信。
 *
 * <p>只提醒，不备单、不自动扣款。支付宝/微信的静默扣款要先和用户签周期扣款协议，
 * 那是另一套产品；这里的开关只决定用户收不收提醒。
 *
 * <p>三个通道都以通知表的 bizKey 去重：同一会员同一到期日只提醒一次，
 * 任务重跑不会每天刷一封邮件/短信。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MembershipRenewalTask {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final int DEFAULT_REMIND_DAYS = 7;

    private static final String TEMPLATE_CODE = "renewal_reminder";

    private final VhMembershipMapper membershipMapper;
    private final VhPlanMapper planMapper;
    private final VhUserMapper userMapper;
    private final NotificationService notificationService;
    private final MailService mailService;
    private final SmsService smsService;
    private final ConfigService configService;

    @Scheduled(cron = "0 10 9 * * ?")
    public void run() {
        int remindDays = configService.getInt("membership.renew_remind_days", DEFAULT_REMIND_DAYS);
        LocalDate today = LocalDate.now();
        LocalDate until = today.plusDays(remindDays);

        List<VhMembership> renewing = membershipMapper.selectList(Wrappers.<VhMembership>lambdaQuery()
            .eq(VhMembership::getRenewRemind, 1)
            .eq(VhMembership::getStatus, 1)
            .ge(VhMembership::getEndTime, toDate(today))
            .lt(VhMembership::getEndTime, toDate(until.plusDays(1))));
        if (renewing.isEmpty()) {
            return;
        }

        Map<Long, VhPlan> plans = new HashMap<>();
        Map<Long, VhUser> users = new HashMap<>();
        int reminded = 0;
        for (VhMembership membership : renewing) {
            LocalDate endDate = toLocalDate(membership.getEndTime());
            if (endDate == null) {
                continue;
            }
            long daysLeft = endDate.toEpochDay() - today.toEpochDay();
            if (daysLeft <= 0) {
                continue;
            }
            // 注册赠送的会员没有套餐，按「会员」出文案
            VhPlan plan = membership.getPlanId() == null ? null
                : plans.computeIfAbsent(membership.getPlanId(), planMapper::selectById);
            String planName = plan == null ? "会员" : plan.getName();
            VhUser user = users.computeIfAbsent(membership.getUserId(), userMapper::selectById);
            String nickname = user == null || user.getNickname() == null ? "同学" : user.getNickname();

            boolean fresh = notificationService.push(membership.getUserId(), "membership",
                "会员将在 " + daysLeft + " 天后到期",
                planName + " 有效期至 " + DAY.format(endDate) + "，到期后功能将回到免费版。续费请到权益中心手动支付。",
                "/benefits", "renewal:" + membership.getId() + ":" + DAY.format(endDate));
            if (!fresh) {
                continue;
            }
            reminded++;
            if (user == null) {
                continue;
            }
            if (user.getEmail() != null && !user.getEmail().isBlank()) {
                mailService.sendQuietly(user.getEmail(), TEMPLATE_CODE, Map.of(
                    "nickname", nickname,
                    "planName", planName,
                    "endTime", DAY.format(endDate),
                    "daysLeft", String.valueOf(daysLeft)));
            }
            if (user.getPhone() != null && !user.getPhone().isBlank()) {
                smsService.sendNoticeQuietly(user.getPhone(), "membership_expire", Map.of(
                    "planName", planName,
                    "endTime", DAY.format(endDate),
                    "daysLeft", String.valueOf(daysLeft)), membership.getUserId());
            }
        }
        if (reminded > 0) {
            log.info("会员到期提醒完成: 提醒={}", reminded);
        }
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null
            : Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static Date toDate(LocalDate day) {
        return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }
}
