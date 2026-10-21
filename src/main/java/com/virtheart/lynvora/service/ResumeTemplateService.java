package com.virtheart.lynvora.service;

import com.virtheart.lynvora.core.resume.ResumeTemplateSnapshot;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhResumeTemplate;
import com.virtheart.lynvora.entity.dto.ResumeTemplateDTO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateAdminVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import java.util.List;

/** 模板读取（用户端）与模板维护（后台）。用户端只看到已发布模板。 */
public interface ResumeTemplateService {

    List<ResumeTemplateVO> listPublished(Long userId);

    ResumeTemplateVO published(Long userId, Long templateId);

    /** 新建/换模板时取已发布行并生成快照。 */
    VhResumeTemplate requirePublished(Long templateId);

    ResumeTemplateSnapshot snapshot(VhResumeTemplate template);

    PageResult<ResumeTemplateAdminVO> page(String keyword, String categoryCode, String tier, Integer status,
                                           long pageNum, long pageSize);

    ResumeTemplateAdminVO detail(Long id);

    ResumeTemplateAdminVO create(ResumeTemplateDTO dto);

    ResumeTemplateAdminVO update(Long id, ResumeTemplateDTO dto);

    ResumeTemplateAdminVO publish(Long id);

    ResumeTemplateAdminVO offline(Long id);

    ResumeTemplateAdminVO duplicate(Long id);

    void remove(Long id);
}
