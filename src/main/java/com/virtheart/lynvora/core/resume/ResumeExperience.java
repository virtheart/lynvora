package com.virtheart.lynvora.core.resume;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 工作/实习经历。{@code highlights} 每条一个 bullet。 */
@Data
public class ResumeExperience {

    private String company = "";
    private String role = "";
    private String type = "";
    private String city = "";
    private String start = "";
    private String end = "";
    private List<String> highlights = new ArrayList<>();
}
