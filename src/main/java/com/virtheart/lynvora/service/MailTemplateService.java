package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhMailTemplate;
import com.virtheart.lynvora.entity.dto.MailTemplateDTO;
import com.virtheart.lynvora.entity.vo.MailTemplateVO;
import java.util.List;

public interface MailTemplateService extends MPJBaseService<VhMailTemplate> {

    List<MailTemplateVO> listTemplates();

    MailTemplateVO upsert(MailTemplateDTO dto);

    void setStatus(Long id, Integer status);

    void remove(Long id);

    /** 按模板码取启用中的模板；取不到就抛，别让调用方拿着 null 去拼空正文 */
    VhMailTemplate requireEnabled(String code);
}
