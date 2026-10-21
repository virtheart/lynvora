package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.core.resume.ResumeTemplateConfig;
import java.util.Date;

/** 后台模板列表/详情。{@code config} 是编辑中的有效配置（有草稿则取草稿）。 */
public record ResumeTemplateAdminVO(Long id, String code, String name, String categoryCode, String categoryName,
                                    String description, Long coverFileId, String coverUrl,
                                    ResumeTemplateConfig config, boolean draftPending, String tier,
                                    Integer status, boolean recommended, Integer sort, Integer version,
                                    long usageCount, Date createTime, Date updateTime) {
}
