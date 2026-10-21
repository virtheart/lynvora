package com.virtheart.lynvora.core.resume;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 一份简历的展示设置：8 个章节的显示与顺序。标题来自模板，不在这里覆盖。 */
@Data
public class ResumePresentation {

    private List<Section> sections = new ArrayList<>();

    @Data
    public static class Section {

        private String key = "";
        private boolean visible = true;
    }
}
