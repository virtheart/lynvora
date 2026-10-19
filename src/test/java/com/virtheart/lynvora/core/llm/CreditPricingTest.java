package com.virtheart.lynvora.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtheart.lynvora.entity.VhLlmModel;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 计费口径的单测。这段算术直接决定扣用户多少钱，改价格、改取整规则都必须先过这里。
 *
 * <p>两个分支：后台配了售出价就走售出价，没配就按供应商成本透传（1 元 = 100 Credits）。
 */
class CreditPricingTest {

    private static VhLlmModel model(BigDecimal inputPrice, BigDecimal outputPrice,
                                    BigDecimal creditInput, BigDecimal creditOutput) {
        VhLlmModel row = new VhLlmModel();
        row.setModelCode("test-model");
        row.setInputPrice(inputPrice);
        row.setOutputPrice(outputPrice);
        row.setCreditInput(creditInput);
        row.setCreditOutput(creditOutput);
        return row;
    }

    @Test
    @DisplayName("没有用量不计费")
    void noUsageCostsNothing() {
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"),
            new BigDecimal("400"), new BigDecimal("1600"));

        assertThat(CreditPricing.credits(row, 0, 0)).isZero();
        assertThat(CreditPricing.credits(null, 100, 100)).isZero();
    }

    @Test
    @DisplayName("配了售出价就按售出价算，与成本价无关")
    void sellPriceWins() {
        // 400 Credits / 1M 输入，1600 Credits / 1M 输出
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"),
            new BigDecimal("400"), new BigDecimal("1600"));

        assertThat(CreditPricing.credits(row, 1_000_000, 1_000_000)).isEqualTo(2000);
    }

    @Test
    @DisplayName("没配售出价时按成本透传：1M 输入 2 元 + 1M 输出 8 元 = 10 元 = 1000 Credits")
    void fallsBackToCostPrice() {
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"), null, null);

        assertThat(CreditPricing.credits(row, 1_000_000, 1_000_000)).isEqualTo(1000);
    }

    @Test
    @DisplayName("售出价只配了一半（另一个为 0/NULL）仍按成本透传")
    void halfConfiguredSellPriceFallsBack() {
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"),
            new BigDecimal("400"), null);

        assertThat(CreditPricing.credits(row, 1_000_000, 0)).isEqualTo(200);
    }

    @Test
    @DisplayName("有用量至少收 1 Credits，零头向上取整")
    void roundsUpAndChargesAtLeastOne() {
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"),
            new BigDecimal("400"), new BigDecimal("1600"));

        // 1 token 的输入：400/1M ≈ 0.0004 Credits → 向上取整到 1
        assertThat(CreditPricing.credits(row, 1, 0)).isEqualTo(1);
        // 2500 输入 + 500 输出：1 + 0.8 = 1.8 → 2
        assertThat(CreditPricing.credits(row, 2500, 500)).isEqualTo(2);
    }

    @Test
    @DisplayName("成本按元记，保留 4 位小数")
    void costIsRecordedInYuan() {
        VhLlmModel row = model(new BigDecimal("2"), new BigDecimal("8"), null, null);

        assertThat(CreditPricing.costYuan(row, 1_000_000, 1_000_000))
            .isEqualByComparingTo("10.0000");
        assertThat(CreditPricing.costYuan(row, 1785, 2))
            .isEqualByComparingTo("0.0036");
        assertThat(CreditPricing.costYuan(null, 100, 100)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("价格字段为 NULL 时按 0 处理，不抛 NPE")
    void nullPricesAreTreatedAsZero() {
        VhLlmModel row = model(null, null, null, null);

        assertThat(CreditPricing.credits(row, 1000, 1000)).isEqualTo(1);
        assertThat(CreditPricing.costYuan(row, 1000, 1000)).isEqualByComparingTo("0");
    }
}
