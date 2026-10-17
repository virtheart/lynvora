package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.dto.CompanyDTO;
import com.virtheart.lynvora.entity.vo.CompanyOptionVO;
import com.virtheart.lynvora.entity.vo.CompanyVO;
import java.util.List;

public interface VhCompanyService extends MPJBaseService<VhCompany> {

    /** 公司分页：keyword 匹配简称与全称；每行带回在招岗位数 */
    PageResult<CompanyVO> pageCompanies(String keyword, long pageNum, long pageSize);

    /** 岗位表单的下拉项：只要启用中的 */
    List<CompanyOptionVO> options();

    /** 新建或修改。{@code id} 为空即新建 */
    CompanyVO upsert(CompanyDTO dto);

    /** 启用/停用。停用不是删除，已有岗位仍在，只是不再作为新岗位的归属候选 */
    void setStatus(Long id, Integer status);

    /** 删除。旗下还有岗位时拒绝，避免岗位指向一个查不到的主体 */
    void remove(Long id);
}
