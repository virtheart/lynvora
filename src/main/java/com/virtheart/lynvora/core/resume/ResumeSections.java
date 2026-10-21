package com.virtheart.lynvora.core.resume;

import java.util.List;

/** 简历的固定章节 key 与默认标题。顺序即模板默认渲染顺序。 */
public final class ResumeSections {

    public static final String INTENT = "intent";
    public static final String SUMMARY = "summary";
    public static final String EDUCATIONS = "educations";
    public static final String EXPERIENCES = "experiences";
    public static final String PROJECTS = "projects";
    public static final String SKILLS = "skills";
    public static final String AWARDS = "awards";
    public static final String CERTIFICATES = "certificates";

    public static final List<String> KEYS = List.of(
        INTENT, SUMMARY, EDUCATIONS, EXPERIENCES, PROJECTS, SKILLS, AWARDS, CERTIFICATES);

    private ResumeSections() {
    }

    public static String label(String key) {
        return switch (key) {
            case INTENT -> "求职意向";
            case SUMMARY -> "个人简介";
            case EDUCATIONS -> "教育背景";
            case EXPERIENCES -> "工作/实习经历";
            case PROJECTS -> "项目经历";
            case SKILLS -> "专业技能";
            case AWARDS -> "荣誉奖项";
            case CERTIFICATES -> "证书";
            default -> key;
        };
    }

    public static boolean isListSection(String key) {
        return EDUCATIONS.equals(key) || EXPERIENCES.equals(key) || PROJECTS.equals(key)
            || SKILLS.equals(key) || AWARDS.equals(key) || CERTIFICATES.equals(key);
    }
}
