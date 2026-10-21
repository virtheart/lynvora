package com.virtheart.lynvora.core.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.virtheart.lynvora.core.exception.BizException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 模板配置白名单。草稿允许章节未补齐，发布必须完整、可比对、可读；
 * 所有错误都要带字段路径，后台才能定位到具体控件。
 */
class ResumeTemplateConfigValidatorTest {

    @Test
    @DisplayName("默认配置可以存草稿，但未补齐章节不能发布")
    void draftAllowsIncompleteSections() {
        ResumeTemplateConfig config = new ResumeTemplateConfig();

        assertThatCode(() -> ResumeTemplateConfigValidator.validate(config, false))
            .doesNotThrowAnyException();
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, true))
            .isInstanceOf(BizException.class)
            .hasMessageContaining("必须包含全部 8 个章节");
    }

    @Test
    @DisplayName("章节、标题、对比度齐全时发布通过")
    void publishPassesWithCompleteSections() {
        assertThatCode(() -> ResumeTemplateConfigValidator.validate(config(), true))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("页边距超出 10–22mm 报出具体字段")
    void rejectsMarginOutOfRange() {
        ResumeTemplateConfig config = config();
        config.getPage().setMarginTop(9);

        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, false))
            .hasMessageContaining("page.marginTop")
            .hasMessageContaining("10–22mm");
    }

    @Test
    @DisplayName("颜色只接受 #RRGGBB")
    void rejectsInvalidColor() {
        ResumeTemplateConfig config = config();
        config.getTheme().setAccent("red");

        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, false))
            .hasMessageContaining("theme.accent 必须是 #RRGGBB");
    }

    @Test
    @DisplayName("字号、行高、枚举都限制在契约范围内")
    void rejectsOutOfRangeThemeValues() {
        ResumeTemplateConfig fontSize = config();
        fontSize.getTheme().setFontSize(17);
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(fontSize, false))
            .hasMessageContaining("theme.fontSize 应在 12–16px 之间");

        ResumeTemplateConfig lineHeight = config();
        lineHeight.getTheme().setLineHeight(2.0);
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(lineHeight, false))
            .hasMessageContaining("theme.lineHeight 应在 1.4–1.9 之间");

        ResumeTemplateConfig density = config();
        density.getTheme().setDensity("tight");
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(density, false))
            .hasMessageContaining("theme.density");
    }

    @Test
    @DisplayName("左右栏布局必须给出宽度与信息栏章节")
    void sidebarLayoutRequiresWidthAndSections() {
        ResumeTemplateConfig config = config();
        config.setLayout("sidebar-left");
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, false))
            .hasMessageContaining("layoutConfig.sidebarWidth");

        config.getLayoutConfig().setSidebarWidth(33);
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, false))
            .hasMessageContaining("layoutConfig.sidebarSections 不能为空");

        config.getLayoutConfig().setSidebarSections(List.of(ResumeSections.SKILLS));
        assertThatCode(() -> ResumeTemplateConfigValidator.validate(config, false))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("信息栏章节不能重复、不能是未知 key")
    void rejectsBadSidebarSections() {
        ResumeTemplateConfig duplicated = config();
        duplicated.setLayout("sidebar-right");
        duplicated.getLayoutConfig().setSidebarWidth(30);
        duplicated.getLayoutConfig().setSidebarSections(List.of(ResumeSections.SKILLS, ResumeSections.SKILLS));
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(duplicated, false))
            .hasMessageContaining("章节重复");

        ResumeTemplateConfig unknown = config();
        unknown.setLayout("sidebar-right");
        unknown.getLayoutConfig().setSidebarWidth(30);
        unknown.getLayoutConfig().setSidebarSections(List.of("hobbies"));
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(unknown, false))
            .hasMessageContaining("不支持的章节：hobbies");
    }

    @Test
    @DisplayName("发布时章节标题必须唯一且不超过 12 个字")
    void publishRejectsBadTitles() {
        ResumeTemplateConfig duplicated = config();
        duplicated.getSections().get(1).setTitle(duplicated.getSections().get(0).getTitle());
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(duplicated, true))
            .hasMessageContaining("标题重复");

        ResumeTemplateConfig tooLong = config();
        tooLong.getSections().get(0).setTitle("这是一个超过十二个字的章节标题");
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(tooLong, true))
            .hasMessageContaining("1–12 个字");

        ResumeTemplateConfig blank = config();
        blank.getSections().get(0).setTitle("  ");
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(blank, true))
            .hasMessageContaining("1–12 个字");
    }

    @Test
    @DisplayName("正文与背景对比度不足 4.5 时只拦发布，不拦草稿")
    void publishRejectsLowContrast() {
        ResumeTemplateConfig config = config();
        config.getTheme().setText("#DDDDDD");

        assertThatCode(() -> ResumeTemplateConfigValidator.validate(config, false))
            .doesNotThrowAnyException();
        assertThatThrownBy(() -> ResumeTemplateConfigValidator.validate(config, true))
            .hasMessageContaining("对比度不足 4.5");
    }

    @Test
    @DisplayName("WCAG 对比度：黑白为 21，灰白不足 4.5")
    void contrastMatchesWcag() {
        assertThat(ResumeTemplateConfigValidator.contrast("#000000", "#FFFFFF")).isCloseTo(21.0,
            org.assertj.core.data.Offset.offset(0.01));
        assertThat(ResumeTemplateConfigValidator.contrast("#DDDDDD", "#FFFFFF")).isLessThan(4.5);
    }

    private static ResumeTemplateConfig config() {
        ResumeTemplateConfig config = new ResumeTemplateConfig();
        List<ResumeTemplateConfig.Section> sections = new ArrayList<>();
        for (String key : ResumeSections.KEYS) {
            ResumeTemplateConfig.Section section = new ResumeTemplateConfig.Section();
            section.setKey(key);
            section.setTitle(ResumeSections.label(key));
            sections.add(section);
        }
        config.setSections(sections);
        return config;
    }
}
