package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhCompany;

/** 岗位表单的下拉项：只给启用中的主体，字段精简到够用 */
public record CompanyOptionVO(Long id, String name, String fullName) {

    public static CompanyOptionVO of(VhCompany company) {
        return new CompanyOptionVO(company.getId(), company.getName(), company.getFullName());
    }
}
