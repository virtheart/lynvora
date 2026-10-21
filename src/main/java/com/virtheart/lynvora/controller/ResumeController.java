package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ResumeCreateDTO;
import com.virtheart.lynvora.entity.dto.ResumeDuplicateDTO;
import com.virtheart.lynvora.entity.dto.ResumeImportDTO;
import com.virtheart.lynvora.entity.dto.ResumeSaveDTO;
import com.virtheart.lynvora.entity.dto.ResumeTemplateChangeDTO;
import com.virtheart.lynvora.entity.dto.ResumeTitleDTO;
import com.virtheart.lynvora.entity.dto.ResumeVersionSaveDTO;
import com.virtheart.lynvora.entity.vo.ResumeListVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionItemVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionVO;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的简历（需登录）。userId 只从会话取；简历不属于当前用户统一 404，
 * 不把“存在但不是你的”和“不存在”拆成两种响应。
 */
@RestController
@RequestMapping("/resume")
@RequiredArgsConstructor
@SaCheckLogin
public class ResumeController {

    private final ResumeService resumeService;
    private final ResumeTemplateService templateService;

    @GetMapping
    public Result<ResumeListVO> list() {
        return Result.ok(resumeService.list(StpUtil.getLoginIdAsLong()));
    }

    @PostMapping
    public Result<ResumeVO> create(@Valid @RequestBody ResumeCreateDTO dto) {
        return Result.ok(resumeService.create(StpUtil.getLoginIdAsLong(), dto));
    }

    @GetMapping("/templates")
    public Result<List<ResumeTemplateVO>> templates() {
        return Result.ok(templateService.listPublished(StpUtil.getLoginIdAsLong()));
    }

    @GetMapping("/templates/{id}")
    public Result<ResumeTemplateVO> template(@PathVariable Long id) {
        return Result.ok(templateService.published(StpUtil.getLoginIdAsLong(), id));
    }

    @GetMapping("/{id}")
    public Result<ResumeVO> detail(@PathVariable Long id) {
        return Result.ok(resumeService.detail(StpUtil.getLoginIdAsLong(), id));
    }

    @PutMapping("/{id}")
    public Result<ResumeVO> saveDraft(@PathVariable Long id, @Valid @RequestBody ResumeSaveDTO dto) {
        return Result.ok(resumeService.saveDraft(StpUtil.getLoginIdAsLong(), id, dto));
    }

    @PutMapping("/{id}/title")
    public Result<ResumeVO> rename(@PathVariable Long id, @Valid @RequestBody ResumeTitleDTO dto) {
        return Result.ok(resumeService.rename(StpUtil.getLoginIdAsLong(), id, dto.title()));
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        resumeService.remove(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }

    @PostMapping("/{id}/duplicate")
    public Result<ResumeVO> duplicate(@PathVariable Long id,
                                      @Valid @RequestBody(required = false) ResumeDuplicateDTO dto) {
        return Result.ok(resumeService.duplicate(StpUtil.getLoginIdAsLong(), id,
            dto == null ? null : dto.title()));
    }

    @GetMapping("/{id}/versions")
    public Result<PageResult<ResumeVersionItemVO>> versions(@PathVariable Long id,
                                                            @RequestParam(defaultValue = "1") long pageNum,
                                                            @RequestParam(defaultValue = "20") long pageSize) {
        return Result.ok(resumeService.versions(StpUtil.getLoginIdAsLong(), id, pageNum, pageSize));
    }

    @GetMapping("/{id}/versions/{versionNo}")
    public Result<ResumeVersionVO> version(@PathVariable Long id, @PathVariable int versionNo) {
        return Result.ok(resumeService.version(StpUtil.getLoginIdAsLong(), id, versionNo));
    }

    @PostMapping("/{id}/versions")
    public Result<ResumeVO> saveVersion(@PathVariable Long id,
                                        @Valid @RequestBody(required = false) ResumeVersionSaveDTO dto) {
        return Result.ok(resumeService.saveVersion(StpUtil.getLoginIdAsLong(), id,
            dto == null ? null : dto.changeSummary()));
    }

    @PostMapping("/{id}/versions/{versionNo}/rollback")
    public Result<ResumeVO> rollback(@PathVariable Long id, @PathVariable int versionNo) {
        return Result.ok(resumeService.rollback(StpUtil.getLoginIdAsLong(), id, versionNo));
    }

    @PutMapping("/{id}/template")
    public Result<ResumeVO> setTemplate(@PathVariable Long id, @Valid @RequestBody ResumeTemplateChangeDTO dto) {
        return Result.ok(resumeService.setTemplate(StpUtil.getLoginIdAsLong(), id, dto.templateId()));
    }

    @PostMapping("/{id}/import-profile")
    public Result<ResumeVO> importProfile(@PathVariable Long id, @Valid @RequestBody ResumeImportDTO dto) {
        return Result.ok(resumeService.importProfile(StpUtil.getLoginIdAsLong(), id, dto.sections()));
    }
}
