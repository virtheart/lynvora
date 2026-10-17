package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.dto.JobRow;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;

/**
 * 岗位详情。
 *
 * <p>{@code sourceUrl} / {@code applyUrl} 是会员权益字段：非会员拿到的是 null，
 * 不是"公告没写"——界面靠这两个值为空 + 本地会员态区分门控与缺数据。
 *
 * @param related 同公司其它在招，最多 5 条：给详情页一条不依赖返回按钮的去路
 */
public record JobDetailVO(Long id, Long companyId, String company, String companyFullName,
                          String industryCode, String industry, String ownership,
                          String cityCode, String city, String title,
                          Integer batchYear, String batchSeason, String educationFloor,
                          String ageRequirement, String experienceRequirement, String requirements,
                          LocalDate deadline, Date createTime, Date updateTime,
                          String sourceUrl, String applyUrl, String companyAbout,
                          List<JobCardVO> related) {

    public static JobDetailVO of(JobRow row, String industry, String city, boolean withLinks,
                                 List<JobCardVO> related) {
        return new JobDetailVO(row.getId(), row.getCompanyId(), row.getCompany(), row.getCompanyFullName(),
            row.getIndustryCode(), industry, row.getOwnership(), row.getCityCode(), city, row.getTitle(),
            row.getBatchYear(), row.getBatchSeason(), row.getEducationFloor(),
            row.getAgeRequirement(), row.getExperienceRequirement(), row.getRequirements(),
            JobCardVO.toLocalDate(row.getDeadline()), row.getCreateTime(), row.getUpdateTime(),
            withLinks ? row.getSourceUrl() : null, withLinks ? row.getApplyUrl() : null,
            row.getCompanyAbout(), related);
    }
}
