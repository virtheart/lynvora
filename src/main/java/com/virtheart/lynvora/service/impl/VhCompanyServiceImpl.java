package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhDict;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.dto.CompanyDTO;
import com.virtheart.lynvora.entity.vo.CompanyOptionVO;
import com.virtheart.lynvora.entity.vo.CompanyVO;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhDictMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.service.VhCompanyService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VhCompanyServiceImpl extends MPJBaseServiceImpl<VhCompanyMapper, VhCompany>
    implements VhCompanyService {

    /** 行业字典的类型码，与 vh_dict.type 同源 */
    private static final String INDUSTRY_TYPE = "industry";

    private final VhPositionMapper positionMapper;
    private final VhDictMapper dictMapper;

    @Override
    public PageResult<CompanyVO> pageCompanies(String keyword, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhCompany>lambdaQuery().orderByDesc(VhCompany::getId);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            wrapper.and(inner -> inner.like(VhCompany::getName, kw).or().like(VhCompany::getFullName, kw));
        }
        Page<VhCompany> page = page(new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)), wrapper);
        Map<Long, Long> counts = openPositionCounts(
            page.getRecords().stream().map(VhCompany::getId).toList());
        Map<String, String> industryNames = industryNames(
            page.getRecords().stream().map(VhCompany::getIndustryCode).toList());
        List<CompanyVO> rows = page.getRecords().stream()
            .map(company -> CompanyVO.of(company, counts.getOrDefault(company.getId(), 0L),
                industryNames.get(company.getIndustryCode())))
            .toList();
        return PageResult.of(page, rows);
    }

    @Override
    public List<CompanyOptionVO> options() {
        return list(Wrappers.<VhCompany>lambdaQuery()
            .eq(VhCompany::getStatus, 1)
            .orderByAsc(VhCompany::getName)
            .orderByAsc(VhCompany::getId))
            .stream().map(CompanyOptionVO::of).toList();
    }

    @Override
    public CompanyVO upsert(CompanyDTO dto) {
        String industryCode = dto.industryCode().trim();
        // 只收字典里启用中的行业：放过未知编码，列表里就会显示一个查不到名字的行业
        long known = dictMapper.selectCount(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, INDUSTRY_TYPE)
            .eq(VhDict::getCode, industryCode)
            .eq(VhDict::getStatus, 1));
        if (known == 0) {
            throw new BizException("行业编码不存在或已停用");
        }

        VhCompany company;
        if (dto.id() == null) {
            company = new VhCompany();
            company.setName(dto.name().trim());
            company.setFullName(dto.fullName().trim());
            company.setIndustryCode(industryCode);
            company.setOwnership(dto.ownership().trim());
            company.setAbout(blankToNull(dto.about()));
            company.setStatus(1);
            save(company);
        } else {
            company = getById(dto.id());
            if (company == null) {
                throw BizException.notFound("主体不存在");
            }
            // 用 set(...) 显式写列：简介是可以被清空的，updateById 默认跳过 null 就永远清不掉
            update(Wrappers.<VhCompany>lambdaUpdate()
                .eq(VhCompany::getId, dto.id())
                .set(VhCompany::getName, dto.name().trim())
                .set(VhCompany::getFullName, dto.fullName().trim())
                .set(VhCompany::getIndustryCode, industryCode)
                .set(VhCompany::getOwnership, dto.ownership().trim())
                .set(VhCompany::getAbout, blankToNull(dto.about())));
            company = getById(dto.id());
        }
        Map<Long, Long> counts = openPositionCounts(List.of(company.getId()));
        return CompanyVO.of(company, counts.getOrDefault(company.getId(), 0L), industryName(industryCode));
    }

    @Override
    public void setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0 或 1");
        }
        if (getById(id) == null) {
            throw BizException.notFound("主体不存在");
        }
        VhCompany patch = new VhCompany();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    @Override
    public void remove(Long id) {
        if (getById(id) == null) {
            throw BizException.notFound("主体不存在");
        }
        // 岗位挂着主体：先删主体会让岗位指向一个查不到的名字，宁可让运营先处理岗位
        long positions = positionMapper.selectCount(Wrappers.<VhPosition>lambdaQuery()
            .eq(VhPosition::getCompanyId, id));
        if (positions > 0) {
            throw new BizException(409, "该主体下还有 " + positions + " 个岗位，请先处理岗位");
        }
        removeById(id);
    }

    /** 当页公司的在招岗位数；空列表直接返回，不去拼一条 IN () 的空 SQL */
    private Map<Long, Long> openPositionCounts(List<Long> companyIds) {
        if (companyIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : positionMapper.countOpenByCompanyIds(companyIds)) {
            Object companyId = row.get("companyId");
            Object cnt = row.get("cnt");
            if (companyId instanceof Number id && cnt instanceof Number value) {
                counts.put(id.longValue(), value.longValue());
            }
        }
        return counts;
    }

    /** 编码 → 行业名，一次查完当页用到的编码 */
    private Map<String, String> industryNames(List<String> codes) {
        List<String> keys = codes.stream().filter(code -> code != null && !code.isBlank()).distinct().toList();
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, String> names = new HashMap<>();
        for (VhDict dict : dictMapper.selectList(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, INDUSTRY_TYPE)
            .in(VhDict::getCode, keys))) {
            names.put(dict.getCode(), dict.getName());
        }
        return names;
    }

    private String industryName(String code) {
        VhDict dict = dictMapper.selectOne(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, INDUSTRY_TYPE)
            .eq(VhDict::getCode, code), false);
        return dict == null ? null : dict.getName();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
