package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhDict;
import com.virtheart.lynvora.entity.dto.DictDTO;
import com.virtheart.lynvora.entity.vo.DictVO;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhDictMapper;
import com.virtheart.lynvora.service.VhDictService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VhDictServiceImpl extends MPJBaseServiceImpl<VhDictMapper, VhDict> implements VhDictService {

    /** 只有行业类型会被公司表引用，删前要检查；其他类型没有业务引用 */
    private static final String TYPE_INDUSTRY = "industry";

    /** 层级上限：够用（行业门类/大类两级），也挡住"无限套娃"的数据 */
    private static final int MAX_LEVEL = 3;

    private final VhCompanyMapper companyMapper;

    @Override
    public List<DictVO> listByType(String type, boolean onlyEnabled) {
        String key = type == null ? "" : type.trim();
        if (key.isEmpty()) {
            throw new BizException("字典类型不能为空");
        }
        var wrapper = Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, key)
            .orderByAsc(VhDict::getLevel)
            .orderByAsc(VhDict::getSort)
            .orderByAsc(VhDict::getId);
        if (onlyEnabled) {
            wrapper.eq(VhDict::getStatus, 1);
        }
        return list(wrapper).stream().map(DictVO::of).toList();
    }

    @Override
    @Transactional
    public DictVO upsert(DictDTO dto) {
        String type = dto.type().trim();
        String code = dto.code().trim();
        String name = dto.name().trim();
        long parentId = dto.parentId() == null ? 0L : dto.parentId();
        int sort = dto.sort() == null ? 0 : dto.sort();

        int level = 1;
        if (parentId > 0) {
            VhDict parent = getById(parentId);
            if (parent == null) {
                throw BizException.notFound("父节点不存在");
            }
            if (!type.equals(parent.getType())) {
                throw new BizException("父子节点的字典类型必须一致");
            }
            level = (parent.getLevel() == null ? 1 : parent.getLevel()) + 1;
            if (level > MAX_LEVEL) {
                throw new BizException("最多支持 " + MAX_LEVEL + " 级");
            }
            // 不能挂到自己的子孙下面，否则树就成环了
            if (dto.id() != null && isDescendant(parentId, dto.id())) {
                throw new BizException("父节点不能是本节点自己或它的子节点");
            }
        }

        LambdaQueryWrapper<VhDict> duplicate = Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, type)
            .eq(VhDict::getCode, code);
        if (dto.id() != null) {
            duplicate.ne(VhDict::getId, dto.id());
        }
        if (count(duplicate) > 0) {
            throw new BizException(409, "编码 " + code + " 在该类型下已存在");
        }

        if (dto.id() == null) {
            VhDict dict = new VhDict();
            dict.setType(type);
            dict.setParentId(parentId);
            dict.setCode(code);
            dict.setName(name);
            dict.setLevel(level);
            dict.setSort(sort);
            dict.setStatus(1);
            save(dict);
            return DictVO.of(dict);
        }

        if (getById(dto.id()) == null) {
            throw BizException.notFound("字典项不存在");
        }
        update(Wrappers.<VhDict>lambdaUpdate()
            .eq(VhDict::getId, dto.id())
            .set(VhDict::getType, type)
            .set(VhDict::getParentId, parentId)
            .set(VhDict::getCode, code)
            .set(VhDict::getName, name)
            .set(VhDict::getLevel, level)
            .set(VhDict::getSort, sort));
        return DictVO.of(getById(dto.id()));
    }

    @Override
    public void setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0 或 1");
        }
        if (getById(id) == null) {
            throw BizException.notFound("字典项不存在");
        }
        VhDict patch = new VhDict();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    @Override
    public void remove(Long id) {
        VhDict dict = getById(id);
        if (dict == null) {
            throw BizException.notFound("字典项不存在");
        }
        long children = count(Wrappers.<VhDict>lambdaQuery().eq(VhDict::getParentId, id));
        if (children > 0) {
            throw new BizException(409, "还有 " + children + " 个子项，请先处理子项");
        }
        // 被业务数据引用的目录项不能删：删了公司就指向一个查不到的名字
        if (TYPE_INDUSTRY.equals(dict.getType())) {
            long used = companyMapper.selectCount(Wrappers.<VhCompany>lambdaQuery()
                .eq(VhCompany::getIndustryCode, dict.getCode()));
            if (used > 0) {
                throw new BizException(409, "已有 " + used + " 家公司使用该行业，不能删除");
            }
        }
        removeById(id);
    }

    /** 从 nodeId 往上找，能不能走到 ancestorId */
    private boolean isDescendant(Long nodeId, Long ancestorId) {
        Long cursor = nodeId;
        for (int guard = 0; guard < MAX_LEVEL + 2 && cursor != null && cursor > 0; guard++) {
            if (cursor.equals(ancestorId)) {
                return true;
            }
            VhDict node = getById(cursor);
            cursor = node == null ? null : node.getParentId();
        }
        return false;
    }
}
