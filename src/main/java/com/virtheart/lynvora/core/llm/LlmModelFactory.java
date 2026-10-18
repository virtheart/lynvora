package com.virtheart.lynvora.core.llm;

import com.virtheart.lynvora.entity.VhLlmModel;
import io.agentscope.core.model.CachePolicy;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelCreationContext;
import io.agentscope.core.model.ModelRegistry;
import org.springframework.stereotype.Component;

/**
 * 把 vh_llm_model 的一行变成可调用的 AgentScope Model。
 *
 * <p>协议固定走 OpenAI 兼容扩展（{@code openai:} 前缀，ServiceLoader 注册）：
 * DeepSeek、通义兼容模式、OpenAI 本家都吃这一套，native 协议等真有需求再加。
 * base_url 填到域名/版本段为止，框架自己接 /chat/completions。
 *
 * <p>每次调用新建实例（cachePolicy = DISABLED）：换密钥或改地址立刻生效，
 * 底层 HTTP 连接池是共享单例，建一个 Model 对象的成本可以忽略。
 */
@Component
public class LlmModelFactory {

    /** 按配置行构造 Model，直接调 stream 即可 */
    public Model create(LlmModelCatalog.Callable callable) {
        VhLlmModel row = callable.model();
        if (row.getApiKey() == null || row.getApiKey().isBlank()) {
            throw new IllegalStateException("模型 " + row.getModelCode() + " 的密钥是空的");
        }
        ModelCreationContext context = ModelCreationContext.builder()
            .apiKey(row.getApiKey())
            .baseUrl(row.getBaseUrl())
            .stream(true)
            .cachePolicy(CachePolicy.DISABLED)
            .build();
        return ModelRegistry.resolve("openai:" + row.getModelCode(), context);
    }
}
