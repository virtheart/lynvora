package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.CompanyDTO;
import com.virtheart.lynvora.entity.vo.CompanyOptionVO;
import com.virtheart.lynvora.entity.vo.CompanyVO;
import com.virtheart.lynvora.service.VhCompanyService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 招录主体管理。整类只对管理员开放 */
@RestController
@RequestMapping("/company")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class CompanyController {

    private final VhCompanyService companyService;

    @GetMapping
    public Result<PageResult<CompanyVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                              @RequestParam(defaultValue = "20") long pageSize,
                                              @RequestParam(required = false) String keyword) {
        return Result.ok(companyService.pageCompanies(keyword, pageNum, pageSize));
    }

    /** 岗位表单的下拉项：只要启用中的主体 */
    @GetMapping("/options")
    public Result<List<CompanyOptionVO>> options() {
        return Result.ok(companyService.options());
    }

    /** 新建或修改：id 为空即新建 */
    @PostMapping
    public Result<CompanyVO> upsert(@Valid @RequestBody CompanyDTO dto) {
        return Result.ok(companyService.upsert(dto));
    }

    @PatchMapping("/{id}/status")
    public Result<Void> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        companyService.setStatus(id, status);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        companyService.remove(id);
        return Result.ok();
    }
}
