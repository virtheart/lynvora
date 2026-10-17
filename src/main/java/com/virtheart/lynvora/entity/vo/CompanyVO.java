package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhCompany;
import java.util.Date;

/**
 * 招录主体出参，对应前端 CompanyRow。
 *
 * @param positionCount 在招岗位数（上架岗位），列表按当页公司批量回填，详情为 null
 */
public record CompanyVO(Long id, String name, String fullName, String industry, String ownership, String about,
                        Integer status, Date createTime, Date updateTime, Long positionCount) {

    public static CompanyVO of(VhCompany company, Long positionCount) {
        return new CompanyVO(company.getId(), company.getName(), company.getFullName(), company.getIndustry(),
            company.getOwnership(), company.getAbout(), company.getStatus(), company.getCreateTime(),
            company.getUpdateTime(), positionCount);
    }
}
