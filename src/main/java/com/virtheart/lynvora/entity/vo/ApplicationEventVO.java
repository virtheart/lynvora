package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhApplicationEvent;
import java.time.LocalDate;

/** 投递事件出参。{@code at} 只到日：这条时间线不需要时分秒 */
public record ApplicationEventVO(String stage, String step, LocalDate at, String note) {

    public static ApplicationEventVO of(VhApplicationEvent event) {
        return new ApplicationEventVO(event.getStage(), event.getStep(), event.getHappenedOn(), event.getNote());
    }
}
