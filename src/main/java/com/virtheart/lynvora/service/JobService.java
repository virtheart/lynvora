package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.JobQuery;
import com.virtheart.lynvora.entity.vo.JobDetailVO;
import com.virtheart.lynvora.entity.vo.JobListVO;

/**
 * 前台岗位库。与后台的 VhPositionService 分开：后台是 CRUD，前台是「按权益裁剪过的读」。
 */
public interface JobService {

    /**
     * 岗位列表。非会员只下发最新 {@code FREE_PREVIEW_LIMIT} 条，其余条数用 {@code locked} 报给前端。
     */
    JobListVO list(JobQuery query, boolean member);

    /**
     * 岗位详情。非会员看免费集之外的岗位会被 403 挡住；公告/投递链接只发给会员。
     */
    JobDetailVO detail(Long id, boolean member);
}
