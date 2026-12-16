package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeQuotaService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import com.virtheart.lynvora.service.UserProfileService;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.tool.Toolkit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 工具集按账号状态装配：会员才有简历写入能力。
 *
 * <p>锁住三件事：非会员看不到写入工具、会员看得到、权限规则只覆盖当前可见的工具。
 */
class AgentToolkitFactoryTest {

    private AgentToolkitFactory factory;

    @BeforeEach
    void setUp() {
        MembershipService membershipService = mock(MembershipService.class);
        AgentToolErrors errors = new AgentToolErrors(membershipService);
        factory = new AgentToolkitFactory(
            new AgentProfileTools(mock(UserProfileService.class), errors),
            new AgentApplicationTools(mock(ApplicationService.class), mock(ResumeService.class),
                membershipService, errors),
            new AgentResumeTools(mock(ResumeService.class), mock(ResumeTemplateService.class),
                membershipService, errors),
            new AgentResumeWriteTools(mock(ResumeService.class), mock(ResumeQuotaService.class), errors),
            new AgentJobTools(mock(AgentRetrievalService.class), errors),
            new AgentBillingTools(membershipService, mock(AgentCreditService.class), errors),
            new AgentWebTools(mock(AgentRetrievalService.class), errors));
    }

    private List<String> visibleTools(Toolkit toolkit) {
        return toolkit.getToolSchemas(toolkit.getActiveGroups()).stream().map(ToolSchema::getName).toList();
    }

    @Test
    @DisplayName("非会员：模型看不到简历写入工具，避免先弹确认卡再被告知做不了")
    void nonMemberHasNoWriteTools() {
        Toolkit toolkit = factory.create(false, false);

        assertThat(visibleTools(toolkit)).contains("list_resumes", "show_resume_templates", "show_membership")
            .doesNotContain("create_resume", "update_resume_data", "delete_resume");
    }

    @Test
    @DisplayName("会员：写入工具全部可见")
    void memberSeesWriteTools() {
        Toolkit toolkit = factory.create(false, true);

        assertThat(visibleTools(toolkit)).contains("create_resume", "update_resume_section",
            "update_resume_data", "set_resume_template", "save_resume_version", "rollback_resume",
            "import_resume_profile", "duplicate_resume", "delete_resume");
    }

    @Test
    @DisplayName("非会员：权限规则里也没有写入工具，读工具仍然放行")
    void nonMemberHasNoWriteRules() {
        PermissionContextState state = factory.permissions(factory.create(false, false));

        assertThat(state.getAskRules()).doesNotContainKey("create_resume");
        assertThat(state.getAllowRules()).containsKey("list_resumes");
    }

    @Test
    @DisplayName("会员：写入工具要用户确认，读工具直接放行")
    void memberWriteToolsAsk() {
        PermissionContextState state = factory.permissions(factory.create(false, true));

        assertThat(state.getAskRules()).containsKey("create_resume");
        assertThat(state.getAllowRules()).containsKey("list_resumes").doesNotContainKey("create_resume");
    }
}
