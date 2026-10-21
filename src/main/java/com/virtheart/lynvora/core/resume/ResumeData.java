package com.virtheart.lynvora.core.resume;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 简历内容契约：扁平、固定、可预测，模板按 key 直接绑定。
 *
 * <p>所有字符串缺失写空串，不写 null；数组元素是固定对象。AI 与人工编辑共用这一份结构，
 * 服务端在落库前统一清洗和校验（{@link ResumeDataSanitizer}）。
 */
@Data
public class ResumeData {

    public static final int SCHEMA_VERSION = 1;

    private int schemaVersion = SCHEMA_VERSION;
    private String photo = "";
    private String name = "";
    private String phone = "";
    private String email = "";
    private String city = "";
    private String jobStatus = "";
    private String graduationYear = "";
    private String targetRole = "";
    private String targetCity = "";
    private String expectedSalary = "";
    private String summary = "";
    private List<ResumeEducation> educations = new ArrayList<>();
    private List<ResumeExperience> experiences = new ArrayList<>();
    private List<ResumeProject> projects = new ArrayList<>();
    private List<ResumeSkill> skills = new ArrayList<>();
    private List<ResumeAward> awards = new ArrayList<>();
    private List<ResumeCertificate> certificates = new ArrayList<>();
}
