package com.virtheart.lynvora.task;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.mapper.VhApplicationMapper;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.NotificationService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 投递截止提醒：每天上午 9 点跑一次。
 *
 * <p>只提醒「真的投过这个岗位」的人——群发全体用户是把打扰当运营。
 * 去重靠通知表的 bizKey（{@code deadline:岗位id:截止日}）：同一岗位同一截止日
 * 无论任务重跑还是接口重放，都只发一次。
 *
 * <p>邮件是旁路：没有邮箱（微信登录且没绑邮箱）就只发站内通知；
 * 发信失败只记日志，绝不让它把定时任务带崩。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeadlineReminderTask {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 提前几天开始提醒 */
    private static final int DEFAULT_REMIND_DAYS = 3;

    private static final String TEMPLATE_CODE = "deadline_reminder";

    private final VhPositionMapper positionMapper;
    private final VhApplicationMapper applicationMapper;
    private final VhCompanyMapper companyMapper;
    private final VhUserMapper userMapper;
    private final NotificationService notificationService;
    private final MailService mailService;
    private final ConfigService configService;

    @Scheduled(cron = "0 0 9 * * ?")
    public void remind() {
        int remindDays = configService.getInt("site.deadline_remind_days", DEFAULT_REMIND_DAYS);
        LocalDate today = LocalDate.now();
        LocalDate until = today.plusDays(remindDays);

        List<VhPosition> positions = positionMapper.selectList(Wrappers.<VhPosition>lambdaQuery()
            .eq(VhPosition::getStatus, 1)
            .isNotNull(VhPosition::getDeadline)
            .ge(VhPosition::getDeadline, toDate(today))
            .lt(VhPosition::getDeadline, toDate(until.plusDays(1)))
            .orderByAsc(VhPosition::getDeadline));
        if (positions.isEmpty()) {
            return;
        }

        List<Long> positionIds = new ArrayList<>();
        List<Long> companyIds = new ArrayList<>();
        for (VhPosition position : positions) {
            positionIds.add(position.getId());
            if (position.getCompanyId() != null) {
                companyIds.add(position.getCompanyId());
            }
        }

        // 两趟批量查询，不按岗位逐个查：一个岗位一次库会把定时任务拖成慢查询
        Map<Long, List<Long>> usersByPosition = usersByPosition(positionIds);
        Map<Long, String> companyNames = companyNamesOf(companyIds);
        Map<Long, VhUser> users = new HashMap<>();

        int notified = 0;
        int mailed = 0;
        for (VhPosition position : positions) {
            List<Long> userIds = usersByPosition.getOrDefault(position.getId(), List.of());
            if (userIds.isEmpty()) {
                continue;
            }
            LocalDate deadline = position.getDeadline().toInstant()
                .atZone(ZoneId.systemDefault()).toLocalDate();
            long daysLeft = Math.max(0, deadline.toEpochDay() - today.toEpochDay());
            String deadlineText = DAY.format(deadline);
            String title = position.getTitle() == null ? "岗位" : position.getTitle();
            String company = companyNames.getOrDefault(position.getCompanyId(), "该公司");
            String bizKey = "deadline:" + position.getId() + ":" + deadlineText;

            for (Long userId : userIds) {
                notificationService.push(userId, "deadline",
                    company + "「" + title + "」" + daysLeft + " 天后截止",
                    "你投递过的 " + company + " · " + title + " 将于 " + deadlineText + " 截止。",
                    "/progress", bizKey);
                notified++;

                VhUser user = users.computeIfAbsent(userId, userMapper::selectById);
                // 没有邮箱就不发邮件：微信登录的用户不一定绑了邮箱，静默跳过比报错好
                if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
                    continue;
                }
                mailService.sendQuietly(user.getEmail(), TEMPLATE_CODE, Map.of(
                    "nickname", user.getNickname() == null ? "同学" : user.getNickname(),
                    "company", company,
                    "positionTitle", title,
                    "deadline", deadlineText,
                    "daysLeft", String.valueOf(daysLeft)));
                mailed++;
            }
        }
        if (notified > 0) {
            log.info("截止提醒完成: 岗位={} 站内={} 邮件={}", positions.size(), notified, mailed);
        }
    }

    /** positionId -> 投递过它的用户 id 列表（去重、按人） */
    private Map<Long, List<Long>> usersByPosition(List<Long> positionIds) {
        Map<Long, List<Long>> result = new HashMap<>();
        if (positionIds.isEmpty()) {
            return result;
        }
        List<VhApplication> apps = applicationMapper.selectList(Wrappers.<VhApplication>lambdaQuery()
            .select(VhApplication::getPositionId, VhApplication::getUserId)
            .in(VhApplication::getPositionId, positionIds));
        for (VhApplication app : apps) {
            result.computeIfAbsent(app.getPositionId(), key -> new ArrayList<>()).add(app.getUserId());
        }
        return result;
    }

    /** companyId -> 公司简称 */
    private Map<Long, String> companyNamesOf(List<Long> companyIds) {
        Map<Long, String> result = new HashMap<>();
        if (companyIds.isEmpty()) {
            return result;
        }
        for (VhCompany company : companyMapper.selectByIds(companyIds)) {
            result.put(company.getId(), company.getName());
        }
        return result;
    }

    private static Date toDate(LocalDate day) {
        return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }
}
