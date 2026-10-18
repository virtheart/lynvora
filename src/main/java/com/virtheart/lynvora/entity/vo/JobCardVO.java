package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.dto.JobRow;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

/**
 * 岗位列表项。
 *
 * <p>列表只带卡片要用的字段：公告原文、岗位要求这类长文本进不了列表，翻一页就白搬几十 KB。
 * {@code sourceUrl}/{@code applyUrl} 是两个短字段但属于会员权益：由服务端按会员身份裁剪，
 * 非会员拿到 null——列表卡片和详情页共用同一套「会员可见链接」的展示逻辑。
 *
 * @param industry 按 industryCode 解析出的行业名，字典查不到时为 null
 * @param city     按 cityCode 解析出的城市名，未填或查不到时为 null
 * @param deadline 只给到日：库里存 23:59:59 只是为了排序，界面上没有时分秒这层信息
 */
public record JobCardVO(Long id, Long companyId, String company, String companyFullName,
                        String industryCode, String industry, String ownership,
                        String cityCode, String city, String title,
                        Integer batchYear, String batchSeason, String educationFloor,
                        LocalDate deadline, Date createTime, Date updateTime,
                        String sourceUrl, String applyUrl) {

    public static JobCardVO of(JobRow row, String industry, String city, boolean withLinks) {
        return new JobCardVO(row.getId(), row.getCompanyId(), row.getCompany(), row.getCompanyFullName(),
            row.getIndustryCode(), industry, row.getOwnership(), row.getCityCode(), city, row.getTitle(),
            row.getBatchYear(), row.getBatchSeason(), row.getEducationFloor(),
            toLocalDate(row.getDeadline()), row.getCreateTime(), row.getUpdateTime(),
            withLinks ? row.getSourceUrl() : null, withLinks ? row.getApplyUrl() : null);
    }

    static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }
}
