package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhRole;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.VhUserRole;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.mapper.VhRoleMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.mapper.VhUserRoleMapper;
import com.virtheart.lynvora.service.VhUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class VhUserServiceImpl extends MPJBaseServiceImpl<VhUserMapper, VhUser> implements VhUserService {

    private final VhUserRoleMapper userRoleMapper;
    private final VhRoleMapper roleMapper;

    @Override
    public PageResult<UserVO> pageUsers(String keyword, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhUser>lambdaQuery().orderByDesc(VhUser::getId);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            wrapper.and(inner -> inner.like(VhUser::getNickname, kw).or().like(VhUser::getUsername, kw));
        }
        Page<VhUser> page = page(new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)), wrapper);
        Map<Long, List<String>> roles = roleCodesByUser(page.getRecords().stream().map(VhUser::getId).toList());
        // 列表不签头像链接：这一页用不到头像，签了也只是一次次无意义的本地计算
        List<UserVO> rows = page.getRecords().stream()
            .map(user -> UserVO.of(user, roles.getOrDefault(user.getId(), List.of()), null))
            .toList();
        return PageResult.of(page, rows);
    }

    @Override
    public void setEnabled(Long userId, boolean enabled) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        // 停用自己等于把管理后台锁在门外：这一条只能由另一个管理员来点
        if (!enabled && userId.equals(currentUserId())) {
            throw new BizException("不能停用当前登录的账号");
        }
        VhUser patch = new VhUser();
        patch.setId(userId);
        patch.setStatus(enabled ? 1 : 0);
        updateById(patch);
    }

    @Override
    public void grantRole(Long userId, Long roleId) {
        requireUser(userId);
        VhRole role = roleMapper.selectById(roleId);
        if (role == null || role.getStatus() == null || role.getStatus() != 1) {
            throw BizException.notFound("角色不存在或已禁用");
        }
        // 已持有就什么也不做：重复授予是幂等的，不该报错也不该插第二条
        long held = userRoleMapper.selectCount(Wrappers.<VhUserRole>lambdaQuery()
            .eq(VhUserRole::getUserId, userId)
            .eq(VhUserRole::getRoleId, roleId));
        if (held > 0) {
            return;
        }
        VhUserRole link = new VhUserRole();
        link.setUserId(userId);
        link.setRoleId(roleId);
        userRoleMapper.insert(link);
    }

    @Override
    public void grantRoleByCode(Long userId, String code) {
        VhRole role = roleMapper.selectOne(Wrappers.<VhRole>lambdaQuery()
            .eq(VhRole::getCode, code)
            .eq(VhRole::getStatus, 1), false);
        if (role == null) {
            // 角色表还没种数据时登录不该失败：缺基础角色是部署问题，记一笔就够了
            log.warn("角色码 {} 不存在或已禁用，跳过授予: userId={}", code, userId);
            return;
        }
        grantRole(userId, role.getId());
    }

    @Override
    public void revokeRole(Long userId, Long roleId) {
        VhRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw BizException.notFound("角色不存在");
        }
        // 撤掉自己的管理员角色会立刻失去后台入口，和停用自己同理
        if (userId.equals(currentUserId()) && BuiltInRole.ADMIN_CODE.equals(role.getCode())) {
            throw new BizException("不能撤销自己的管理员角色");
        }
        userRoleMapper.delete(Wrappers.<VhUserRole>lambdaQuery()
            .eq(VhUserRole::getUserId, userId)
            .eq(VhUserRole::getRoleId, roleId));
    }

    @Override
    @Transactional
    public void bindWechat(Long userId, String unionId) {
        String wx = unionId == null ? "" : unionId.trim();
        if (wx.isEmpty()) {
            throw new BizException("微信 unionid 不能为空");
        }
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        // 绑的就是现在这个：幂等成功，不当成"已绑定其他微信"
        if (wx.equals(user.getWxUnionid())) {
            return;
        }
        // 这个微信已经属于别人：先查非删除账号，给一句能指导操作的冲突说明
        VhUser holder = getOne(Wrappers.<VhUser>lambdaQuery().eq(VhUser::getWxUnionid, wx), false);
        if (holder != null) {
            throw new BizException(409, "该微信已绑定其他账号，请先在原账号解绑");
        }
        // 一个账号只挂一个微信：换绑必须先解绑，避免"两个微信号都能登进同一个账号"
        if (user.getWxUnionid() != null && !user.getWxUnionid().isBlank()) {
            throw new BizException(409, "该账号已绑定其他微信，请先解绑再换绑");
        }
        try {
            update(Wrappers.<VhUser>lambdaUpdate()
                .eq(VhUser::getId, userId)
                .set(VhUser::getWxUnionid, wx));
        } catch (DuplicateKeyException ex) {
            // 并发绑同一个微信，或被软删除的账号还占着这个 unionid（唯一索引不认逻辑删除）：
            // 库里的 uk_vh_user_wx_unionid 是最后一道闸
            throw new BizException(409, "该微信已绑定其他账号（可能是已注销账号），请先解绑");
        }
    }

    @Override
    public void unbindWechat(Long userId) {
        if (getById(userId) == null) {
            throw BizException.notFound("账号不存在");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getWxUnionid, null));
    }

    private void requireUser(Long userId) {
        if (getById(userId) == null) {
            throw BizException.notFound("账号不存在");
        }
    }

    private static Long currentUserId() {
        return StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
    }

    /**
     * 当页用户的角色码：两条查询搞定，不逐行问。
     *
     * <p>关联表与角色表都受逻辑删除过滤，撤销过的授权与禁用的角色都不会出现在这里。
     */
    private Map<Long, List<String>> roleCodesByUser(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        List<VhUserRole> links = userRoleMapper.selectList(Wrappers.<VhUserRole>lambdaQuery()
            .in(VhUserRole::getUserId, userIds));
        if (links.isEmpty()) {
            return Map.of();
        }
        Set<Long> roleIds = links.stream().map(VhUserRole::getRoleId).collect(Collectors.toSet());
        Map<Long, String> codeById = roleMapper.selectList(Wrappers.<VhRole>lambdaQuery()
                .in(VhRole::getId, roleIds)
                .eq(VhRole::getStatus, 1))
            .stream()
            .collect(Collectors.toMap(VhRole::getId, VhRole::getCode));

        Map<Long, List<String>> result = new HashMap<>();
        for (VhUserRole link : links) {
            String code = codeById.get(link.getRoleId());
            if (code != null) {
                result.computeIfAbsent(link.getUserId(), key -> new ArrayList<>()).add(code);
            }
        }
        return result;
    }
}
