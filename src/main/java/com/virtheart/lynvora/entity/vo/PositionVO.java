package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhPosition;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

/**
 * 岗位出参，对应前端 PositionRow。
 *
 * <p>{@code deadline} 出参只给到日：库里的 datetime 只是为了排序，界面上没有时分秒这层信息。
 * 公司名是关联查出来的副本，不是岗位自己的列。
 */
public record PositionVO(Long id, Long companyId, String title, Integer batchYear, String batchSeason,
                         String educationFloor, String ageRequirement, String experienceRequirement,
                         String requirements, LocalDate deadline, String sourceUrl, String applyUrl,
                         Integer status, Date createTime, Date updateTime, String company,
                         String companyFullName) {

    public static PositionVO of(VhPosition position, VhCompany company) {
        return new PositionVO(position.getId(), position.getCompanyId(), position.getTitle(),
            position.getBatchYear(), position.getBatchSeason(), position.getEducationFloor(),
            position.getAgeRequirement(), position.getExperienceRequirement(), position.getRequirements(),
            toLocalDate(position.getDeadline()), position.getSourceUrl(), position.getApplyUrl(),
            position.getStatus(), position.getCreateTime(), position.getUpdateTime(),
            company == null ? null : company.getName(),
            company == null ? null : company.getFullName());
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }
}
