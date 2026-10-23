package com.virtheart.lynvora.entity.dto;

import java.util.List;
import java.util.Map;

/**
 * 个人信息更新入参。字段全可选：前端只提交改动的部分，null 表示「不动这一项」。
 *
 * <p>education/experience/skill/award/certificate 各段是整段覆盖语义——列表编辑在前端完成，
 * 服务端不猜「这条是新增还是修改」。
 */
public record ProfileUpdateDTO(String realName, String phone, String email, String wechatId,
                               String qq, String cityCode,
                               String jobStatus, Integer graduationYear, String targetRole,
                               String targetCity, String expectedSalary, String summary,
                               List<Map<String, Object>> educations,
                               List<Map<String, Object>> experiences,
                               List<Map<String, Object>> skills,
                               List<Map<String, Object>> awards,
                               List<Map<String, Object>> certificates) {
}
