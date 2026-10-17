package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.RegionDTO;
import com.virtheart.lynvora.entity.vo.RegionVO;
import com.virtheart.lynvora.service.VhRegionService;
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

/**
 * 行政区划（省-市两级）。
 *
 * <p>读接口匿名放行：城市列表是公开参考数据；写接口只给管理员。
 */
@RestController
@RequestMapping("/region")
@RequiredArgsConstructor
public class RegionController {

    private final VhRegionService regionService;

    @SaIgnore
    @GetMapping
    public Result<List<RegionVO>> list(@RequestParam(defaultValue = "false") boolean onlyEnabled) {
        return Result.ok(regionService.listAll(onlyEnabled));
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PostMapping
    public Result<RegionVO> upsert(@Valid @RequestBody RegionDTO dto) {
        return Result.ok(regionService.upsert(dto));
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PatchMapping("/{id}/status")
    public Result<Void> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        regionService.setStatus(id, status);
        return Result.ok();
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        regionService.remove(id);
        return Result.ok();
    }
}
