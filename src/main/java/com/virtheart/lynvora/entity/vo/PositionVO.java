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
public record PositionVO(Long id, Long companyId, String cityCode, String city, String title,
                         Integer batchYear, String batchSeason, String educationFloor, String ageRequirement,
                         String experienceRequirement, String requirements, LocalDate deadline,
                         String sourceUrl, String applyUrl, Integer status, Date createTime, Date updateTime,
                         String company, String companyFullName) {

    /**
     * @param cityCode 库里的城市编码，指向 vh_region.adcode
     * @param city     按编码解析出的城市名，只用于展示；未填或查不到时为 null
     */
    public static PositionVO of(VhPosition position, VhCompany company, String city) {
        return new PositionVO(position.getId(), position.getCompanyId(), position.getCityCode(), city,
            position.getTitle(), position.getBatchYear(), position.getBatchSeason(), position.getEducationFloor(),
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
