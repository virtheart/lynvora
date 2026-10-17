package com.virtheart.lynvora.service;

import java.util.Map;

/**
 * 发信服务：业务侧只给「发给谁 + 模板码 + 参数」，SMTP 细节与模板渲染都在这里，别在各处重复写。
 *
 * <p>两个入口的差别只有失败怎么处理：
 * <ul>
 *   <li>{@link #send} 失败抛异常——后台测配置时要看到真正的原因</li>
 *   <li>{@link #sendQuietly} 失败只记日志——提醒、通知这类旁路功能不该因为发信失败把主流程带崩</li>
 * </ul>
 */
public interface MailService {

    void send(String to, String templateCode, Map<String, Object> variables);

    void sendQuietly(String to, String templateCode, Map<String, Object> variables);
}
