package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.PositionDTO;
import com.virtheart.lynvora.entity.vo.PositionVO;
import com.virtheart.lynvora.service.VhPositionService;
import jakarta.validation.Valid;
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

/**
 * 岗位管理（后台）。整类只对管理员开放。
 *
 * <p>前台的岗位市场是另一组只读接口，走的是「上架 + 会员门控」的口径，不在这里。
 */
@RestController
@RequestMapping("/position")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class PositionController {

    private final VhPositionService positionService;

    @GetMapping
    public Result<PageResult<PositionVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                               @RequestParam(defaultValue = "20") long pageSize,
                                               @RequestParam(required = false) String keyword) {
        return Result.ok(positionService.pagePositions(keyword, pageNum, pageSize));
    }

    /** 新建或修改：id 为空即新建 */
    @PostMapping
    public Result<PositionVO> upsert(@Valid @RequestBody PositionDTO dto) {
        return Result.ok(positionService.upsert(dto));
    }

    @PatchMapping("/{id}/status")
    public Result<Void> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        positionService.setStatus(id, status);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        positionService.remove(id);
        return Result.ok();
    }
}
