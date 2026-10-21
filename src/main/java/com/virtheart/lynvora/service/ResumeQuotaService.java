package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.VhResumeTemplate;
import com.virtheart.lynvora.entity.vo.ResumeQuotaVO;

/**
 * 简历额度与权限的唯一判断入口。人工接口与 AI 工具都必须调这里，
 * 不在控制器或工具里各写一份会员与条数判断。
 */
public interface ResumeQuotaService {

    /** 新建/复制前校验；免费版 1 份，会员 20 份。 */
    void assertCanCreate(Long userId);

    /** 新增版本前校验；免费版每份 3 个版本，会员不限。 */
    void assertCanAddVersion(Long userId, VhResume resume);

    /** 选择模板前校验；免费版只能用 free 模板。 */
    void assertCanUseTemplate(Long userId, VhResumeTemplate template);

    /** AI 写操作前校验；仅会员可用。 */
    void assertCanUseAiWrite(Long userId);

    /** 会员到期后只有最近编辑的 1 份简历可继续改，其余只读。 */
    boolean canEdit(Long userId, VhResume resume);

    ResumeQuotaVO quota(Long userId);
}
