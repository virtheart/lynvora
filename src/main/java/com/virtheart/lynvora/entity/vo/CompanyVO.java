package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhCompany;
import java.util.Date;

/**
 * 招录主体出参，对应前端 CompanyRow。
 *
 * @param positionCount 在招岗位数（上架岗位），列表按当页公司批量回填，详情为 null
 */
public record CompanyVO(Long id, String name, String fullName, String industryCode, String industry,
                        String ownership, String about, Integer status, Date createTime, Date updateTime,
                        Long positionCount) {

    /**
     * @param industryCode 库里的编码
     * @param industry     按编码从字典解析出的名称，只用于展示；字典里查不到时为 null
     */
    public static CompanyVO of(VhCompany company, Long positionCount, String industry) {
        return new CompanyVO(company.getId(), company.getName(), company.getFullName(), company.getIndustryCode(),
            industry, company.getOwnership(), company.getAbout(), company.getStatus(), company.getCreateTime(),
            company.getUpdateTime(), positionCount);
    }
}
