package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 创建订单。金额一律由服务端按商品重算，不信客户端传值——否则改个请求体就能 1 分钱买会员。
 *
 * @param scene pc 电脑网站支付 / wap 手机网站支付；缺省按 User-Agent 判断
 */
public record CreateOrderDTO(
    @NotBlank(message = "不能为空")
    String kind,

    Long planId,

    @Min(value = 1, message = "最低 1 元")
    Integer amountYuan,

    String scene) {

    /** 会员订单必须带 planId */
    public boolean membershipOrder() {
        return "membership".equals(kind);
    }

    /** 额度订单必须带 amountYuan */
    public boolean creditOrder() {
        return "credit".equals(kind);
    }

    public String sceneOrDefault(String fallback) {
        return scene == null || scene.isBlank() ? fallback : scene.trim().toLowerCase();
    }
}
