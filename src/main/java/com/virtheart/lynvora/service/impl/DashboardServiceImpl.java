package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.virtheart.lynvora.core.llm.CreditPricing;
import com.virtheart.lynvora.entity.VhAgentMessage;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhLlmModel;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhSmsLog;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.VhUserProfile;
import com.virtheart.lynvora.entity.VhAgentConversation;
import com.virtheart.lynvora.entity.vo.DashboardVO;
import com.virtheart.lynvora.mapper.VhAgentConversationMapper;
import com.virtheart.lynvora.mapper.VhAgentMessageMapper;
import com.virtheart.lynvora.mapper.VhApplicationMapper;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhLlmModelMapper;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhSmsLogMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.mapper.VhUserProfileMapper;
import com.virtheart.lynvora.service.DashboardService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 仪表盘聚合。
 *
 * <p>三条口径纪律，改这个类之前先读：
 * <ol>
 *   <li><b>时间窗一律按自然日</b>，边界用 Asia/Shanghai 显式算。不能用
 *       {@code LocalDateTime.now().minusDays(7)}——那是滚动 7×24 小时，和「近 7 天」的
 *       柱状图对不上，而且容器时区没钉死时会整体偏 8 小时。</li>
 *   <li><b>金额按 paid_at 归日</b>，不是 create_time。23:59 下单、00:01 付款的订单
 *       属于付款那天，否则每天的收入都会有一笔跑到前一天。</li>
 *   <li><b>AI 的「收入」不是现金</b>，是 Credits 消耗折算（1 元 = 100 Credits）。
 *       它与订单 GMV 是两套账，页面上并列展示但绝不能相加。</li>
 * </ol>
 *
 * <p>没有缓存。当前量级（万级用户、十万级消息）十几个聚合查询是毫秒级；
 * 引入汇总表反而要面对「跑批失败 → 数字停更」这类更贵的问题。
 */
