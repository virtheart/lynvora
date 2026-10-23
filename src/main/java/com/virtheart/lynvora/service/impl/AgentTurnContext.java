package com.virtheart.lynvora.service.impl;

/**
 * 一轮会话的上下文。
 *
 * <p>工具是无状态的单例，用户、会话与简历锁定都靠这里带进来：
 * 由会话层写进 {@code RuntimeContext}，框架在调用时按类型注入，
 * 工具签名里看不到这个参数，模型也感知不到。
 *
 * @param userId         当前登录用户
 * @param conversationId 当前会话
 * @param lockedResumeId 投递页带来的简历锁定；非空时本轮只允许改这一份
 */
record AgentTurnContext(Long userId, Long conversationId, Long lockedResumeId) {
}
