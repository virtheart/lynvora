package com.virtheart.lynvora.core.llm;

import com.virtheart.lynvora.entity.VhLlmModel;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * token 用量 → Credits / 成本 的换算。抽成独立的纯函数类，是为了能脱离 Spring 上下文单测：
 * 这段算术直接决定收用户多少钱，靠人工核对不可靠。
 *
 * <p>两条计价路径：
 * <ol>
 *   <li>模型行上配了售出价（credits/百万 tokens）→ 按售出价算，收入与成本分离，后台能看到毛利；</li>
 *   <li>没配（NULL 或 0）→ 按供应商成本价透传，1 元 = 100 Credits，等于不赚不亏。</li>
 * </ol>
 *
 * <p>单回合最低收 1 Credits：只要产生了 token 就该记账，抹不掉的零头一律向上取整。
 */
public final class CreditPricing {

    /** Credits 与人民币的固定换算：1 元 = 100 Credits */
    public static final BigDecimal CREDITS_PER_YUAN = BigDecimal.valueOf(100);

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private CreditPricing() {
    }

    /**
     * 本回合应扣的 Credits。
     *
     * @return 0 表示没有用量（不计费）；有用量时至少 1
     */
    public static int credits(VhLlmModel model, int inputTokens, int outputTokens) {
        if (model == null || (inputTokens <= 0 && outputTokens <= 0)) {
            return 0;
        }
        BigDecimal in = BigDecimal.valueOf(inputTokens);
        BigDecimal out = BigDecimal.valueOf(outputTokens);

        if (positive(model.getCreditInput()) && positive(model.getCreditOutput())) {
            BigDecimal credits = in.multiply(model.getCreditInput())
                .add(out.multiply(model.getCreditOutput()))
                .divide(MILLION, 6, RoundingMode.HALF_UP);
            return Math.max(credits.setScale(0, RoundingMode.CEILING).intValue(), 1);
        }

        BigDecimal yuan = in.multiply(nz(model.getInputPrice()))
            .add(out.multiply(nz(model.getOutputPrice())))
            .divide(MILLION, 6, RoundingMode.HALF_UP);
        return Math.max(yuan.multiply(CREDITS_PER_YUAN)
            .setScale(0, RoundingMode.CEILING).intValue(), 1);
    }

    /** 本条消息对应的供应商成本（元），与 {@link #credits} 同一套 token×价格口径 */
    public static BigDecimal costYuan(VhLlmModel model, int inputTokens, int outputTokens) {
        if (model == null) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(Math.max(inputTokens, 0)).multiply(nz(model.getInputPrice()))
            .add(BigDecimal.valueOf(Math.max(outputTokens, 0)).multiply(nz(model.getOutputPrice())))
            .divide(MILLION, 4, RoundingMode.HALF_UP);
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
