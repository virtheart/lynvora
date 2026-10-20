package com.virtheart.lynvora.core.order;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;

/**
 * 渠道支付时间的解析。
 *
 * <p>两个渠道给的格式不同：支付宝是 {@code yyyy-MM-dd HH:mm:ss}（不带时区，按北京时间理解），
 * 微信是 RFC3339（{@code 2026-10-20T20:00:00+08:00}）。统一解析成 {@link Date}（瞬时值）后
 * 直接写库——库里存 UTC，展示时再转回北京时间。
 *
 * <p>解析失败返回 {@code null}，由调用方决定兜底；不在这里吞异常，避免把时间错误悄悄藏掉。
 */
public final class PaymentTimes {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ALIPAY =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private PaymentTimes() {
    }

    /** 支付宝 gmt_payment；text 为空或格式不对返回 null */
    public static Date alipay(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return clamp(LocalDateTime.parse(text.trim(), ALIPAY).atZone(ZONE).toInstant());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /** 微信 success_time（RFC3339）；text 为空或格式不对返回 null */
    public static Date wechat(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return clamp(OffsetDateTime.parse(text.trim()).toInstant());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /** 渠道与服务器时钟可能有偏差：明显超前的按当前时间，避免仪表盘出现「未来收入」 */
    private static Date clamp(Instant instant) {
        long now = System.currentTimeMillis();
        return instant.toEpochMilli() > now + 5 * 60 * 1000L ? new Date(now) : Date.from(instant);
    }
}
