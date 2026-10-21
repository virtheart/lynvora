package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.core.resume.ResumeTemplateConfig;

/** 用户端模板卡：配置随列表一起回，缩略图由前端统一渲染器现场画。 */
public record ResumeTemplateVO(Long id, String code, String name, String categoryCode, String categoryName,
                               String description, String tier, boolean recommended, int sort,
                               String coverUrl, ResumeTemplateConfig config, boolean usable) {
}
