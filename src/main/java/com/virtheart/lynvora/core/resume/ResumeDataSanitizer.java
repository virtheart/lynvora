package com.virtheart.lynvora.core.resume;

import com.virtheart.lynvora.core.exception.BizException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简历内容清洗与校验。用户手工保存与 AI 写入走同一套规则：
 * trim、空条目丢弃、枚举归一、长度与数量越界直接拒绝（不静默截断）。
 */
public final class ResumeDataSanitizer {

    public static final int MAX_JSON_BYTES = 256 * 1024;

    private static final Map<String, String> JOB_STATUS = Map.ofEntries(
        Map.entry("在校", "在校生"), Map.entry("在校生", "在校生"), Map.entry("在读", "在校生"),
        Map.entry("学生", "在校生"), Map.entry("应届生", "应届生"), Map.entry("应届", "应届生"),
        Map.entry("应届毕业生", "应届生"), Map.entry("在职", "在职"), Map.entry("离职", "待业"),
        Map.entry("待业", "待业"), Map.entry("求职中", "待业"));

    private static final Map<String, String> EXPERIENCE_TYPE = Map.ofEntries(
        Map.entry("全职", "全职"), Map.entry("实习", "实习"), Map.entry("兼职", "兼职"),
        Map.entry("校园", "校园"), Map.entry("校园经历", "校园"),
        Map.entry("internship", "实习"), Map.entry("intern", "实习"),
        Map.entry("full-time", "全职"), Map.entry("fulltime", "全职"));

    private static final Map<String, String> SKILL_LEVEL = Map.ofEntries(
        Map.entry("了解", "了解"), Map.entry("熟悉", "熟悉"), Map.entry("熟练", "熟练"),
        Map.entry("精通", "精通"), Map.entry("1", "了解"), Map.entry("2", "了解"),
        Map.entry("3", "熟悉"), Map.entry("4", "熟练"), Map.entry("5", "精通"));

    private static final Pattern MONTH = Pattern.compile("^(\\d{4})[-/.年](\\d{1,2})月?$");
    private static final Pattern YEAR = Pattern.compile("^\\d{4}$");
    private static final Pattern COLORS = Pattern.compile("^#[0-9A-Fa-f]{6}$");
    private static final Set<String> PRESENT = Set.of("至今", "现在", "今", "present", "now");

    private ResumeDataSanitizer() {
    }

    public static ResumeData empty() {
        return new ResumeData();
    }

    /** 新简历的默认展示设置：按模板章节顺序，全部显示。 */
    public static ResumePresentation defaultPresentation(ResumeTemplateConfig config) {
        ResumePresentation presentation = new ResumePresentation();
        for (ResumeTemplateConfig.Section section : config.getSections()) {
            if (!ResumeSections.KEYS.contains(section.getKey())) {
                continue;
            }
            ResumePresentation.Section item = new ResumePresentation.Section();
            item.setKey(section.getKey());
            item.setVisible(section.isVisible());
            presentation.getSections().add(item);
        }
        return sanitizePresentation(presentation);
    }

    public static ResumeData sanitize(ResumeData raw) {
        if (raw == null) {
            throw invalid("内容不能为空");
        }
        if (raw.getSchemaVersion() != ResumeData.SCHEMA_VERSION) {
            throw invalid("schemaVersion 必须是 " + ResumeData.SCHEMA_VERSION);
        }
        ResumeData data = new ResumeData();
        data.setPhoto(fileId(raw.getPhoto(), "photo"));
        data.setName(text(raw.getName(), 40, "name"));
        data.setPhone(text(raw.getPhone(), 32, "phone"));
        data.setEmail(text(raw.getEmail(), 128, "email"));
        data.setCity(text(raw.getCity(), 32, "city"));
        data.setJobStatus(enumValue(raw.getJobStatus(), JOB_STATUS, "jobStatus"));
        data.setGraduationYear(graduationYear(raw.getGraduationYear()));
        data.setTargetRole(text(raw.getTargetRole(), 80, "targetRole"));
        data.setTargetCity(text(raw.getTargetCity(), 32, "targetCity"));
        data.setExpectedSalary(text(raw.getExpectedSalary(), 32, "expectedSalary"));
        data.setSummary(text(raw.getSummary(), 1000, "summary"));
        data.setEducations(educations(raw.getEducations()));
        data.setExperiences(experiences(raw.getExperiences()));
        data.setProjects(projects(raw.getProjects()));
        data.setSkills(skills(raw.getSkills()));
        data.setAwards(awards(raw.getAwards()));
        data.setCertificates(certificates(raw.getCertificates()));
        return data;
    }

