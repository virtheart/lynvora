package com.virtheart.lynvora.core.llm;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.entity.VhLlmModel;
import com.virtheart.lynvora.mapper.VhLlmModelMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 模型候选集与运行态：谁能被选、还剩几个并发位。
 *
 * <p>每次调用现取候选（行数个位数），不做缓存——后台改启停/优先级/密钥立刻生效，
 * 也就没有缓存失效这一层要维护。并发位是进程内信号量，单实例下即准确值；
 * 真要多实例，那天换成跨节点租约，现在预置只会让「这次为什么没选我」更难查。
 *
 * <p>相比 CueServer 的四态轮转（ACTIVE/COOLDOWN/QUOTA_EXHAUSTED/DISABLED），Lynvora 一期
 * 只保留启用/停用两态：失败降级在路由层做，连续失败是否自动摘除等真实报错出现后再收紧。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmModelCatalog {

    private final VhLlmModelMapper modelMapper;

    private final Map<Long, Slot> slots = new ConcurrentHashMap<>();

    /** 一行模型配置（含密钥）：候选集组装时密钥已就位，调用方不必再查一次 */
    public record Callable(VhLlmModel model) {
    }

    /** 一个模型的并发槽位；带容量是为了在配置改动时判断要不要重建信号量 */
    public record Slot(Semaphore semaphore, int capacity) {
    }

    /** 当前可调度候选集：启用的模型按 priority 升序 */
    public List<Callable> candidates() {
        return modelMapper.selectList(Wrappers.<VhLlmModel>lambdaQuery()
                .eq(VhLlmModel::getStatus, 1)
                .orderByAsc(VhLlmModel::getPriority)
                .orderByAsc(VhLlmModel::getId))
            .stream().map(Callable::new).toList();
    }

    /** 占用一个并发位；满了返回 null，调用方应往下一个候选走 */
    public Slot occupy(VhLlmModel row) {
        Slot slot = slots.compute(row.getId(), (id, old) ->
            old != null && old.capacity() == row.getMaxConcurrency()
                ? old
                : new Slot(new Semaphore(row.getMaxConcurrency(), true), row.getMaxConcurrency()));
        return slot.semaphore().tryAcquire() ? slot : null;
    }

    /** 归还占用位。必须还给 occupy 拿到的那个对象——容量改过时按 id 现查会还错信号量 */
    public void release(Slot slot) {
        slot.semaphore().release();
    }
}
