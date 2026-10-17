package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.DictDTO;
import com.virtheart.lynvora.entity.vo.DictVO;
import com.virtheart.lynvora.service.VhDictService;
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
 * 通用字典（行业等可选值）。
 *
 * <p>读接口匿名放行：它是公开的参考数据，以后前台职位筛选也要用；写接口只给管理员。
 */
@RestController
@RequestMapping("/dict")
@RequiredArgsConstructor
public class DictController {

    private final VhDictService dictService;

    /**
     * 某一类型的全部节点（扁平，前端组树）。
     *
     * @param onlyEnabled 只给启用项：下拉用 true，后台管理用 false
     */
    @SaIgnore
    @GetMapping
    public Result<List<DictVO>> list(@RequestParam String type,
                                     @RequestParam(defaultValue = "false") boolean onlyEnabled) {
        return Result.ok(dictService.listByType(type, onlyEnabled));
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PostMapping
    public Result<DictVO> upsert(@Valid @RequestBody DictDTO dto) {
        return Result.ok(dictService.upsert(dto));
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PatchMapping("/{id}/status")
    public Result<Void> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        dictService.setStatus(id, status);
        return Result.ok();
    }

    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        dictService.remove(id);
        return Result.ok();
    }
}
