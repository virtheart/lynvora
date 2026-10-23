package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.ProfileUpdateDTO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/**
 * 个人信息。读取不设门槛；写入分两条路：
 * <ul>
 *   <li>updateBasic —— 用户在个人中心直接改，本人操作即授权；</li>
 *   <li>applySections —— 由会话工具 update_profile 调用；该工具在权限层配置为 ASK，
 *       用户确认后一次写入本轮全部变更。</li>
 * </ul>
 */
public interface UserProfileService {

    ProfileVO get(Long userId);

    ProfileVO updateBasic(Long userId, ProfileUpdateDTO dto);

    /**
     * 上传并替换个人照片。文件按 {@code avatar} 场景校验（jpg/png/webp，2MB），
     * 对象名写入 {@code vh_user.avatar}，返回可直接渲染的签名链接。
     */
    String updateAvatar(Long userId, MultipartFile file);

    /**
     * 批量整段写入：key 是段名，value 是该段的 JSON 字符串。
     * 调用方必须先拿到用户授权（确认卡片）；任一清洗失败则整批不落库。
     */
    ProfileVO applySections(Long userId, Map<String, String> sections);

    /** 供卡片组装：某段的现有内容（object 或 array），用于比对是否已存在 */
    Object section(Long userId, String section);

    List<Map<String, Object>> sectionList(Long userId, String section);
}
