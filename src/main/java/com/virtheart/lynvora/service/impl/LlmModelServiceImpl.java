package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhLlmModel;
import com.virtheart.lynvora.entity.dto.LlmModelUpsertDTO;
import com.virtheart.lynvora.entity.vo.AgentModelVO;
import com.virtheart.lynvora.entity.vo.LlmModelVO;
import com.virtheart.lynvora.mapper.VhLlmModelMapper;
import com.virtheart.lynvora.service.LlmModelService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LlmModelServiceImpl extends MPJBaseServiceImpl<VhLlmModelMapper, VhLlmModel>
    implements LlmModelService {

    @Override
    public List<LlmModelVO> listForAdmin() {
        return list(Wrappers.<VhLlmModel>lambdaQuery()
                .orderByAsc(VhLlmModel::getPriority)
                .orderByDesc(VhLlmModel::getCreateTime))
            .stream().map(LlmModelVO::of).toList();
    }

    @Override
    public void create(LlmModelUpsertDTO dto) {
        VhLlmModel model = new VhLlmModel();
        apply(model, dto);
        if (dto.apiKey() == null || dto.apiKey().isBlank()) {
            throw new BizException("API Key 不能为空");
        }
        model.setApiKey(dto.apiKey().trim());
        try {
            save(model);
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "模型 ID 已存在");
        }
    }

    @Override
    public void update(Long id, LlmModelUpsertDTO dto) {
        VhLlmModel model = getById(id);
        if (model == null) {
            throw BizException.notFound("模型不存在");
        }
        apply(model, dto);
        // 密钥留空 = 不修改：后台打开再保存不能把线上的 key 洗掉
        if (dto.apiKey() != null && !dto.apiKey().isBlank()) {
            model.setApiKey(dto.apiKey().trim());
        }
        try {
            updateById(model);
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "模型 ID 已存在");
        }
    }

    @Override
    public void remove(Long id) {
        if (!removeById(id)) {
            throw BizException.notFound("模型不存在");
        }
    }

    @Override
    public List<AgentModelVO> listEnabledForUser() {
        return list(Wrappers.<VhLlmModel>lambdaQuery()
                .eq(VhLlmModel::getStatus, 1)
                .orderByAsc(VhLlmModel::getPriority))
            .stream().map(m -> new AgentModelVO(m.getId(), m.getModelCode(), m.getDisplayName(),
                m.getProvider(), m.getEnableThinking() != null && m.getEnableThinking() == 1)).toList();
    }

    @Override
    public VhLlmModel resolve(Long modelId) {
        VhLlmModel model = null;
        if (modelId != null) {
            model = getOne(Wrappers.<VhLlmModel>lambdaQuery()
                .eq(VhLlmModel::getId, modelId)
                .eq(VhLlmModel::getStatus, 1), false);
            if (model == null) {
                throw BizException.notFound("指定模型不存在或已停用");
            }
            return model;
        }
        model = getOne(Wrappers.<VhLlmModel>lambdaQuery()
            .eq(VhLlmModel::getStatus, 1)
            .orderByAsc(VhLlmModel::getPriority)
            .last("LIMIT 1"), false);
        if (model == null) {
            throw new BizException(503, "暂无可用的 AI 模型，请联系管理员在后台配置");
        }
        return model;
    }

    private void apply(VhLlmModel model, LlmModelUpsertDTO dto) {
        model.setProvider(dto.provider());
        model.setModelCode(dto.modelCode());
        model.setDisplayName(dto.displayName());
        model.setBaseUrl(dto.baseUrl());
        model.setPriority(dto.priority());
        model.setMaxConcurrency(dto.maxConcurrency());
        model.setStatus(dto.status());
        model.setEnableThinking(dto.enableThinking());
        model.setInputPrice(dto.inputPrice());
        model.setOutputPrice(dto.outputPrice());
        model.setCreditInput(dto.creditInput());
        model.setCreditOutput(dto.creditOutput());
        model.setRemark(dto.remark());
    }
}
