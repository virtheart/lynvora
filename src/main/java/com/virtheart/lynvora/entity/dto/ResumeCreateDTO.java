package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 新建简历。{@code baseResumeId} 复制现有草稿；{@code fillFromProfile} 从个人信息填充；
 * 两者都空即空白简历。带 {@code positionId}/{@code applicationId} 时记录目标岗位并绑定投递。
 */
public record ResumeCreateDTO(
    @Size(max = 80, message = "最长 80 个字符") String title,
    @NotNull(message = "请选择模板") Long templateId,
    Long baseResumeId,
    Boolean fillFromProfile,
    Long positionId,
    Long applicationId) {
}
