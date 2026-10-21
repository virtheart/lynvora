package com.virtheart.lynvora.core.resume;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 项目经历。 */
@Data
public class ResumeProject {

    private String name = "";
    private String role = "";
    private String start = "";
    private String end = "";
    private List<String> highlights = new ArrayList<>();
}
