package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhLlmModel;
import com.virtheart.lynvora.entity.dto.LlmModelUpsertDTO;
import com.virtheart.lynvora.entity.vo.LlmModelVO;
import com.virtheart.lynvora.entity.vo.AgentModelVO;
import java.util.List;

/**
 * LLM 模型配置管理。后台 CRUD 与调度取数共用一个 service：
 * 每次调用即时查库（无缓存），后台改配置下一封请求立即生效。
 */
public interface LlmModelService extends MPJBaseService<VhLlmModel> {

    /** 后台模型清单：api_key 脱敏（只报是否已配置 + 掩码尾号） */
    List<LlmModelVO> listForAdmin();

    /** 新建模型。model_code 重复时 409 */
    void create(LlmModelUpsertDTO dto);

    /** 更新模型。api_key 传空串表示「不修改」——后台打开再保存不能把密钥洗掉 */
    void update(Long id, LlmModelUpsertDTO dto);

    /** 删除模型（逻辑删）。被会话引用不拦截：历史消息里存的是模型快照不是外键依赖 */
    void remove(Long id);

    /** 用户端可用模型清单（仅启用项，不含 key 与价格成本口径） */
    List<AgentModelVO> listEnabledForUser();

    /** 按会话意图解析实际使用的模型：显式 modelId 优先，其次 priority 最高的启用项；一个都没有时 503 */
    VhLlmModel resolve(Long modelId);
}
