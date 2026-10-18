package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.ProfileUpdateDTO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import java.util.List;
import java.util.Map;

/**
 * 个人信息。读取不设门槛；写入分两条路：
 * <ul>
 *   <li>updateBasic —— 用户在个人中心直接改，本人操作即授权；</li>
 *   <li>applySection —— 由会话工具 update_profile 调用；该工具在权限层配置为 ASK，用户确认后才会执行。</li>
 * </ul>
 */
public interface UserProfileService {

    ProfileVO get(Long userId);

    ProfileVO updateBasic(Long userId, ProfileUpdateDTO dto);

    /** 按段整段写入。调用方必须先拿到用户授权（确认卡片） */
    ProfileVO applySection(Long userId, String section, String payload);

    /** 供卡片组装：某段的现有内容（object 或 array），用于比对是否已存在 */
    Object section(Long userId, String section);

    List<Map<String, Object>> sectionList(Long userId, String section);
}
