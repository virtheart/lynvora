package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhMailTemplate;

/** 邮件模板出参。正文是 HTML，后台用多行文本框编辑，不做富文本 */
public record MailTemplateVO(Long id, String code, String name, String subject, String body, String variables,
                             Integer status) {

    public static MailTemplateVO of(VhMailTemplate template) {
        return new MailTemplateVO(template.getId(), template.getCode(), template.getName(), template.getSubject(),
            template.getBody(), template.getVariables(), template.getStatus());
    }
}
