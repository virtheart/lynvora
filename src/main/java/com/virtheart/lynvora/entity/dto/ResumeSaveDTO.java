package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;

/** 保存草稿。{@code revision} 是乐观锁，不一致返回 409，不静默覆盖另一页的修改。 */
public record ResumeSaveDTO(
    @NotNull(message = "data 不能为空") Object data,
    @NotNull(message = "presentation 不能为空") Object presentation,
    @NotNull(message = "revision 不能为空") Integer revision) {
}
