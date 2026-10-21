package com.virtheart.lynvora.core.resume;

import lombok.Data;

/** 技能。{@code level} 取值：了解 / 熟悉 / 熟练 / 精通，可为空。 */
@Data
public class ResumeSkill {

    private String name = "";
    private String level = "";
}
