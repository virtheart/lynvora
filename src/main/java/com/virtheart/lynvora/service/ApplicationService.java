package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.dto.ApplicationEventDTO;
import com.virtheart.lynvora.entity.vo.ApplicationBriefVO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import java.util.List;

/** 求职进展：一切按当前登录人收口，userId 从会话里取，不接受客户端传 */
public interface ApplicationService {

    List<ApplicationVO> mine(Long userId);

    /** 从岗位记一条投递；非会员有条数上限 */
    ApplicationVO create(Long userId, Long positionId, boolean member);

    ApplicationVO addEvent(Long userId, Long applicationId, ApplicationEventDTO dto);

    /** 关联简历版本；只改投递自己的快照字段，不触碰简历内容。 */
    ApplicationVO bindResume(Long userId, Long applicationId, Long resumeId, Long resumeVersionId,
                             String resumeTitle);

    void remove(Long userId, Long applicationId);

    /** 该岗位在本人的记录；没有返回 null */
    ApplicationBriefVO brief(Long userId, Long positionId);

    /** 按登录人校验归属；不存在与不属于本人都按 404 处理 */
    VhApplication requireOwned(Long userId, Long applicationId);
}
