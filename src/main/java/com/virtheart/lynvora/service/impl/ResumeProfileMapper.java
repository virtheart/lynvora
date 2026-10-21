package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.resume.ResumeData;
import com.virtheart.lynvora.core.resume.ResumeEducation;
import com.virtheart.lynvora.core.resume.ResumeExperience;
import com.virtheart.lynvora.core.resume.ResumeSections;
import com.virtheart.lynvora.core.resume.ResumeSkill;
import com.virtheart.lynvora.entity.VhRegion;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.mapper.VhRegionMapper;
import com.virtheart.lynvora.service.UserProfileService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 个人信息 → 简历内容。只在新建时勾选填充、编辑器主动导入时执行，不建立持续同步；
 * 导入是替换选中章节，不是合并。
 */
@Component
@RequiredArgsConstructor
public class ResumeProfileMapper {

    private final UserProfileService profileService;
    private final VhRegionMapper regionMapper;

    /** 新建时「从个人信息填充」：基本信息 + 全部可映射章节。 */
    public void applyAll(Long userId, ResumeData data) {
        ProfileVO profile = profileService.get(userId);
        data.setName(value(profile.realName()));
        data.setPhone(value(profile.phone()));
        data.setEmail(value(profile.email()));
        data.setCity(cityName(profile.cityCode()));
        applyIntent(profile, data);
        if (!value(profile.summary()).isEmpty()) {
            data.setSummary(profile.summary().trim());
        }
        List<ResumeEducation> educations = educations(profile.educations());
        if (!educations.isEmpty()) {
            data.setEducations(educations);
        }
        List<ResumeExperience> experiences = experiences(profile.experiences());
        if (!experiences.isEmpty()) {
            data.setExperiences(experiences);
        }
        List<ResumeSkill> skills = skills(profile.skills());
        if (!skills.isEmpty()) {
            data.setSkills(skills);
        }
    }

    /** 编辑器导入：只动选中的章节，返回实际写入的章节名用于版本摘要。 */
    public List<String> apply(Long userId, ResumeData data, List<String> sections) {
        ProfileVO profile = profileService.get(userId);
        List<String> applied = new ArrayList<>();
        for (String raw : sections) {
            String section = raw == null ? "" : raw.trim();
            switch (section) {
                case ResumeSections.INTENT -> {
                    if (applyIntent(profile, data)) {
                        applied.add("求职意向");
                    }
                }
                case ResumeSections.SUMMARY -> {
                    String summary = value(profile.summary());
                    if (!summary.isEmpty()) {
                        data.setSummary(summary);
                        applied.add("个人简介");
                    }
                }
                case ResumeSections.EDUCATIONS -> {
                    List<ResumeEducation> rows = educations(profile.educations());
                    if (!rows.isEmpty()) {
                        data.setEducations(rows);
                        applied.add("教育背景");
                    }
                }
                case ResumeSections.EXPERIENCES -> {
                    List<ResumeExperience> rows = experiences(profile.experiences());
                    if (!rows.isEmpty()) {
                        data.setExperiences(rows);
                        applied.add("工作/实习经历");
                    }
                }
                case ResumeSections.SKILLS -> {
                    List<ResumeSkill> rows = skills(profile.skills());
                    if (!rows.isEmpty()) {
                        data.setSkills(rows);
                        applied.add("专业技能");
                    }
                }
                default -> throw new BizException("不支持导入的章节：" + section);
            }
        }
        return applied;
    }

    private boolean applyIntent(ProfileVO profile, ResumeData data) {
        boolean touched = false;
        if (!value(profile.targetRole()).isEmpty()) {
            data.setTargetRole(profile.targetRole().trim());
            touched = true;
        }
        if (!value(profile.targetCity()).isEmpty()) {
            data.setTargetCity(profile.targetCity().trim());
            touched = true;
        }
        if (!value(profile.expectedSalary()).isEmpty()) {
            data.setExpectedSalary(profile.expectedSalary().trim());
            touched = true;
        }
        if (!value(profile.jobStatus()).isEmpty()) {
            data.setJobStatus(profile.jobStatus().trim());
            touched = true;
        }
        if (profile.graduationYear() != null) {
            data.setGraduationYear(String.valueOf(profile.graduationYear()));
            touched = true;
        }
        return touched;
    }

    private List<ResumeEducation> educations(List<Map<String, Object>> source) {
        List<ResumeEducation> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            ResumeEducation row = new ResumeEducation();
            row.setSchool(text(item, "school"));
            row.setMajor(text(item, "major"));
            row.setDegree(text(item, "degree"));
            row.setStart(text(item, "startYear"));
            row.setEnd(text(item, "endYear"));
            rows.add(row);
        }
        return rows;
    }

    private List<ResumeExperience> experiences(List<Map<String, Object>> source) {
        List<ResumeExperience> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            ResumeExperience row = new ResumeExperience();
            row.setCompany(text(item, "company"));
            row.setRole(text(item, "title"));
            row.setType(experienceType(text(item, "type")));
            row.setStart(text(item, "startDate"));
            row.setEnd(text(item, "endDate"));
            row.setHighlights(splitHighlights(text(item, "description")));
            rows.add(row);
        }
        return rows;
    }

    private List<ResumeSkill> skills(List<Map<String, Object>> source) {
        List<ResumeSkill> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            String name = text(item, "name");
            if (name.isEmpty()) {
                continue;
            }
            ResumeSkill row = new ResumeSkill();
            row.setName(name);
            row.setLevel(skillLevel(item.get("level")));
            rows.add(row);
        }
        return rows;
    }

    private String cityName(String adcode) {
        if (adcode == null || adcode.isBlank()) {
            return "";
        }
        VhRegion region = regionMapper.selectOne(Wrappers.<VhRegion>lambdaQuery()
            .eq(VhRegion::getAdcode, adcode.trim())
            .last("LIMIT 1"));
        return region == null ? "" : region.getName();
    }

    private static String experienceType(String type) {
        return switch (type) {
            case "全职", "实习", "兼职", "校园" -> type;
            case "项目" -> "";
            default -> "";
        };
    }

    private static String skillLevel(Object level) {
        if (!(level instanceof Number number)) {
            return "";
        }
        int value = number.intValue();
        return switch (value) {
            case 1, 2 -> "了解";
            case 3 -> "熟悉";
            case 4 -> "熟练";
            case 5 -> "精通";
            default -> "";
        };
    }

    private static List<String> splitHighlights(String description) {
        List<String> rows = new ArrayList<>();
        if (description.isEmpty()) {
            return rows;
        }
        for (String line : description.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                rows.add(trimmed);
            }
        }
        return rows;
    }

    private static String text(Map<String, Object> item, String key) {
        Object value = item.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }
}
