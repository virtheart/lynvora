package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.resume.ResumeAward;
import com.virtheart.lynvora.core.resume.ResumeCertificate;
import com.virtheart.lynvora.core.resume.ResumeData;
import com.virtheart.lynvora.core.resume.ResumeEducation;
import com.virtheart.lynvora.core.resume.ResumeExperience;
import com.virtheart.lynvora.core.resume.ResumeProject;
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

    /** 个人信息的经历类型：标成「项目」的进简历的项目经历段，其余进工作/实习段 */
    private static final String PROJECT_TYPE = "项目";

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
        List<ResumeProject> projects = projects(profile.experiences());
        if (!projects.isEmpty()) {
            data.setProjects(projects);
        }
        List<ResumeSkill> skills = skills(profile.skills());
        if (!skills.isEmpty()) {
            data.setSkills(skills);
        }
        List<ResumeAward> awards = awards(profile.awards());
        if (!awards.isEmpty()) {
            data.setAwards(awards);
        }
        List<ResumeCertificate> certificates = certificates(profile.certificates());
        if (!certificates.isEmpty()) {
            data.setCertificates(certificates);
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
                case ResumeSections.PROJECTS -> {
                    List<ResumeProject> rows = projects(profile.experiences());
                    if (!rows.isEmpty()) {
                        data.setProjects(rows);
                        applied.add("项目经历");
                    }
                }
                case ResumeSections.SKILLS -> {
                    List<ResumeSkill> rows = skills(profile.skills());
                    if (!rows.isEmpty()) {
                        data.setSkills(rows);
                        applied.add("专业技能");
                    }
                }
                case ResumeSections.AWARDS -> {
                    List<ResumeAward> rows = awards(profile.awards());
                    if (!rows.isEmpty()) {
                        data.setAwards(rows);
                        applied.add("荣誉奖项");
                    }
                }
                case ResumeSections.CERTIFICATES -> {
                    List<ResumeCertificate> rows = certificates(profile.certificates());
                    if (!rows.isEmpty()) {
                        data.setCertificates(rows);
                        applied.add("证书");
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

    /** 工作/实习经历：个人信息的经历段里类型不是「项目」的那些 */
    private List<ResumeExperience> experiences(List<Map<String, Object>> source) {
        List<ResumeExperience> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            if (PROJECT_TYPE.equals(text(item, "type"))) {
                continue;
            }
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

    /**
     * 项目经历：个人信息的经历段里类型是「项目」的那些。
     *
     * <p>简历把工作/实习与项目分成两段，个人信息只有一张经历表——
     * 不按类型拆开，导入后项目会掉进工作/实习段且没有类型标记。
     */
    private List<ResumeProject> projects(List<Map<String, Object>> source) {
        List<ResumeProject> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            if (!PROJECT_TYPE.equals(text(item, "type"))) {
                continue;
            }
            ResumeProject row = new ResumeProject();
            row.setName(text(item, "company"));
            row.setRole(text(item, "title"));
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

    private List<ResumeAward> awards(List<Map<String, Object>> source) {
        List<ResumeAward> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            String name = text(item, "name");
            if (name.isEmpty()) {
                continue;
            }
            ResumeAward row = new ResumeAward();
            row.setName(name);
            row.setDate(text(item, "date"));
            row.setDetail(text(item, "detail"));
            rows.add(row);
        }
        return rows;
    }

    private List<ResumeCertificate> certificates(List<Map<String, Object>> source) {
        List<ResumeCertificate> rows = new ArrayList<>();
        if (source == null) {
            return rows;
        }
        for (Map<String, Object> item : source) {
            String name = text(item, "name");
            if (name.isEmpty()) {
                continue;
            }
            ResumeCertificate row = new ResumeCertificate();
            row.setName(name);
            row.setDate(text(item, "date"));
            row.setDetail(text(item, "detail"));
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
