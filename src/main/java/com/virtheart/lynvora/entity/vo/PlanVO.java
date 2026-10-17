package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhPlan;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/**
 * 套餐出参。
 *
 * <p>{@code features} 在库里是"一行一条"的文本，出参拆成数组——展示层不该再关心分隔符。
 */
public record PlanVO(Long id, String code, String name, BigDecimal price, Integer periodMonths,
                     String description, List<String> features, Integer status) {

    public static PlanVO of(VhPlan plan) {
        List<String> features = plan.getFeatures() == null || plan.getFeatures().isBlank()
            ? List.of()
            : Arrays.stream(plan.getFeatures().split("\n")).map(String::trim).filter(line -> !line.isEmpty()).toList();
        return new PlanVO(plan.getId(), plan.getCode(), plan.getName(), plan.getPrice(), plan.getPeriodMonths(),
            plan.getDescription(), features, plan.getStatus());
    }
}
