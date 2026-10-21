package com.virtheart.lynvora.core.resume;

import com.virtheart.lynvora.core.exception.BizException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 模板配置白名单校验。保存草稿时也校验枚举、颜色与数值范围，
 * 发布时额外要求章节完整、标题有效与正文对比度达标。
 */
public final class ResumeTemplateConfigValidator {

    public static final Set<String> LAYOUTS =
        Set.of("single", "sidebar-left", "sidebar-right", "header-band", "timeline");
    public static final Set<String> FONTS = Set.of("sans", "serif");
    public static final Set<String> DENSITIES = Set.of("compact", "standard", "relaxed");
    public static final Set<String> SECTION_TITLES = Set.of("plain", "bar", "underline", "pill");
    public static final Set<String> PHOTO_POSITIONS = Set.of("left", "right", "none");
    public static final Set<String> PHOTO_SHAPES = Set.of("circle", "rounded", "square");
    public static final Set<String> CONTACT_LAYOUTS = Set.of("inline", "stacked");

    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private ResumeTemplateConfigValidator() {
    }

    public static void validate(ResumeTemplateConfig config, boolean publish) {
        if (config == null) {
            throw invalid("模板配置不能为空");
        }
        if (!LAYOUTS.contains(config.getLayout())) {
            throw invalid("layout 不是支持的版式：" + config.getLayout());
        }
        validatePage(config.getPage());
        validateTheme(config.getTheme());
        validateHeader(config.getHeader());
        validateLayoutConfig(config);
        if (publish) {
            validateSections(config.getSections());
            double contrast = contrast(config.getTheme().getText(), config.getTheme().getBackground());
            if (contrast < 4.5) {
                throw invalid("正文色与背景色对比度不足 4.5（当前 "
                    + String.format(Locale.ROOT, "%.1f", contrast) + "）");
            }
        }
    }

    private static void validatePage(ResumeTemplateConfig.PageConfig page) {
        if (page == null) {
            throw invalid("page 不能为空");
        }
        margin(page.getMarginTop(), "page.marginTop");
        margin(page.getMarginBottom(), "page.marginBottom");
        margin(page.getMarginLeft(), "page.marginLeft");
        margin(page.getMarginRight(), "page.marginRight");
    }

    private static void margin(Integer value, String path) {
        if (value == null || value < 10 || value > 22) {
            throw invalid(path + " 应在 10–22mm 之间");
        }
    }

    private static void validateTheme(ResumeTemplateConfig.ThemeConfig theme) {
        if (theme == null) {
            throw invalid("theme 不能为空");
        }
        color(theme.getAccent(), "theme.accent");
        color(theme.getText(), "theme.text");
        color(theme.getMuted(), "theme.muted");
        color(theme.getBackground(), "theme.background");
        color(theme.getPanel(), "theme.panel");
        color(theme.getDivider(), "theme.divider");
        if (!FONTS.contains(theme.getFont())) {
            throw invalid("theme.font 只能是 sans / serif");
        }
        if (theme.getFontSize() == null || theme.getFontSize() < 12 || theme.getFontSize() > 16) {
            throw invalid("theme.fontSize 应在 12–16px 之间");
        }
        if (theme.getLineHeight() == null || theme.getLineHeight() < 1.4 || theme.getLineHeight() > 1.9) {
            throw invalid("theme.lineHeight 应在 1.4–1.9 之间");
        }
        if (!DENSITIES.contains(theme.getDensity())) {
            throw invalid("theme.density 只能是 compact / standard / relaxed");
        }
        if (!SECTION_TITLES.contains(theme.getSectionTitle())) {
            throw invalid("theme.sectionTitle 只能是 plain / bar / underline / pill");
        }
    }

    private static void validateHeader(ResumeTemplateConfig.HeaderConfig header) {
        if (header == null) {
            throw invalid("header 不能为空");
        }
        if (!PHOTO_POSITIONS.contains(header.getPhoto())) {
            throw invalid("header.photo 只能是 left / right / none");
        }
        if (!PHOTO_SHAPES.contains(header.getPhotoShape())) {
            throw invalid("header.photoShape 只能是 circle / rounded / square");
        }
        if (!CONTACT_LAYOUTS.contains(header.getContactLayout())) {
            throw invalid("header.contactLayout 只能是 inline / stacked");
        }
    }

    private static void validateLayoutConfig(ResumeTemplateConfig config) {
        ResumeTemplateConfig.LayoutConfig layoutConfig = config.getLayoutConfig();
        if (layoutConfig == null) {
            throw invalid("layoutConfig 不能为空");
        }
        boolean sidebar = "sidebar-left".equals(config.getLayout()) || "sidebar-right".equals(config.getLayout());
        if (!sidebar) {
            return;
        }
        Integer width = layoutConfig.getSidebarWidth();
        if (width == null || width < 28 || width > 38) {
            throw invalid("layoutConfig.sidebarWidth 应在 28–38 之间");
        }
        validateSidebarSections(layoutConfig.getSidebarSections());
    }

    private static void validateSidebarSections(List<String> sections) {
        if (sections == null || sections.isEmpty()) {
            throw invalid("layoutConfig.sidebarSections 不能为空");
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String key : sections) {
            if (!ResumeSections.KEYS.contains(key)) {
                throw invalid("layoutConfig.sidebarSections 含不支持的章节：" + key);
            }
            if (!seen.add(key)) {
                throw invalid("layoutConfig.sidebarSections 章节重复：" + key);
            }
        }
    }

    private static void validateSections(List<ResumeTemplateConfig.Section> sections) {
        if (sections == null || sections.size() != ResumeSections.KEYS.size()) {
            throw invalid("sections 必须包含全部 8 个章节");
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            ResumeTemplateConfig.Section section = sections.get(i);
            if (section == null) {
                throw invalid("sections[" + i + "] 不能为空");
            }
            String key = section.getKey();
            if (!ResumeSections.KEYS.contains(key)) {
                throw invalid("sections[" + i + "].key 不是支持的章节：" + key);
            }
            if (!seen.add(key)) {
                throw invalid("sections 章节重复：" + key);
            }
            String title = section.getTitle() == null ? "" : section.getTitle().trim();
            if (title.isEmpty() || title.codePointCount(0, title.length()) > 12) {
                throw invalid("sections[" + i + "].title 应为 1–12 个字");
            }
            if (titles.contains(title)) {
                throw invalid("sections 标题重复：" + title);
            }
            titles.add(title);
        }
    }

    private static void color(String value, String path) {
        if (value == null || !COLOR.matcher(value).matches()) {
            throw invalid(path + " 必须是 #RRGGBB");
        }
    }

    public static double contrast(String foreground, String background) {
        double light = Math.max(luminance(foreground), luminance(background));
        double dark = Math.min(luminance(foreground), luminance(background));
        return (light + 0.05) / (dark + 0.05);
    }

    private static double luminance(String hex) {
        int red = Integer.parseInt(hex.substring(1, 3), 16);
        int green = Integer.parseInt(hex.substring(3, 5), 16);
        int blue = Integer.parseInt(hex.substring(5, 7), 16);
        return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue);
    }

    private static double channel(int value) {
        double ratio = value / 255.0;
        return ratio <= 0.03928 ? ratio / 12.92 : Math.pow((ratio + 0.055) / 1.055, 2.4);
    }

    private static BizException invalid(String message) {
        return new BizException(400, "模板配置不合法：" + message);
    }
}
