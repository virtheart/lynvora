package com.virtheart.lynvora.core.resume;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 模板配置：版式、主题、页头与章节。后台只能在这些白名单字段里取值，
 * 不允许任意 CSS、HTML、外部字体或图片 URL。
 */
@Data
public class ResumeTemplateConfig {

    private String layout = "single";

    private LayoutConfig layoutConfig = new LayoutConfig();

    private PageConfig page = new PageConfig();

    private ThemeConfig theme = new ThemeConfig();

    private HeaderConfig header = new HeaderConfig();

    private List<Section> sections = new ArrayList<>();

    @Data
    public static class LayoutConfig {

        /** 信息栏宽度百分比，仅左右栏布局使用 */
        private Integer sidebarWidth;

        /** 放进信息栏的章节 key；其余进主栏 */
        private List<String> sidebarSections = new ArrayList<>();
    }

    @Data
    public static class PageConfig {

        private Integer marginTop = 10;
        private Integer marginBottom = 10;
        private Integer marginLeft = 10;
        private Integer marginRight = 10;
    }

    @Data
    public static class ThemeConfig {

        private String accent = "#1F4E79";
        private String text = "#1F2937";
        private String muted = "#6B7280";
        private String background = "#FFFFFF";
        private String panel = "#F3F6FA";
        private String divider = "#D9E2EC";
        private String font = "sans";
        private Integer fontSize = 13;
        private Double lineHeight = 1.55;
        private String density = "standard";
        private String sectionTitle = "bar";
    }

    @Data
    public static class HeaderConfig {

        private String photo = "right";
        private String photoShape = "rounded";
        private String contactLayout = "inline";
    }

    @Data
    public static class Section {

        private String key = "";
        private String title = "";
        private boolean visible = true;
    }
}
