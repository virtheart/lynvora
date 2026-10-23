package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.service.ResumeService;
import io.agentscope.core.message.ToolUseBlock;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 工具的展示口径：步骤名、确认卡文案、待确认动作摘要。
 *
 * <p>集中在一处，会话层就不用为每个工具写一遍 switch。
 */
@Component
@RequiredArgsConstructor
public class AgentToolPresentation {

    private final ResumeService resumeService;

    /** 一条待确认操作在卡片上的展示：类别标签 + 一句具体说明 */
    public record PendingAction(String tag, String summary) {
    }

    /** 工具名 → 用户看得懂的一步。没登记的直接显示原名，方便排查 */
    public String label(String name) {
        if (name == null) {
            return "调用工具";
        }
        return switch (name) {
            case "list_applications" -> "查询投递记录";
            case "add_application_event" -> "更新投递进展";
            case "create_application" -> "加入求职进展";
            case "link_application_resume" -> "关联简历到投递";
            case "get_profile" -> "读取个人信息";
            case "update_profile" -> "更新个人信息";
            case "list_resumes" -> "查询我的简历";
            case "show_resumes" -> "展示我的简历";
            case "get_resume" -> "读取简历内容";
            case "show_resume" -> "展示简历";
            case "list_resume_versions" -> "查询简历版本";
            case "list_resume_templates" -> "查询简历模板";
            case "show_resume_templates" -> "展示简历模板";
            case "search_jobs" -> "检索岗位";
            case "show_jobs" -> "展示推荐岗位";
            case "search_web" -> "联网搜索";
            case "get_membership" -> "查询会员状态";
            case "show_membership" -> "展示会员权益";
            case "get_credits" -> "查询 AI 额度";
            case "show_credits" -> "展示 AI 额度";
            case "create_resume" -> "新建简历";
            case "update_resume_section" -> "修改简历章节";
            case "update_resume_data" -> "重写简历内容";
            case "set_resume_template" -> "更换简历模板";
            case "save_resume_version" -> "保存简历版本";
            case "rollback_resume" -> "回退简历版本";
            case "import_resume_profile" -> "导入个人信息";
            case "duplicate_resume" -> "复制简历";
            case "delete_resume" -> "删除简历";
            default -> "调用 " + name;
        };
    }

