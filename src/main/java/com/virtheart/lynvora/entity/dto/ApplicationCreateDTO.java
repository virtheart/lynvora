package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;

/** 从岗位库记一条投递；公司、职位、城市由服务端按岗位快照下来 */
public record ApplicationCreateDTO(@NotNull(message = "不能为空") Long positionId) {
}
