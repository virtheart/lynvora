package com.virtheart.lynvora.service;

import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.dto.ResumeCreateDTO;
import com.virtheart.lynvora.entity.dto.ResumeSaveDTO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.entity.vo.ResumeListVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionItemVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionVO;
import java.util.List;

/**
 * 简历与版本的唯一写入入口。人工接口和 AI 工具都走这里；
 * 额度、所有权、版本号并发和联系方式保护在这里收口，不在控制器里重复。
 */
public interface ResumeService {

    ResumeListVO list(Long userId);

    ResumeVO detail(Long userId, Long id);

    ResumeVO create(Long userId, ResumeCreateDTO dto);

    /** 只更新草稿，不生成版本。 */
    ResumeVO saveDraft(Long userId, Long id, ResumeSaveDTO dto);

    /** 只改标题元数据，不推进 revision、不生成版本。 */
    ResumeVO rename(Long userId, Long id, String title);

    void remove(Long userId, Long id);

    ResumeVO duplicate(Long userId, Long id, String title);

    PageResult<ResumeVersionItemVO> versions(Long userId, Long id, long pageNum, long pageSize);

    ResumeVersionVO version(Long userId, Long id, int versionNo);

    ResumeVO saveVersion(Long userId, Long id, String changeSummary);

    ResumeVO rollback(Long userId, Long id, int versionNo);

    ResumeVO setTemplate(Long userId, Long id, Long templateId);

    ResumeVO importProfile(Long userId, Long id, List<String> sections);

    /** 投递关联简历版本；不传版本号取最新版本。 */
    ApplicationVO linkApplication(Long userId, Long applicationId, Long resumeId, Integer versionNo);

    /** 归属校验后的实体，给 AI 只读工具取数；不存在或不属于当前用户统一 404。 */
    VhResume requireOwned(Long userId, Long id);

    ResumeVO aiUpdateSection(Long userId, Long id, String section, String payloadJson, String summary,
                             Long conversationId);

    ResumeVO aiReplaceData(Long userId, Long id, String dataJson, String summary, Long conversationId);

    ResumeVO aiImportProfile(Long userId, Long id, List<String> sections, Long conversationId);

    ResumeVO aiSaveVersion(Long userId, Long id, String summary, Long conversationId);

    ResumeVO aiSetTemplate(Long userId, Long id, Long templateId, Long conversationId);

    ResumeVO aiRollback(Long userId, Long id, int versionNo, Long conversationId);

    ResumeVO aiDuplicate(Long userId, Long id, String title);

    void aiRemove(Long userId, Long id);
}
