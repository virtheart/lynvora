package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * 后台仪表盘的一屏数据。
 *
 * <p>一次请求给全页，而不是让前端并发打七八个列表接口——仪表盘的所有数字必须落在
 * <b>同一个时间窗</b>与同一次快照上，否则「新增 18 人」和趋势图最后一根柱子对不上，
 * 运维会先怀疑数据，再怀疑系统。
 *
 * <p>计数一律用 {@code int} 而不是 {@code long}：全局 Jackson 把 Long 序列化成字符串
 * （雪花 ID 防精度丢失），KPI 数字到了前端会变成 "89" 这种字符串，格式化时到处要 Number()。
 * int 不在那条规则里，出参就是真数字。行数级别也远达不到 int 上限。
 *
 * <p>金额是 {@link BigDecimal}（元，两位小数），由前端统一格式化；
 * 后端不做「¥1,234.50」这种展示层拼接。
 */
public record DashboardVO(
    /** 生成时刻，yyyy-MM-dd HH:mm（Asia/Shanghai） */
    String generatedAt,
    /** 统计窗口天数：7 或 30，按自然日，含今天 */
    int days,
    Kpi kpi,
    /** 逐日序列，长度 = days，最后一天是今天；缺失的日期补 0 */
    List<Point> points,
    Funnel funnel,
    Ai ai,
    Content content,
    /** 需要人处理的事，按紧急度排序；没有异常时是空列表 */
    List<Attention> attention,
    /** 最近动态：注册/支付/投递合流，按时间倒序 */
    List<Activity> recent
) {

    /**
     * 四张 KPI 卡的全部原料。环比由前端算（cur/prev），不在后端拼字符串。
     *
     * <p>口径：用户数含禁用、不含逻辑删除；金额只算 status=paid 且按 paid_at 归日；
     * 有效会员必须 status=1 且 end_time 未到期（定时任务没跑时会有过期但 status 仍为 1 的行）。
     */
    public record Kpi(
        int userTotal,
        int newUsers,
        int prevNewUsers,
        int newUsersToday,
        int newUsersYesterday,
        BigDecimal paidAmount,
        BigDecimal prevPaidAmount,
        BigDecimal paidAmountToday,
        BigDecimal paidAmountYesterday,
        int paidOrders,
        int activeMembers,
        int membersExpiring7d,
        int renewRemindMembers
    ) {
    }

    /** 一天的横截面。date 是 MM-dd，只用于坐标轴，不参与计算 */
    public record Point(String date, int users, BigDecimal revenue) {
    }

    /**
     * 同一批人（窗口内注册）的五段转化，用 cohort 而不是各表窗口计数：
     * 后者会出现「投递数 > 注册数」，转化率大于 100% 的漏斗没人敢信。
     *
     * <p>完善资料 = 填了姓名 + 目标岗位（与用户资料页的完整度口径同源，取其中最硬的两项）。
     */
    public record Funnel(
        int registered,
        int profiled,
        int chatted,
        int applied,
        int paid
    ) {
    }

    /**
     * AI 用量与毛利。
     *
     * <p>收入 = 消耗的 Credits ÷ 100（1 元 = 100 Credits），是「额度消耗折算」，
     * <b>不是现金收入</b>，与订单 GMV 不是一回事，不能相加。
     *
     * <p>成本优先用消息行里的 cost_yuan 快照；快照上线前的历史行没有快照，
     * 按模型当前成本价补算（与 /llm/usage 同一套口径，公式共用 CreditPricing）。
     */
    public record Ai(
        int turns,
        int credits,
        BigDecimal revenue,
        BigDecimal cost,
        BigDecimal profit,
        /** 含按当前价补算的历史行：为 true 时页面要标「估」 */
        boolean costEstimated,
        List<ModelUsage> models
    ) {
    }

    /** 按模型的用量拆分，只出前几名；模型成本明细在模型管理页，不在这里重复 */
    public record ModelUsage(String code, String name, int turns, int credits, BigDecimal cost) {
    }

    /** 内容供给的当前状态，不受时间窗影响 */
    public record Content(
        int positionsOnline,
        int closing7d,
        int expiredOnline,
        int companies,
        int cities,
        int newPositions7d
    ) {
    }

    /**
     * 一条待处理事项。
     *
     * <p>文案与跳转由前端按 {@code key} 组装，后端只给数字和一句随数据变化的补充说明
     * （如最早截止日）——后端不承担界面文案。
     *
     * @param level danger / warn / info
     */
    public record Attention(String key, String level, int count, String detail) {
    }

    /** 一条动态。type 决定前端标签样式：signup / payment / application */
    public record Activity(String type, String at, String title, String detail) {
    }
}
