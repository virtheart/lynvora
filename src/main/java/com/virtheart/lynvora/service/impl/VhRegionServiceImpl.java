package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhRegion;
import com.virtheart.lynvora.entity.dto.RegionDTO;
import com.virtheart.lynvora.entity.vo.RegionVO;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhRegionMapper;
import com.virtheart.lynvora.service.VhRegionService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VhRegionServiceImpl extends MPJBaseServiceImpl<VhRegionMapper, VhRegion> implements VhRegionService {

    /** 目前只到市级；留到三级是为了以后补区县时不用改结构 */
    private static final int MAX_LEVEL = 3;

    private final VhPositionMapper positionMapper;

    @Override
    public List<RegionVO> listAll(boolean onlyEnabled) {
        var wrapper = Wrappers.<VhRegion>lambdaQuery()
            .orderByAsc(VhRegion::getLevel)
            .orderByAsc(VhRegion::getSort)
            .orderByAsc(VhRegion::getAdcode);
        if (onlyEnabled) {
            wrapper.eq(VhRegion::getStatus, 1);
        }
        return list(wrapper).stream().map(RegionVO::of).toList();
    }

    @Override
    @Transactional
    public RegionVO upsert(RegionDTO dto) {
        String adcode = dto.adcode().trim();
        String name = dto.name().trim();
        long parentId = dto.parentId() == null ? 0L : dto.parentId();
        int sort = dto.sort() == null ? 0 : dto.sort();

        int level = 1;
        if (parentId > 0) {
            VhRegion parent = getById(parentId);
            if (parent == null) {
                throw BizException.notFound("上级行政区不存在");
            }
            level = (parent.getLevel() == null ? 1 : parent.getLevel()) + 1;
            if (level > MAX_LEVEL) {
                throw new BizException("最多支持 " + MAX_LEVEL + " 级");
            }
        }

        LambdaQueryWrapper<VhRegion> duplicate = Wrappers.<VhRegion>lambdaQuery()
            .eq(VhRegion::getAdcode, adcode);
        if (dto.id() != null) {
            duplicate.ne(VhRegion::getId, dto.id());
        }
        if (count(duplicate) > 0) {
            throw new BizException(409, "行政区划代码 " + adcode + " 已存在");
        }

        if (dto.id() == null) {
            VhRegion region = new VhRegion();
            region.setParentId(parentId);
            region.setAdcode(adcode);
            region.setName(name);
            region.setShortName(blankToNull(dto.shortName()));
            region.setLevel(level);
            region.setSort(sort);
            region.setStatus(1);
            save(region);
            return RegionVO.of(region);
        }

        if (getById(dto.id()) == null) {
            throw BizException.notFound("行政区不存在");
        }
        update(Wrappers.<VhRegion>lambdaUpdate()
            .eq(VhRegion::getId, dto.id())
            .set(VhRegion::getParentId, parentId)
            .set(VhRegion::getAdcode, adcode)
            .set(VhRegion::getName, name)
            .set(VhRegion::getShortName, blankToNull(dto.shortName()))
            .set(VhRegion::getLevel, level)
            .set(VhRegion::getSort, sort));
        return RegionVO.of(getById(dto.id()));
    }

    @Override
    public void setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0 或 1");
        }
        if (getById(id) == null) {
            throw BizException.notFound("行政区不存在");
        }
        VhRegion patch = new VhRegion();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    @Override
    public void remove(Long id) {
        VhRegion region = getById(id);
        if (region == null) {
            throw BizException.notFound("行政区不存在");
        }
        long children = count(Wrappers.<VhRegion>lambdaQuery().eq(VhRegion::getParentId, id));
        if (children > 0) {
            throw new BizException(409, "还有 " + children + " 个下级行政区，请先处理下级");
        }
        long used = positionMapper.selectCount(Wrappers.<VhPosition>lambdaQuery()
            .eq(VhPosition::getCityCode, region.getAdcode()));
        if (used > 0) {
            throw new BizException(409, "已有 " + used + " 个岗位使用该城市，不能删除");
        }
        removeById(id);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
