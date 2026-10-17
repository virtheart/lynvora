package com.virtheart.lynvora.entity.dto;

import java.util.List;

/**
 * 岗位库查询条件。
 *
 * <p>每个维度都是多选、维度内取并集、维度之间取交集；空列表/空串等于不限。
 * 行业传的是字典编码：传门类（如 C）时服务层会展开成它下面全部大类。
 *
 * @param hideClosed 只看还能投的（截止时间为空或未过期）
 */
public record JobQuery(String keyword, List<String> industry, List<String> city, List<String> education,
                       List<String> ownership, Integer batchYear, String batchSeason, String sort,
                       boolean hideClosed, long pageNum, long pageSize) {
}
