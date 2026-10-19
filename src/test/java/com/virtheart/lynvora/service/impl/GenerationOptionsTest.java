package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentscope.core.model.GenerateOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 思考档位映射。
 *
 * <p>这段逻辑曾经写好了却没有任何调用点——前端那个「低/中/高/超高」开关只是 UI 状态。
 * 现在它挂在 {@code ReActAgent.builder().generateOptions(...)} 上，这里锁住四档的映射关系，
 * 免得下次重构又把线拔了。
 */
class GenerationOptionsTest {

    @Test
    @DisplayName("低档：reasoning_effort=low，预算 1024")
    void low() {
        GenerateOptions options = AgentChatServiceImpl.generationOptions("low");

        assertThat(options.getReasoningEffort()).isEqualTo("low");
        assertThat(options.getThinkingBudget()).isEqualTo(1024);
    }

    @Test
    @DisplayName("中档（含未知/空值）：high + 4096")
    void mediumIsDefault() {
        assertThat(AgentChatServiceImpl.generationOptions("medium").getReasoningEffort()).isEqualTo("high");
        assertThat(AgentChatServiceImpl.generationOptions("medium").getThinkingBudget()).isEqualTo(4096);
        assertThat(AgentChatServiceImpl.generationOptions(null).getThinkingBudget()).isEqualTo(4096);
        assertThat(AgentChatServiceImpl.generationOptions("  ").getReasoningEffort()).isEqualTo("high");
    }

    @Test
    @DisplayName("高档：max + 8192")
    void high() {
        GenerateOptions options = AgentChatServiceImpl.generationOptions("high");

        assertThat(options.getReasoningEffort()).isEqualTo("max");
        assertThat(options.getThinkingBudget()).isEqualTo(8192);
    }

    @Test
    @DisplayName("超高档：max + 16384")
    void ultra() {
        GenerateOptions options = AgentChatServiceImpl.generationOptions("ultra");

        assertThat(options.getReasoningEffort()).isEqualTo("max");
        assertThat(options.getThinkingBudget()).isEqualTo(16384);
    }

    @Test
    @DisplayName("大小写与空白不敏感")
    void normalizesInput() {
        assertThat(AgentChatServiceImpl.generationOptions(" LOW ").getThinkingBudget()).isEqualTo(1024);
        assertThat(AgentChatServiceImpl.generationOptions("Ultra").getThinkingBudget()).isEqualTo(16384);
    }
}