@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {

    /** 统计口径的时区。与前端展示、运营作息一致，不跟随 JVM 默认时区 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final DateTimeFormatter SQL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /** AI 成本展示到 4 位：单条消息常常不到 1 分钱，抹成两位就全是 0 */
    private static final int COST_SCALE = 4;

    private final VhUserMapper userMapper;
    private final VhUserProfileMapper profileMapper;
    private final VhOrderMapper orderMapper;
    private final VhMembershipMapper membershipMapper;
    private final VhAgentConversationMapper conversationMapper;
    private final VhAgentMessageMapper messageMapper;
    private final VhApplicationMapper applicationMapper;
    private final VhPositionMapper positionMapper;
    private final VhCompanyMapper companyMapper;
    private final VhSmsLogMapper smsLogMapper;
    private final VhLlmModelMapper llmModelMapper;

    @Override
    public DashboardVO overview(int days) {
        int window = days == 30 ? 30 : 7;
        LocalDate today = LocalDate.now(ZONE);
        LocalDate start = today.minusDays(window - 1L);
        LocalDateTime from = start.atStartOfDay();
        LocalDateTime to = today.plusDays(1).atStartOfDay();
        LocalDateTime prevFrom = from.minusDays(window);
        LocalDateTime now = LocalDateTime.now(ZONE);

        int newUsers = countUsers(from, to);
        int prevNewUsers = countUsers(prevFrom, from);
        int newUsersToday = countUsers(today.atStartOfDay(), to);
        int newUsersYesterday = countUsers(today.minusDays(1).atStartOfDay(), today.atStartOfDay());

        Paid paid = paid(from, to);
        Paid prevPaid = paid(prevFrom, from);
        Paid paidToday = paid(today.atStartOfDay(), to);
        Paid paidYesterday = paid(today.minusDays(1).atStartOfDay(), today.atStartOfDay());

        // 会员：status 只是「有没有开通过」，真正有效还要看到期时间——
        // 续费任务没跑或历史脏数据都会留下 status=1 但已过期的行
        int activeMembers = countMembers(now, null);
        int membersExpiring7d = countMembers(now, now.plusDays(7));
        int renewRemindMembers = (int) membershipMapper.selectCount(new QueryWrapper<VhMembership>()
            .eq("deleted", 0)
            .eq("status", 1)
            .eq("renew_remind", 1)
            .gt("end_time", now)).longValue();

        DashboardVO.Ai ai = ai(from, to);
        DashboardVO.Content content = content(from, today, now);

        DashboardVO.Kpi kpi = new DashboardVO.Kpi(
            (int) userMapper.selectCount(new QueryWrapper<VhUser>().eq("deleted", 0)).longValue(),
            newUsers, prevNewUsers, newUsersToday, newUsersYesterday,
            paid.amount(), prevPaid.amount(), paidToday.amount(), paidYesterday.amount(),
            paid.orders(), activeMembers, membersExpiring7d, renewRemindMembers);

        return new DashboardVO(
            LocalDateTime.now(ZONE).format(STAMP), window, kpi,
            points(from, window),
            funnel(from, to),
            ai, content,
            attention(now, today, membersExpiring7d, content),
            recent(today));
    }

    /* ================= 用户与收入 ================= */

    private int countUsers(LocalDateTime from, LocalDateTime to) {
        return (int) userMapper.selectCount(new QueryWrapper<VhUser>()
            .eq("deleted", 0)
            .ge("create_time", from)
            .lt("create_time", to)).longValue();
    }

    private int countMembers(LocalDateTime now, LocalDateTime ceiling) {
        QueryWrapper<VhMembership> wrapper = new QueryWrapper<VhMembership>()
            .eq("deleted", 0)
            .eq("status", 1)
            .gt("end_time", now);
        if (ceiling != null) {
            wrapper.le("end_time", ceiling);
        }
        return (int) membershipMapper.selectCount(wrapper).longValue();
    }

    /** 窗口内的实收：只认 status=paid，且按 paid_at 归日 */
    private Paid paid(LocalDateTime from, LocalDateTime to) {
        List<Map<String, Object>> rows = orderMapper.selectMaps(new QueryWrapper<VhOrder>()
            .select("COALESCE(SUM(amount_yuan), 0) AS amount", "COUNT(*) AS orders")
            .eq("status", "paid")
            .eq("deleted", 0)
            .ge("paid_at", from)
            .lt("paid_at", to));
        Map<String, Object> row = rows.isEmpty() ? Map.of() : rows.get(0);
        return new Paid(money(row.get("amount")), asInt(row.get("orders")));
    }

    private record Paid(BigDecimal amount, int orders) {
    }

    /**
     * 逐日序列。没有数据的那天补 0——柱状图缺柱和「当天是 0」是两件事，
     * 补 0 才能让「连续三天没人注册」一眼看出来。
     */
    private List<DashboardVO.Point> points(LocalDateTime from, int window) {
        Map<String, Integer> users = new HashMap<>();
        for (Map<String, Object> row : userMapper.selectMaps(new QueryWrapper<VhUser>()
            .select("DATE_FORMAT(create_time, '%Y-%m-%d') AS d", "COUNT(*) AS c")
            .eq("deleted", 0)
            .ge("create_time", from)
            .groupBy("d"))) {
            users.put(String.valueOf(row.get("d")), asInt(row.get("c")));
        }

        Map<String, BigDecimal> revenue = new HashMap<>();
        for (Map<String, Object> row : orderMapper.selectMaps(new QueryWrapper<VhOrder>()
            .select("DATE_FORMAT(paid_at, '%Y-%m-%d') AS d", "COALESCE(SUM(amount_yuan), 0) AS s")
            .eq("status", "paid")
            .eq("deleted", 0)
            .ge("paid_at", from)
            .groupBy("d"))) {
            revenue.put(String.valueOf(row.get("d")), money(row.get("s")));
        }

        LocalDate start = from.toLocalDate();
        List<DashboardVO.Point> points = new ArrayList<>(window);
        for (int i = 0; i < window; i++) {
            LocalDate day = start.plusDays(i);
            String key = day.toString();
            points.add(new DashboardVO.Point(day.format(DAY),
                users.getOrDefault(key, 0),
                revenue.getOrDefault(key, BigDecimal.ZERO)));
        }
        return points;
    }

    /* ================= 漏斗 ================= */

    /**
     * 同批人漏斗：先框出窗口内注册的用户，再逐段看这批人里有多少人到过下一步。
     *
     * <p>不用「各表分别按窗口计数」——那样得出来的投递数可能大于注册数，
     * 段间转化率超过 100%，漏斗就失去了被相信的资格。
     */
    private DashboardVO.Funnel funnel(LocalDateTime from, LocalDateTime to) {
        String cohort = "SELECT id FROM vh_user WHERE deleted = 0"
            + " AND create_time >= '" + from.format(SQL_TIME) + "'"
            + " AND create_time < '" + to.format(SQL_TIME) + "'";

        int registered = countUsers(from, to);

        // 每一步都数「人」不是数「行」：一个用户可以有 5 个会话、10 条投递，
        // 按行数会得出「对话人数 > 注册人数」的漏斗。
        int profiled = distinctUsers(profileMapper.selectMaps(new QueryWrapper<VhUserProfile>()
            .select("COUNT(DISTINCT user_id) AS c")
            .inSql("user_id", cohort)
            .isNotNull("real_name").ne("real_name", "")
            .isNotNull("target_role").ne("target_role", "")));

        // 会话表有 @TableLogic，deleted 条件由 MyBatis-Plus 自动追加
        int chatted = distinctUsers(conversationMapper.selectMaps(new QueryWrapper<VhAgentConversation>()
            .select("COUNT(DISTINCT user_id) AS c")
            .inSql("user_id", cohort)));

        int applied = distinctUsers(applicationMapper.selectMaps(new QueryWrapper<VhApplication>()
            .select("COUNT(DISTINCT user_id) AS c")
            .eq("deleted", 0)
            .inSql("user_id", cohort)));

        int paid = distinctUsers(orderMapper.selectMaps(new QueryWrapper<VhOrder>()
            .select("COUNT(DISTINCT user_id) AS c")
            .eq("deleted", 0)
            .eq("status", "paid")
            .ne("channel", "gift")
            .inSql("user_id", cohort)));

        return new DashboardVO.Funnel(registered, profiled, chatted, applied, paid);
    }

    private static int distinctUsers(List<Map<String, Object>> rows) {
        return rows.isEmpty() ? 0 : asInt(rows.get(0).get("c"));
    }

    /* ================= AI ================= */

    /**
     * 与 /llm/usage 同一套口径：快照优先、历史行按当前成本价补算。
     * 差异只有时间窗——这里是自然日，那边是滚动小时数。
     */
    private DashboardVO.Ai ai(LocalDateTime from, LocalDateTime to) {
        List<Map<String, Object>> rows = messageMapper.selectMaps(new QueryWrapper<VhAgentMessage>()
            .select("model_code AS modelCode",
                "COUNT(*) AS turns",
                "COALESCE(SUM(credits), 0) AS credits",
                "COALESCE(SUM(cost_yuan), 0) AS snapCost",
                "COALESCE(SUM(CASE WHEN cost_yuan IS NULL THEN input_tokens ELSE 0 END), 0) AS legacyInput",
                "COALESCE(SUM(CASE WHEN cost_yuan IS NULL THEN output_tokens ELSE 0 END), 0) AS legacyOutput")
            .eq("role", "assistant")
            .ge("create_time", from)
            .lt("create_time", to)
            .groupBy("model_code"));

        Map<String, VhLlmModel> configs = llmModelMapper.selectList(null).stream()
            .collect(Collectors.toMap(VhLlmModel::getModelCode, Function.identity(), (a, b) -> a));

        int turns = 0;
        int credits = 0;
        BigDecimal cost = BigDecimal.ZERO;
        boolean estimated = false;
        List<DashboardVO.ModelUsage> models = new ArrayList<>();

        for (Map<String, Object> row : rows) {
            String code = row.get("modelCode") == null ? "unknown" : String.valueOf(row.get("modelCode"));
            VhLlmModel config = configs.get(code);
            int rowTurns = asInt(row.get("turns"));
            int rowCredits = asInt(row.get("credits"));
            BigDecimal rowCost = money(row.get("snapCost"));

            long legacyInput = asLong(row.get("legacyInput"));
            long legacyOutput = asLong(row.get("legacyOutput"));
            if (legacyInput > 0 || legacyOutput > 0) {
                estimated = true;
                rowCost = rowCost.add(CreditPricing.costYuan(config,
                    (int) legacyInput, (int) legacyOutput));
            }

            turns += rowTurns;
            credits += rowCredits;
            cost = cost.add(rowCost);
            models.add(new DashboardVO.ModelUsage(code,
                config == null ? code : config.getDisplayName(),
                rowTurns, rowCredits, rowCost.setScale(COST_SCALE, RoundingMode.HALF_UP)));
        }

        models.sort(Comparator.comparingInt(DashboardVO.ModelUsage::credits).reversed());
        models = models.stream().limit(4).toList();

        BigDecimal revenue = BigDecimal.valueOf(credits)
            .divide(CreditPricing.CREDITS_PER_YUAN, COST_SCALE, RoundingMode.HALF_UP);
        cost = cost.setScale(COST_SCALE, RoundingMode.HALF_UP);

        return new DashboardVO.Ai(turns, credits, revenue, cost,
            revenue.subtract(cost), estimated, models);
    }

    /* ================= 内容 ================= */

    private DashboardVO.Content content(LocalDateTime from, LocalDate today, LocalDateTime now) {
        QueryWrapper<VhPosition> online = new QueryWrapper<VhPosition>()
            .eq("deleted", 0)
            .eq("status", 1);

        int positionsOnline = (int) positionMapper.selectCount(online).longValue();
        int closing7d = (int) positionMapper.selectCount(new QueryWrapper<VhPosition>()
            .eq("deleted", 0).eq("status", 1)
            .ge("deadline", today).le("deadline", today.plusDays(7))).longValue();
        int expiredOnline = (int) positionMapper.selectCount(new QueryWrapper<VhPosition>()
            .eq("deleted", 0).eq("status", 1)
            .lt("deadline", today)).longValue();
        int newPositions7d = (int) positionMapper.selectCount(new QueryWrapper<VhPosition>()
            .eq("deleted", 0)
            .ge("create_time", from)).longValue();
        int companies = (int) companyMapper.selectCount(new QueryWrapper<VhCompany>()
            .eq("deleted", 0).eq("status", 1)).longValue();

        List<Map<String, Object>> cityRows = positionMapper.selectMaps(new QueryWrapper<VhPosition>()
            .select("COUNT(DISTINCT city_code) AS cities")
            .eq("deleted", 0).eq("status", 1)
            .isNotNull("city_code"));
        int cities = cityRows.isEmpty() ? 0 : asInt(cityRows.get(0).get("cities"));

        return new DashboardVO.Content(positionsOnline, closing7d, expiredOnline,
            companies, cities, newPositions7d);
    }

    /* ================= 待处理 ================= */

    private List<DashboardVO.Attention> attention(LocalDateTime now, LocalDate today,
                                                 int expiring, DashboardVO.Content content) {
        List<DashboardVO.Attention> items = new ArrayList<>();

        // 支付掉单：超过 30 分钟仍未支付。只看近 7 天，更早的是历史垃圾单，不值得报警
        int pending = (int) orderMapper.selectCount(new QueryWrapper<VhOrder>()
            .eq("deleted", 0).eq("status", "pending")
            .ge("create_time", now.minusDays(7))
            .lt("create_time", now.minusMinutes(30))).longValue();
        if (pending > 0) {
            items.add(new DashboardVO.Attention("pendingOrders", "danger", pending,
                "超过 30 分钟未支付，可能已掉单"));
        }

        if (content.closing7d() > 0) {
            List<Map<String, Object>> rows = positionMapper.selectMaps(new QueryWrapper<VhPosition>()
                .select("MIN(deadline) AS earliest")
                .eq("deleted", 0).eq("status", 1)
                .ge("deadline", today).le("deadline", today.plusDays(7)));
            // deadline 是 DATETIME，驱动可能给 LocalDateTime 或 java.sql.Date——
            // 统一按字符串取前 10 位（yyyy-MM-dd），再截成 MM-dd
            String earliest = "";
            if (!rows.isEmpty() && rows.get(0).get("earliest") != null) {
                String raw = String.valueOf(rows.get(0).get("earliest"));
                if (raw.length() >= 10) {
                    earliest = "最早 " + raw.substring(5, 10) + " 截止";
                }
            }
            items.add(new DashboardVO.Attention("closingPositions", "warn",
                content.closing7d(), earliest));
        }

        if (content.expiredOnline() > 0) {
            items.add(new DashboardVO.Attention("expiredPositions", "warn",
                content.expiredOnline(), "已过截止日期仍在架，需要下架或补新批次"));
        }

        LocalDateTime since24 = now.minusHours(24);
        int smsTotal = (int) smsLogMapper.selectCount(new QueryWrapper<VhSmsLog>()
            .ge("create_time", since24)).longValue();
        int smsFailed = (int) smsLogMapper.selectCount(new QueryWrapper<VhSmsLog>()
            .ge("create_time", since24).eq("success", 0)).longValue();
        if (smsFailed > 0) {
            String rate = smsTotal == 0 ? "—"
                : BigDecimal.valueOf(smsTotal - smsFailed)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(smsTotal), 1, RoundingMode.HALF_UP)
                    .toPlainString() + "%";
            items.add(new DashboardVO.Attention("smsFailed", "warn", smsFailed,
                "近 24 小时成功率 " + rate));
        }

        if (expiring > 0) {
            items.add(new DashboardVO.Attention("expiringMembers", "info", expiring,
                "到期前发提醒，续费需用户手动支付"));
        }

        return items;
    }

    /* ================= 最近动态 ================= */

    private List<DashboardVO.Activity> recent(LocalDate today) {
        List<Timed> events = new ArrayList<>();

        List<VhUser> users = userMapper.selectList(new QueryWrapper<VhUser>()
            .select("id", "wx_unionid", "phone", "create_time")
            .eq("deleted", 0)
            .orderByDesc("create_time")
            .last("LIMIT 5"));
        for (VhUser user : users) {
            String channel = user.getWxUnionid() != null ? "微信扫码"
                : user.getPhone() != null ? "手机号" : "账号密码";
            events.add(new Timed(instant(user.getCreateTime()),
                new DashboardVO.Activity("signup", "", "新用户注册", channel)));
        }

        List<VhOrder> orders = orderMapper.selectList(new QueryWrapper<VhOrder>()
            .select("amount_yuan", "channel", "kind", "paid_at")
            .eq("deleted", 0).eq("status", "paid")
            .isNotNull("paid_at")
            .orderByDesc("paid_at")
            .last("LIMIT 5"));
        for (VhOrder order : orders) {
            String channel = switch (order.getChannel()) {
                case "wechat" -> "微信";
                case "alipay" -> "支付宝";
                case "manual" -> "线下收款";
                case "gift" -> "平台赠送";
                default -> order.getChannel();
            };
            String kind = "credit".equals(order.getKind()) ? "额度包" : "会员";
            events.add(new Timed(instant(order.getPaidAt()), new DashboardVO.Activity("payment",
                "", "支付成功", "¥" + order.getAmountYuan().toPlainString() + " · " + channel + " · " + kind)));
        }

        List<VhApplication> applications = applicationMapper.selectList(new QueryWrapper<VhApplication>()
            .select("company", "role", "create_time")
            .eq("deleted", 0)
            .orderByDesc("create_time")
            .last("LIMIT 5"));
        for (VhApplication application : applications) {
            events.add(new Timed(instant(application.getCreateTime()), new DashboardVO.Activity(
                "application", "", "投递记录", application.getCompany() + " · " + application.getRole())));
        }

        events.sort(Comparator.comparing(Timed::at).reversed());

        List<DashboardVO.Activity> result = new ArrayList<>();
        for (Timed event : events.stream().limit(6).toList()) {
            DashboardVO.Activity activity = event.activity();
            result.add(new DashboardVO.Activity(activity.type(), formatAt(event.at(), today),
                activity.title(), activity.detail()));
        }
        return result;
    }

    /** 内部用的带时间戳动态，排序完就丢掉时间原值 */
    private record Timed(LocalDateTime at, DashboardVO.Activity activity) {
    }

    /** 今天只显示时分；更早的带上日期，否则「18:31」看不出是哪天 */
    private String formatAt(LocalDateTime at, LocalDate today) {
        return at.toLocalDate().equals(today)
            ? at.format(CLOCK) : at.format(DAY) + " " + at.format(CLOCK);
    }

    private static LocalDateTime instant(Date date) {
        return date == null ? LocalDateTime.MIN
            : date.toInstant().atZone(ZONE).toLocalDateTime();
    }

    /* ================= 取值助手 ================= */

    private static int asInt(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static long asLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static BigDecimal money(Object value) {
        return value instanceof BigDecimal b ? b : BigDecimal.ZERO;
    }
}