    /** 一条待确认工具调用在确认卡上的说明 */
    public PendingAction pendingAction(Long userId, ToolUseBlock call) {
        Map<String, Object> input = call.getInput() == null ? Map.of() : call.getInput();
        String kindLabel;
        String summary;
        switch (call.getName()) {
            case "update_profile" -> {
                kindLabel = "更新个人信息";
                summary = fallback(text(input.get("summary")), "更新个人信息");
            }
            case "add_application_event" -> {
                kindLabel = "记录投递进展";
                String stage = text(input.get("stage"));
                String step = text(input.get("step"));
                String at = text(input.get("at"));
                summary = "新增 " + (stage == null ? "进展" : stage)
                    + (step == null ? "" : "（" + step + "）")
                    + (at == null ? "" : " · " + at);
            }
            case "create_resume" -> {
                kindLabel = "新建简历";
                String title = text(input.get("title"));
                summary = title == null || title.isBlank()
                    ? "按选定模板新建一份简历" : "新建《" + title + "》";
                if (Boolean.TRUE.equals(input.get("fill_from_profile"))) {
                    summary += "，并从个人信息填充";
                }
                if (!isBlank(text(input.get("application_id")))) {
                    summary += "，关联到当前投递";
                }
            }
            case "update_resume_section" -> {
                kindLabel = "修改简历";
                summary = resumeLabel(userId, input.get("resume_id")) + "："
                    + fallback(text(input.get("summary")), "修改" + text(input.get("section")));
            }
            case "update_resume_data" -> {
                kindLabel = "重写简历";
                summary = resumeLabel(userId, input.get("resume_id")) + "："
                    + fallback(text(input.get("summary")), "按新内容整体重写");
            }
            case "set_resume_template" -> {
                kindLabel = "更换模板";
                summary = resumeLabel(userId, input.get("resume_id"))
                    + " 更换模板，正文不变，会生成一条新版本";
            }
            case "save_resume_version" -> {
                kindLabel = "保存版本";
                summary = resumeLabel(userId, input.get("resume_id")) + " 保存当前草稿为新版本";
                String note = text(input.get("summary"));
                if (!isBlank(note)) {
                    summary += "：" + note;
                }
            }
            case "rollback_resume" -> {
                kindLabel = "回退版本";
                summary = resumeLabel(userId, input.get("resume_id")) + " 回退到 v"
                    + text(input.get("version_no")) + "；会生成一条回退版本，原历史保留";
            }
            case "import_resume_profile" -> {
                kindLabel = "导入个人信息";
                summary = resumeLabel(userId, input.get("resume_id")) + " 导入个人信息："
                    + fallback(text(input.get("sections")), "all");
            }
            case "duplicate_resume" -> {
                kindLabel = "复制简历";
                String title = text(input.get("title"));
                summary = "复制" + resumeLabel(userId, input.get("resume_id"))
                    + (isBlank(title) ? "，占用一个简历名额" : "为《" + title + "》，占用一个简历名额");
            }
            case "delete_resume" -> {
                kindLabel = "删除简历";
                summary = "删除" + resumeLabel(userId, input.get("resume_id"))
                    + " 及其全部版本，确认后不可恢复；已关联的投递保留标题快照";
            }
            case "create_application" -> {
                kindLabel = "记录投递";
                summary = "把岗位 #" + fallback(text(input.get("position_id")), "?")
                    + " 加入求职进展，首条事件记为「已投递」";
            }
            case "link_application_resume" -> {
                kindLabel = "关联简历";
                String versionNo = text(input.get("version_no"));
                summary = "把" + resumeLabel(userId, input.get("resume_id")) + " 关联到投递 #"
                    + fallback(text(input.get("application_id")), "?")
                    + (isBlank(versionNo) ? " 的最新版本" : " 的 v" + versionNo);
            }
            default -> {
                kindLabel = label(call.getName());
                summary = call.getName();
            }
        }
        return new PendingAction(kindLabel, summary);
    }

    /** 确认卡按动作给按钮文案：删除、回退这类不可逆操作不能笼统写「确认写入」 */
    public ProfileCardBuilder.ConfirmCopy confirmCopy(List<String> kindLabels) {
        if (kindLabels.size() != 1) {
            int count = kindLabels.size();
            boolean danger = kindLabels.contains("删除简历");
            return new ProfileCardBuilder.ConfirmCopy("确认执行 " + count + " 项操作", "批量操作",
                "确认执行", "点「确认执行」后才会真正执行这 " + count + " 项操作", danger);
        }
        String kindLabel = kindLabels.get(0);
        String confirmLabel = switch (kindLabel) {
            case "删除简历" -> "确认删除";
            case "新建简历" -> "确认新建";
            case "修改简历" -> "确认修改";
            case "重写简历" -> "确认重写";
            case "更换模板" -> "确认更换";
            case "保存版本" -> "确认保存";
            case "回退版本" -> "确认回退";
            case "导入个人信息" -> "确认导入";
            case "复制简历" -> "确认复制";
            case "记录投递", "记录投递进展" -> "确认记录";
            case "关联简历" -> "确认关联";
            case "更新个人信息" -> "确认更新";
            default -> "确认执行";
        };
        return new ProfileCardBuilder.ConfirmCopy("确认" + kindLabel, kindLabel, confirmLabel,
            "点「" + confirmLabel + "」后才会真正执行", "删除简历".equals(kindLabel));
    }

    /** 确认卡上用简历标题而不是裸 ID；查不到（已删除/不属于本人）就退回 ID */
    private String resumeLabel(Long userId, Object rawId) {
        Long id = parseId(rawId);
        if (id == null) {
            return "这份简历";
        }
        try {
            String title = resumeService.detail(userId, id).title();
            return isBlank(title) ? "简历 #" + id : "《" + title + "》";
        } catch (Exception ex) {
            return "简历 #" + id;
        }
    }

    private static Long parseId(Object value) {
        String raw = text(value);
        if (isBlank(raw)) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String fallback(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }
}
