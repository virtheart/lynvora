package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhMailTemplate;
import com.virtheart.lynvora.entity.dto.MailTemplateDTO;
import com.virtheart.lynvora.entity.vo.MailTemplateVO;
import com.virtheart.lynvora.mapper.VhMailTemplateMapper;
import com.virtheart.lynvora.service.MailTemplateService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MailTemplateServiceImpl extends MPJBaseServiceImpl<VhMailTemplateMapper, VhMailTemplate>
    implements MailTemplateService {

    @Override
    public List<MailTemplateVO> listTemplates() {
        return list(Wrappers.<VhMailTemplate>lambdaQuery().orderByDesc(VhMailTemplate::getId))
            .stream().map(MailTemplateVO::of).toList();
    }

    @Override
    public MailTemplateVO upsert(MailTemplateDTO dto) {
        String code = dto.code().trim();
        var duplicate = Wrappers.<VhMailTemplate>lambdaQuery().eq(VhMailTemplate::getCode, code);
        if (dto.id() != null) {
            duplicate.ne(VhMailTemplate::getId, dto.id());
        }
        if (count(duplicate) > 0) {
            throw new BizException(409, "模板码 " + code + " 已存在");
        }

        if (dto.id() == null) {
            VhMailTemplate template = new VhMailTemplate();
            template.setCode(code);
            template.setName(dto.name().trim());
            template.setSubject(dto.subject().trim());
            template.setBody(dto.body());
            template.setVariables(blankToNull(dto.variables()));
            template.setStatus(1);
            save(template);
            return MailTemplateVO.of(template);
        }

        VhMailTemplate existing = getById(dto.id());
        if (existing == null) {
            throw BizException.notFound("模板不存在");
        }
        update(Wrappers.<VhMailTemplate>lambdaUpdate()
            .eq(VhMailTemplate::getId, dto.id())
            .set(VhMailTemplate::getCode, code)
            .set(VhMailTemplate::getName, dto.name().trim())
            .set(VhMailTemplate::getSubject, dto.subject().trim())
            .set(VhMailTemplate::getBody, dto.body())
            .set(VhMailTemplate::getVariables, blankToNull(dto.variables())));
        return MailTemplateVO.of(getById(dto.id()));
    }

    @Override
    public void setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0 或 1");
        }
        if (getById(id) == null) {
            throw BizException.notFound("模板不存在");
        }
        VhMailTemplate patch = new VhMailTemplate();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    @Override
    public void remove(Long id) {
        if (getById(id) == null) {
            throw BizException.notFound("模板不存在");
        }
        removeById(id);
    }

    @Override
    public VhMailTemplate requireEnabled(String code) {
        VhMailTemplate template = getOne(Wrappers.<VhMailTemplate>lambdaQuery()
            .eq(VhMailTemplate::getCode, code)
            .eq(VhMailTemplate::getStatus, 1), false);
        if (template == null) {
            throw new BizException("邮件模板不存在或已停用：" + code);
        }
        return template;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
