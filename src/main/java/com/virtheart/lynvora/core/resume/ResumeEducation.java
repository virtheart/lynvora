package com.virtheart.lynvora.core.resume;

import lombok.Data;

/** 教育经历。所有叶子值都是字符串，缺失用空串而不是 null。 */
@Data
public class ResumeEducation {

    private String school = "";
    private String major = "";
    private String degree = "";
    private String start = "";
    private String end = "";
    private String gpa = "";
    private String detail = "";
}
