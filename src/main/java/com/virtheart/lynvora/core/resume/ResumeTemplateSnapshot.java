package com.virtheart.lynvora.core.resume;

import lombok.Data;

/**
 * 写入简历的模板快照。渲染只读它，不再实时读模板表；
 * 模板改版、下架、删除都不会改变已有简历。
 */
@Data
public class ResumeTemplateSnapshot {

    private Long templateId;
    private String code = "";
    private String name = "";
    private int version = 1;
    private ResumeTemplateConfig config = new ResumeTemplateConfig();
}
