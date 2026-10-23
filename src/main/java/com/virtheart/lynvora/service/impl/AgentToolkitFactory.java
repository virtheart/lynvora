package com.virtheart.lynvora.service.impl;

import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolGroupScope;
import io.agentscope.core.tool.Toolkit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 会话工具集的装配处。
 *
 * <p>工具按能力分组注册，组名就是模型看到的能力边界。分组用
 * {@link ToolGroupScope#EXTERNAL}：开关由服务端代码决定（联网搜索要不要开、
 * 会员写入能力有没有），不交给模型的 meta 工具去改。未激活的组不会出现在模型的
 * 工具列表里，模型也就无从调用组里的工具。
 *
 * <p>权限规则也不再手写清单，直接从当前可见的工具推导：{@code readOnly} 的工具放行，
 * 其余的一律要用户确认。AgentScope 的默认行为是「没有规则 = 全部要确认」，
 * 读工具必须显式放行，否则连查询都会被拦下来。
 */
@Component
@RequiredArgsConstructor
public class AgentToolkitFactory {

    private final AgentProfileTools profileTools;

    private final AgentApplicationTools applicationTools;

    private final AgentResumeTools resumeTools;

    private final AgentResumeWriteTools resumeWriteTools;

    private final AgentJobTools jobTools;

    private final AgentBillingTools billingTools;

    private final AgentWebTools webTools;

    /**
     * 装配本轮的工具集。
     *
     * @param webSearch 是否挂载联网搜索：用户没开开关时这一组不注册，模型就没有这个能力
     * @param member    用户是否是有效会员：会员专属的简历写入能力按它决定是否注册
     */
    public Toolkit create(boolean webSearch, boolean member) {
        Toolkit toolkit = new Toolkit();
        toolkit.createToolGroup("profile", "个人信息：读取与更新", true, ToolGroupScope.EXTERNAL);
        toolkit.createToolGroup("application", "求职进展：投递记录与进展", true, ToolGroupScope.EXTERNAL);
        toolkit.createToolGroup("resume", "简历：查看、模板与版本", true, ToolGroupScope.EXTERNAL);
        toolkit.createToolGroup("resume_write", "简历：新建与改写（会员能力）", member,
            ToolGroupScope.EXTERNAL);
        toolkit.createToolGroup("jobs", "岗位：站内检索与推荐", true, ToolGroupScope.EXTERNAL);
        toolkit.createToolGroup("billing", "会员与 AI 额度", true, ToolGroupScope.EXTERNAL);
        toolkit.registration().tool(profileTools).group("profile").apply();
        toolkit.registration().tool(applicationTools).group("application").apply();
        toolkit.registration().tool(resumeTools).group("resume").apply();
        toolkit.registration().tool(resumeWriteTools).group("resume_write").apply();
        toolkit.registration().tool(jobTools).group("jobs").apply();
        toolkit.registration().tool(billingTools).group("billing").apply();
        if (webSearch) {
            toolkit.createToolGroup("web", "联网搜索公开网页", true, ToolGroupScope.EXTERNAL);
            toolkit.registration().tool(webTools).group("web").apply();
        }
        return toolkit;
    }

    /**
     * 权限：只读工具直接放行，写工具要用户确认。
     *
     * <p>规则从工具本身推导，不维护第二份名单——名单和工具一漂移，权限就跟着错。
     * 只给当前可见的工具建规则：没注册给模型的能力不该占着规则位。
     */
    public PermissionContextState permissions(Toolkit toolkit) {
        PermissionContextState.Builder builder =
            PermissionContextState.builder().mode(PermissionMode.DEFAULT);
        for (ToolSchema schema : toolkit.getToolSchemas(toolkit.getActiveGroups())) {
            String name = schema.getName();
            AgentTool tool = toolkit.getTool(name);
            if (tool == null) {
                continue;
            }
            if (tool.isReadOnly()) {
                builder.addAllowRule(name, new PermissionRule(name, null, PermissionBehavior.ALLOW, "system"));
            } else {
                builder.addAskRule(name, new PermissionRule(name, null, PermissionBehavior.ASK, "system"));
            }
        }
        return builder.build();
    }
}
