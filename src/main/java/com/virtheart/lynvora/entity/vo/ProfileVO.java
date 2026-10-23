package com.virtheart.lynvora.entity.vo;

import java.util.List;
import java.util.Map;

/**
 * 个人信息出参。
 *
 * @param completeness 完整度百分比，按五个关键段算
 * @param missing      还缺哪些段（用于对话里提示补全）
 */
public record ProfileVO(String realName, String phone, String email, String wechatId, String qq,
                        String cityCode, String jobStatus, Integer graduationYear, String targetRole,
                        String targetCity, String expectedSalary, String summary,
                        List<Map<String, Object>> educations,
                        List<Map<String, Object>> experiences,
                        List<Map<String, Object>> skills,
                        List<Map<String, Object>> awards,
                        List<Map<String, Object>> certificates,
                        int completeness, List<String> missing) {
}