    public static ResumePresentation sanitizePresentation(ResumePresentation raw) {
        if (raw == null || raw.getSections() == null || raw.getSections().isEmpty()) {
            throw invalid("presentation.sections 不能为空");
        }
        List<ResumePresentation.Section> sections = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < raw.getSections().size(); i++) {
            ResumePresentation.Section source = raw.getSections().get(i);
            if (source == null) {
                throw invalid("presentation.sections[" + i + "] 不能为空");
            }
            String key = source.getKey() == null ? "" : source.getKey().trim();
            if (!ResumeSections.KEYS.contains(key)) {
                throw invalid("presentation.sections[" + i + "].key 不是支持的章节：" + key);
            }
            if (!seen.add(key)) {
                throw invalid("presentation.sections 里的章节重复：" + key);
            }
            ResumePresentation.Section section = new ResumePresentation.Section();
            section.setKey(key);
            section.setVisible(source.isVisible());
            sections.add(section);
        }
        if (seen.size() != ResumeSections.KEYS.size()) {
            throw invalid("presentation.sections 必须包含全部 8 个章节");
        }
        ResumePresentation presentation = new ResumePresentation();
        presentation.setSections(sections);
        return presentation;
    }

    private static List<ResumeEducation> educations(List<ResumeEducation> source) {
        List<ResumeEducation> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 6, "educations");
        for (int i = 0; i < source.size(); i++) {
            ResumeEducation item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "educations[" + i + "]";
            ResumeEducation row = new ResumeEducation();
            row.setSchool(text(item.getSchool(), 80, path + ".school"));
            row.setMajor(text(item.getMajor(), 80, path + ".major"));
            row.setDegree(text(item.getDegree(), 32, path + ".degree"));
            row.setStart(date(item.getStart(), path + ".start"));
            row.setEnd(date(item.getEnd(), path + ".end"));
            row.setGpa(text(item.getGpa(), 32, path + ".gpa"));
            row.setDetail(text(item.getDetail(), 500, path + ".detail"));
            if (blank(row.getSchool(), row.getMajor(), row.getDegree(), row.getStart(), row.getEnd(),
                row.getGpa(), row.getDetail())) {
                continue;
            }
            list.add(row);
        }
        return list;
    }

    private static List<ResumeExperience> experiences(List<ResumeExperience> source) {
        List<ResumeExperience> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 12, "experiences");
        for (int i = 0; i < source.size(); i++) {
            ResumeExperience item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "experiences[" + i + "]";
            ResumeExperience row = new ResumeExperience();
            row.setCompany(text(item.getCompany(), 100, path + ".company"));
            row.setRole(text(item.getRole(), 80, path + ".role"));
            row.setType(enumValue(item.getType(), EXPERIENCE_TYPE, path + ".type"));
            row.setCity(text(item.getCity(), 32, path + ".city"));
            row.setStart(date(item.getStart(), path + ".start"));
            row.setEnd(date(item.getEnd(), path + ".end"));
            row.setHighlights(highlights(item.getHighlights(), path + ".highlights"));
            if (blank(row.getCompany(), row.getRole(), row.getType(), row.getCity(), row.getStart(), row.getEnd())
                && row.getHighlights().isEmpty()) {
                continue;
            }
            list.add(row);
        }
        return list;
    }

    private static List<ResumeProject> projects(List<ResumeProject> source) {
        List<ResumeProject> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 8, "projects");
        for (int i = 0; i < source.size(); i++) {
            ResumeProject item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "projects[" + i + "]";
            ResumeProject row = new ResumeProject();
            row.setName(text(item.getName(), 100, path + ".name"));
            row.setRole(text(item.getRole(), 80, path + ".role"));
            row.setStart(date(item.getStart(), path + ".start"));
            row.setEnd(date(item.getEnd(), path + ".end"));
            row.setHighlights(highlights(item.getHighlights(), path + ".highlights"));
            if (blank(row.getName(), row.getRole(), row.getStart(), row.getEnd()) && row.getHighlights().isEmpty()) {
                continue;
            }
            list.add(row);
        }
        return list;
    }

    private static List<ResumeSkill> skills(List<ResumeSkill> source) {
        List<ResumeSkill> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 30, "skills");
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < source.size(); i++) {
            ResumeSkill item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "skills[" + i + "]";
            String name = text(item.getName(), 40, path + ".name");
            if (name.isEmpty()) {
                continue;
            }
            if (!seen.add(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            ResumeSkill row = new ResumeSkill();
            row.setName(name);
            row.setLevel(enumValue(item.getLevel(), SKILL_LEVEL, path + ".level"));
            list.add(row);
        }
        return list;
    }

    private static List<ResumeAward> awards(List<ResumeAward> source) {
        List<ResumeAward> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 10, "awards");
        for (int i = 0; i < source.size(); i++) {
            ResumeAward item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "awards[" + i + "]";
            ResumeAward row = new ResumeAward();
            row.setName(text(item.getName(), 100, path + ".name"));
            row.setDate(date(item.getDate(), path + ".date"));
            row.setDetail(text(item.getDetail(), 300, path + ".detail"));
            if (blank(row.getName(), row.getDate(), row.getDetail())) {
                continue;
            }
            list.add(row);
        }
        return list;
    }

    private static List<ResumeCertificate> certificates(List<ResumeCertificate> source) {
        List<ResumeCertificate> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        checkSize(source, 10, "certificates");
        for (int i = 0; i < source.size(); i++) {
            ResumeCertificate item = source.get(i);
            if (item == null) {
                continue;
            }
            String path = "certificates[" + i + "]";
            ResumeCertificate row = new ResumeCertificate();
            row.setName(text(item.getName(), 100, path + ".name"));
            row.setDate(date(item.getDate(), path + ".date"));
            row.setDetail(text(item.getDetail(), 300, path + ".detail"));
            if (blank(row.getName(), row.getDate(), row.getDetail())) {
                continue;
            }
            list.add(row);
        }
        return list;
    }

    private static List<String> highlights(List<String> source, String path) {
        List<String> list = new ArrayList<>();
        if (source == null) {
            return list;
        }
        if (source.size() > 6) {
            throw invalid(path + " 最多 6 条");
        }
        for (int i = 0; i < source.size(); i++) {
            String value = text(source.get(i), 300, path + "[" + i + "]");
            if (!value.isEmpty()) {
                list.add(value);
            }
        }
        return list;
    }

    private static void checkSize(List<?> source, int limit, String path) {
        if (source.size() > limit) {
            throw invalid(path + " 最多 " + limit + " 条");
        }
    }

    private static String text(String value, int limit, String path) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.codePointCount(0, trimmed.length()) > limit) {
            throw invalid(path + " 最多 " + limit + " 个字符");
        }
        return trimmed;
    }

    private static String enumValue(String value, Map<String, String> allowed, String path) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String normalized = allowed.get(trimmed.toLowerCase(Locale.ROOT));
        if (normalized == null) {
            throw invalid(path + " 取值不支持：" + trimmed);
        }
        return normalized;
    }

    private static String date(String value, String path) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (PRESENT.contains(trimmed.toLowerCase(Locale.ROOT))) {
            return "至今";
        }
        Matcher month = MONTH.matcher(trimmed);
        if (month.matches()) {
            int m = Integer.parseInt(month.group(2));
            if (m < 1 || m > 12) {
                throw invalid(path + " 月份不合法：" + trimmed);
            }
            return month.group(1) + "-" + String.format("%02d", m);
        }
        if (YEAR.matcher(trimmed).matches()) {
            return trimmed;
        }
        throw invalid(path + " 日期格式应为 YYYY-MM、YYYY、至今或空：" + trimmed);
    }

    private static String graduationYear(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (!YEAR.matcher(trimmed).matches()) {
            throw invalid("graduationYear 应为 4 位年份或空");
        }
        return trimmed;
    }

    private static String fileId(String value, String path) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (!trimmed.matches("\\d{1,19}")) {
            throw invalid(path + " 必须是已上传文件的 ID");
        }
        return trimmed;
    }

    private static boolean blank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return false;
            }
        }
        return true;
    }

    public static BizException invalid(String message) {
        return new BizException(400, "简历数据不合法：" + message);
    }

    public static String requireColor(String value, String path) {
        String color = value == null ? "" : value.trim();
        if (!COLORS.matcher(color).matches()) {
            throw invalid(path + " 必须是 #RRGGBB");
        }
        return color.toUpperCase(Locale.ROOT);
    }
}
