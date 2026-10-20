package com.virtheart.lynvora.core.order;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

/**
 * 未支付订单的统一时限。
 *
 * <p>本地关单与渠道侧的 {@code time_expire} 必须用同一个值：只要两边不一致，就会出现
 * 「本地已经关单、用户还能在渠道付款」的资损窗口。支付宝不传 {@code time_expire} 时默认
 * 15 天、微信默认 7 天，都远大于业务时限，所以下单时必须显式传。
 *
 * <p>取 24 小时：会员/额度不占库存，不需要像秒杀那样几分钟就释放；24 小时足够覆盖
 * 用户离开页面、次日再回来支付的场景。超过这个时间则必须重新下单（金额与套餐可能已变）。
 */
public final class OrderTimeout {

    /** 未支付订单存活时间 */
    public static final Duration TTL = Duration.ofHours(24);

    /** 业务时区：渠道的超时时间按北京时间表达，数据库仍存 UTC */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 支付宝 time_expire 只接受 yyyy-MM-dd HH:mm:ss，且以支付宝系统时间为准 */
    private static final DateTimeFormatter ALIPAY = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    private OrderTimeout() {
    }

    /** 支付截止时刻；createTime 缺失时按当前时间兜底，避免把老单算成已过期 */
    public static Instant expireAt(Date createTime) {
        return (createTime == null ? new Date() : createTime).toInstant().plus(TTL);
    }

    /** 支付宝绝对超时时间（北京时间）。用绝对时刻而不是 timeout_express：后者在电脑网站支付里从唤起收银台重新计时 */
    public static String alipayExpire(Date createTime) {
        return ALIPAY.format(expireAt(createTime));
    }
}
