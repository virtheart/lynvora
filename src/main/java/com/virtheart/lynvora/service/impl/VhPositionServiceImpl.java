package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhRegion;
import com.virtheart.lynvora.entity.dto.PositionDTO;
import com.virtheart.lynvora.entity.vo.PositionVO;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhRegionMapper;
import com.virtheart.lynvora.service.VhPositionService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VhPositionServiceImpl extends MPJBaseServiceImpl<VhPositionMapper, VhPosition>
    implements VhPositionService {

    private final VhCompanyMapper companyMapper;
    private final VhRegionMapper regionMapper;

    @Override
    public PageResult<PositionVO> pagePositions(String keyword, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhPosition>lambdaQuery().orderByDesc(VhPosition::getId);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            wrapper.like(VhPosition::getTitle, kw);
        }
        Page<VhPosition> page = page(new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)), wrapper);
        Map<Long, VhCompany> companies = companiesOf(page.getRecords().stream()
            .map(VhPosition::getCompanyId).distinct().toList());
        Map<String, String> cities = cityNames(page.getRecords().stream()
            .map(VhPosition::getCityCode).toList());
        List<PositionVO> rows = page.getRecords().stream()
            // Map.of() 空地图对 null key 会抛 NPE：城市编码允许不填，先判空再查
            .map(position -> PositionVO.of(position, companies.get(position.getCompanyId()),
                position.getCityCode() == null ? null : cities.get(position.getCityCode())))
            .toList();
        return PageResult.of(page, rows);
    }

    @Override
    public PositionVO upsert(PositionDTO dto) {
        VhCompany company = companyMapper.selectById(dto.companyId());
        if (company == null) {
            throw BizException.notFound("所属主体不存在");
        }
        String cityCode = dto.cityCode() == null || dto.cityCode().isBlank() ? null : dto.cityCode().trim();
        if (cityCode != null) {
            long known = regionMapper.selectCount(Wrappers.<VhRegion>lambdaQuery()
                .eq(VhRegion::getAdcode, cityCode)
                .eq(VhRegion::getStatus, 1));
            if (known == 0) {
                throw new BizException("城市编码不存在或已停用");
            }
        }

        Long savedId = dto.id();
        if (savedId == null) {
            VhPosition position = new VhPosition();
            position.setCompanyId(dto.companyId());
            position.setCityCode(cityCode);
            position.setTitle(dto.title().trim());
            position.setStatus(1);
            fill(position, dto, cityCode);
            save(position);
            savedId = position.getId();
        } else {
            if (getById(savedId) == null) {
                throw BizException.notFound("岗位不存在");
            }
            // 门槛类字段可以被清空（改回「公告未注明」），所以逐列 set，不用 updateById 跳 null
            update(Wrappers.<VhPosition>lambdaUpdate()
                .eq(VhPosition::getId, savedId)
                .set(VhPosition::getCompanyId, dto.companyId())
                .set(VhPosition::getCityCode, cityCode)
                .set(VhPosition::getTitle, dto.title().trim())
                .set(VhPosition::getBatchYear, dto.batchYear())
                .set(VhPosition::getBatchSeason, blankToNull(dto.batchSeason()))
                .set(VhPosition::getEducationFloor, blankToNull(dto.educationFloor()))
                .set(VhPosition::getAgeRequirement, blankToNull(dto.ageRequirement()))
                .set(VhPosition::getExperienceRequirement, blankToNull(dto.experienceRequirement()))
                .set(VhPosition::getRequirements, blankToNull(dto.requirements()))
                .set(VhPosition::getDeadline, endOfDay(dto.deadline()))
                .set(VhPosition::getSourceUrl, blankToNull(dto.sourceUrl()))
                .set(VhPosition::getApplyUrl, blankToNull(dto.applyUrl())));
        }
        return PositionVO.of(getById(savedId), company, cityName(cityCode));
    }

    @Override
    public void setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0 或 1");
        }
        if (getById(id) == null) {
            throw BizException.notFound("岗位不存在");
        }
        VhPosition patch = new VhPosition();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    @Override
    public void remove(Long id) {
        if (getById(id) == null) {
            throw BizException.notFound("岗位不存在");
        }
        removeById(id);
    }

    /** 新建时把 DTO 的可空字段一次填满，空串统一归一成 null：库里的 null 才表示「未注明」 */
    private static void fill(VhPosition position, PositionDTO dto, String cityCode) {
        position.setCityCode(cityCode);
        position.setBatchYear(dto.batchYear());
        position.setBatchSeason(blankToNull(dto.batchSeason()));
        position.setEducationFloor(blankToNull(dto.educationFloor()));
        position.setAgeRequirement(blankToNull(dto.ageRequirement()));
        position.setExperienceRequirement(blankToNull(dto.experienceRequirement()));
        position.setRequirements(blankToNull(dto.requirements()));
        position.setDeadline(endOfDay(dto.deadline()));
        position.setSourceUrl(blankToNull(dto.sourceUrl()));
        position.setApplyUrl(blankToNull(dto.applyUrl()));
    }

    private Map<Long, VhCompany> companiesOf(List<Long> companyIds) {
        if (companyIds.isEmpty()) {
            return Map.of();
        }
        return companyMapper.selectList(Wrappers.<VhCompany>lambdaQuery().in(VhCompany::getId, companyIds))
            .stream()
            .collect(Collectors.toMap(VhCompany::getId, Function.identity()));
    }

    /** 城市编码 → 名称，一次查完当页用到的编码 */
    private Map<String, String> cityNames(List<String> codes) {
        List<String> keys = codes.stream().filter(code -> code != null && !code.isBlank()).distinct().toList();
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, String> names = new HashMap<>();
        for (VhRegion region : regionMapper.selectList(Wrappers.<VhRegion>lambdaQuery()
            .in(VhRegion::getAdcode, keys))) {
            names.put(region.getAdcode(), region.getName());
        }
        return names;
    }

    private String cityName(String code) {
        if (code == null) {
            return null;
        }
        VhRegion region = regionMapper.selectOne(Wrappers.<VhRegion>lambdaQuery()
            .eq(VhRegion::getAdcode, code), false);
        return region == null ? null : region.getName();
    }

    /** 截止日期只收到日，库里存当天 23:59:59：拿它和 now 比时，当天投递仍算在有效期内 */
    private static Date endOfDay(LocalDate date) {
        return date == null ? null
            : Date.from(date.atTime(LocalTime.of(23, 59, 59)).atZone(ZoneId.systemDefault()).toInstant());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
