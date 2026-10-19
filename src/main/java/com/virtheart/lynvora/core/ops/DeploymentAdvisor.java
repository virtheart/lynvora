package com.virtheart.lynvora.core.ops;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动完成后的部署形态通告。
 *
 * <p>这个服务从写下来就是按单实例假设设计的，有四样进程内状态，多实例（同一份库起多个
 * pod/进程）部署时会各自失真。它们不是 bug，是一期规模下的明确取舍——所以把话说在启动
 * 日志里：谁在哪儿、扩到几个实例之前该换成什么。
 *
 * <ul>
 *   <li>{@code LlmModelCatalog}：每个模型的并发信号量在实例内有效。3 个实例 × 单模型
 *       上限 5，实际会有 15 个请求同时打到上游密钥上。</li>
 *   <li>{@code AgentTurnRegistry}：等用户确认的写工具回合挂在内存里。确认请求经负载均衡
 *       落到另一个实例，得到的回答是「确认已过期」——用户完全没有做错任何事。</li>
 *   <li>{@code OrderServiceImpl}：订单轮询节流表同理，N 个实例各算一份，反而不是限流。</li>
 *   <li>{@code AgentChatServiceImpl}：SSE emitter 是实例内的 TCP 连接。HITL 确认、断线
 *       恢复都要求请求回到同一个实例，需要粘性会话或连接级路由。</li>
 * </ul>
 *
 * <p>会话与并发闸（Sa-Token、AgentTurnGuard）本来就在 Redis 上，多实例安全；丢的只有上面
 * 这四样。扩实例之前按 README「多实例部署」一节的顺序替换，替换一项划掉一项。
 *
 * <p>通告可以关：{@code lynvora.deployment.multi-instance-notice=false}。留给真的已经
 * 解决了这些问题、不想每次启动都看一遍的场景——正常单实例部署没必要关。
 */
@Slf4j
@Component
public class DeploymentAdvisor {

    private final boolean noticeEnabled;

    public DeploymentAdvisor(
        @Value("${lynvora.deployment.multi-instance-notice:true}") boolean noticeEnabled) {
        this.noticeEnabled = noticeEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (!noticeEnabled) {
            log.debug("部署形态通告已关闭（lynvora.deployment.multi-instance-notice=false）");
            return;
        }
        log.warn("""

            ================= 部署形态：单实例假设 =================
            以下组件是进程内状态，replicas > 1 之前需替换为跨节点方案：
            1) LlmModelCatalog    模型并发信号量（上限×实例数才是真实上限）
            2) AgentTurnRegistry  等待确认的写工具回合（确认落到别的实例会「已过期」）
            3) OrderServiceImpl   订单轮询节流表（每个实例各算一份）
            4) AgentChatService   SSE 连接与确认推送（需要粘性会话或连接级路由）
            已在 Redis 上、多实例安全：Sa-Token 会话、AgentTurnGuard 并发闸。
            详见仓库 README「多实例部署」。关闭本通告：lynvora.deployment.multi-instance-notice=false
            =======================================================""");
    }
}
