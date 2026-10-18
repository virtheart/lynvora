package com.virtheart.lynvora.service.impl;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.ToolUseBlock;
import com.virtheart.lynvora.entity.VhLlmModel;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 等待用户确认的回合登记表（内存态）。
 *
 * <p>AgentScope 的权限 HITL 是这样工作的：模型调用 ASK 工具时整个回合暂停，
 * ASKING 状态的工具调用保存在 <b>这个 ReActAgent 实例的状态</b>里；用户确认后
 * 必须拿同一个实例、带上 ConfirmResult 再调一次，回合才会在原处继续。
 * 所以暂停期间必须把实例抓住——这张表就是干这个的。
 *
 * <p>内存态意味着：服务重启后未确认的回合会丢（前端会收到「确认已过期」，
 * 用户重新描述一遍即可）。要跨重启续跑得上 AgentSession + checkpoint，
 * 那是后续演进，当前规模不值得。
 */
@Slf4j
@Component
public class AgentTurnRegistry {

    /** 30 分钟没确认就释放；实例持有模型上下文，不能无限攒 */
    private static final long TTL_MINUTES = 30;

    private static final int MAX_ENTRIES = 200;

    public record SuspendedTurn(
        ReActAgent agent,
        RuntimeContext context,
        List<ToolUseBlock> toolCalls,
        String replyId,
        long userId,
        Long conversationId,
        /** 暂停前模型已经说出口的正文/思考：恢复回合落库时要合并，别弄丢 */
        String partialReply,
        String partialReasoning,
        int inputTokens,
        int outputTokens,
        /** 暂停回合实际计费的模型：恢复回合收尾时要接着用它算账 */
        VhLlmModel model,
        Instant createdAt) {

        public String summary() {
            return toolCalls.isEmpty() ? "" : String.valueOf(toolCalls.get(0).getName());
        }
    }

    private record Entry(SuspendedTurn turn, String suspendId) {
    }

    private final Map<String, Entry> turns = new ConcurrentHashMap<>();

    public String put(SuspendedTurn turn) {
        purge();
        String suspendId = "s-" + Long.toUnsignedString(System.currentTimeMillis()) + "-"
            + (turns.size() + 1);
        // 同一会话同时只有一个待确认回合：新来的顶掉旧的（旧卡片的确认会拿到「已过期」）
        turns.values().removeIf(
            entry -> entry.turn.conversationId().equals(turn.conversationId()));
        turns.put(suspendId, new Entry(turn, suspendId));
        return suspendId;
    }

    /** 取出并校验归属；取到即从表里移除（一次确认只消费一次） */
    public SuspendedTurn take(long userId, String suspendId) {
        Entry entry = suspendId == null ? null : turns.get(suspendId);
        if (entry == null || entry.turn.userId() != userId
            || entry.turn.createdAt().isBefore(Instant.now().minusSeconds(TTL_MINUTES * 60))) {
            return null;
        }
        turns.remove(suspendId);
        return entry.turn();
    }

    private void purge() {
        if (turns.size() < MAX_ENTRIES) {
            return;
        }
        Instant cutoff = Instant.now().minusSeconds(TTL_MINUTES * 60);
        Iterator<Map.Entry<String, Entry>> it = turns.entrySet().iterator();
        while (it.hasNext()) {
            Entry entry = it.next().getValue();
            if (entry.turn().createdAt().isBefore(cutoff)) {
                closeQuietly(entry.turn());
                it.remove();
            }
        }
        // 还超限就按时间丢最老的，保证内存有界
        while (turns.size() >= MAX_ENTRIES) {
            String oldestId = null;
            Instant oldest = Instant.MAX;
            for (Map.Entry<String, Entry> e : turns.entrySet()) {
                if (e.getValue().turn().createdAt().isBefore(oldest)) {
                    oldest = e.getValue().turn().createdAt();
                    oldestId = e.getKey();
                }
            }
            if (oldestId == null) {
                break;
            }
            closeQuietly(turns.remove(oldestId).turn());
        }
    }

    private void closeQuietly(SuspendedTurn turn) {
        try {
            turn.agent().close();
        } catch (Exception ex) {
            log.warn("释放暂停回合失败：{}", ex.getMessage());
        }
    }

    /** 仅用于排查：当前挂起的回合数 */
    public int size() {
        return turns.size();
    }
}
