package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhAgentCredit;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhApplicationEvent;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhNotification;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhRole;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.VhUserRole;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.mapper.VhAgentCreditMapper;
import com.virtheart.lynvora.mapper.VhApplicationEventMapper;
import com.virtheart.lynvora.mapper.VhApplicationMapper;
import com.virtheart.lynvora.mapper.VhFileMapper;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhNotificationMapper;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhResumeMapper;
import com.virtheart.lynvora.mapper.VhResumeVersionMapper;
import com.virtheart.lynvora.mapper.VhRoleMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.mapper.VhUserRoleMapper;
import com.virtheart.lynvora.service.VhUserService;
import java.time.Duration;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.Date;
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
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final VhOrderMapper orderMapper;
    private final VhMembershipMapper membershipMapper;
    private final VhAgentCreditMapper agentCreditMapper;
    private final VhNotificationMapper notificationMapper;
    private final VhApplicationMapper applicationMapper;
    private final VhApplicationEventMapper applicationEventMapper;
    private final VhResumeMapper resumeMapper;
    private final VhResumeVersionMapper resumeVersionMapper;
    private final VhFileMapper fileMapper;
    private final com.virtheart.lynvora.service.VhFileService fileService;

    @Override
    public PageResult<UserVO> pageUsers(String keyword, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhUser>lambdaQuery().orderByDesc(VhUser::getId);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            wrapper.and(inner -> inner.like(VhUser::getNickname, kw)
                .or().like(VhUser::getUsername, kw)
                .or().like(VhUser::getPhone, kw));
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

    /* ===== 自助账号安全 ===== */

    @Override
    public com.virtheart.lynvora.service.VhUserService.Bindings bindingsOf(Long userId) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        return new com.virtheart.lynvora.service.VhUserService.Bindings(
            blankToNull(user.getUsername()), blankToNull(user.getEmail()), blankToNull(user.getPhone()),
            user.getWxUnionid() != null && !user.getWxUnionid().isBlank(), user.getDeleteAt(),
            user.getPassword() != null && !user.getPassword().isBlank());
    }

    @Override
    @Transactional
    public void setUsernameOnce(Long userId, String username) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        if (user.getUsername() != null && !user.getUsername().isBlank()) {
            // 一次设置永久生效：对外身份锚点不允许改，改了等于给别人留冒充空间
            throw new BizException(409, "用户名已设置，不可修改");
        }
        String normalized = username == null ? "" : username.trim();
        if (!normalized.matches("[A-Za-z0-9_-]{3,32}")) {
            throw new BizException("用户名 3-32 位，仅限字母、数字、下划线和中划线");
        }
        VhUser holder = getOne(Wrappers.<VhUser>lambdaQuery().eq(VhUser::getUsername, normalized), false);
        if (holder != null) {
            throw new BizException(409, "该用户名已被占用");
        }
        try {
            update(Wrappers.<VhUser>lambdaUpdate()
                .eq(VhUser::getId, userId)
                .isNull(VhUser::getUsername) // 条件再卡一次：并发下第二个请求也改不动
                .set(VhUser::getUsername, normalized));
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "该用户名已被占用");
        }
    }

    @Override
    @Transactional
    public void bindEmail(Long userId, String email) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        String normalized = email == null ? "" : email.trim().toLowerCase();
        if (!normalized.matches("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")) {
            throw new BizException("邮箱格式不正确");
        }
        VhUser holder = getOne(Wrappers.<VhUser>lambdaQuery().eq(VhUser::getEmail, normalized), false);
        if (holder != null && !holder.getId().equals(userId)) {
            throw new BizException(409, "该邮箱已绑定其他账号");
        }
        try {
            update(Wrappers.<VhUser>lambdaUpdate()
                .eq(VhUser::getId, userId)
                .set(VhUser::getEmail, normalized));
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "该邮箱已绑定其他账号");
        }
    }

    @Override
    @Transactional
    public void unbindEmail(Long userId) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        var bindings = bindingsOf(userId);
        // 解绑后必须还剩 username / 手机号 / 微信之一：什么都不剩的账号谁也登不进来
        if (!bindings.hasCredentialBesidesEmail()) {
            throw new BizException(409, "解绑后将没有任何登录方式，请先设置用户名或绑定微信");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getEmail, null));
    }

    @Override
    @Transactional
    public void unbindSelfWechat(Long userId) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        if (user.getWxUnionid() == null || user.getWxUnionid().isBlank()) {
            return; // 本来就没绑：幂等
        }
        var bindings = bindingsOf(userId);
        // 闸门收紧：微信是登录凭据，解绑必须用另一种「可验证」的凭据（邮箱 / 手机号）
        // 先通过验证码验证身份（验证码校验在控制器做）。只有 username 的账号没有验证通道，不能解绑
        if ((bindings.phone() == null || bindings.phone().isBlank())
            && (bindings.email() == null || bindings.email().isBlank())) {
            throw new BizException(409, "解绑微信前请先绑定邮箱或手机号（需要验证码验证身份）");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getWxUnionid, null));
    }

    /* ===== 注销账号 ===== */

    private static final Duration DELETION_COOLING = Duration.ofHours(24);

    @Override
    @Transactional
    public Date requestDeletion(Long userId) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        if (user.getDeleteAt() != null) {
            return user.getDeleteAt(); // 已在冷冻期：幂等，返回同一截止时间
        }
        // 管理员账号不许自助注销：后台至少要剩一个能登进来的管理员
        if (roleCodesByUser(List.of(userId)).getOrDefault(userId, List.of())
            .contains(BuiltInRole.ADMIN_CODE)) {
            throw new BizException(409, "管理员账号不支持自助注销，请联系其他管理员处理");
        }
        Date deleteAt = Date.from(java.time.Instant.now().plus(DELETION_COOLING));
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getDeleteAt, deleteAt));
        return deleteAt;
    }

    @Override
    @Transactional
    public void cancelDeletion(Long userId) {
        requireUser(userId);
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getDeleteAt, null));
    }

    /**
     * 物理删除过冷冻期的账号。不用逻辑删除：用户要求「注销即抹掉」，
     * 个人信息不残留。订单等交易记录一并删除——如后续有对账/合规诉求再改为匿名保留。
     */
    @Override
    @Transactional
    public int purgeDueDeletions() {
        List<VhUser> due = list(Wrappers.<VhUser>lambdaQuery()
            .isNotNull(VhUser::getDeleteAt)
            .le(VhUser::getDeleteAt, new Date()));
        for (VhUser user : due) {
            Long userId = user.getId();
            try {
                // 投递事件挂在投递记录下：先查出投递 ID 删事件，再删投递本身
                List<Long> applicationIds = applicationMapper.selectList(Wrappers
                        .<VhApplication>lambdaQuery().eq(VhApplication::getUserId, userId))
                    .stream().map(VhApplication::getId).toList();
                if (!applicationIds.isEmpty()) {
                    applicationEventMapper.delete(Wrappers.<VhApplicationEvent>lambdaQuery()
                        .in(VhApplicationEvent::getApplicationId, applicationIds));
                }
                applicationMapper.hardDeleteByUser(userId);
                // 简历是 PII：先删版本再删简历，都走物理 SQL（逻辑删会留下内容）
                resumeVersionMapper.hardDeleteByUser(userId);
                resumeMapper.hardDeleteByUser(userId);
                membershipMapper.hardDeleteByUser(userId);
                agentCreditMapper.hardDeleteByUser(userId);
                notificationMapper.hardDeleteByUser(userId);
                // 订单完整保留：交易记录不随账号注销消失，也不做匿名化（用户明确要求）
                // 本人上传的文件：OSS 对象 + 台账同步删；单个对象删不掉只记日志，不挡账号删除
                for (VhFile file : fileMapper.selectList(Wrappers.<VhFile>lambdaQuery()
                    .eq(VhFile::getUploaderId, userId))) {
                    try {
                        fileService.remove(file.getId());
                    } catch (Exception ex) {
                        log.warn("注销清理 OSS 对象失败，台账保留待重试: fileId={} cause={}",
                            file.getId(), ex.getMessage());
                    }
                }
                userRoleMapper.hardDeleteByUser(userId);
                // 最后删账号本体：全局 logic-delete-field 让 MP delete 变软删，必须走物理 SQL
                baseMapper.hardDeleteById(userId);
                // 登录态踢出：冷冻期后账号已不存在，会话不能再有效
                cn.dev33.satoken.stp.StpUtil.logout(userId);
                log.info("账号注销完成（物理删除，订单保留）: userId={}", userId);
            } catch (Exception ex) {
                // 单个账号失败不影响其他账号：下一轮任务会重试
                log.error("账号注销删除失败，留待下轮重试: userId={} cause={}", userId, ex.getMessage(), ex);
            }
        }
        return due.size();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /* ===== 手机号与密码 ===== */

    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("^.{8,64}$");


    @Override
    @Transactional
    public void bindPhone(Long userId, String phone) {
        requireUser(userId);
        String normalized = phone == null ? "" : phone.trim();
        if (!PHONE_PATTERN.matcher(normalized).matches()) {
            throw new BizException("手机号格式不正确");
        }
        VhUser holder = getOne(Wrappers.<VhUser>lambdaQuery().eq(VhUser::getPhone, normalized), false);
        if (holder != null && !holder.getId().equals(userId)) {
            throw new BizException(409, "该手机号已绑定其他账号");
        }
        try {
            update(Wrappers.<VhUser>lambdaUpdate()
                .eq(VhUser::getId, userId)
                .set(VhUser::getPhone, normalized));
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "该手机号已绑定其他账号");
        }
    }

    @Override
    @Transactional
    public void unbindPhone(Long userId) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        var bindings = bindingsOf(userId);
        if (!bindings.hasCredentialBesidesEmail()) {
            throw new BizException(409, "解绑后将没有任何登录方式，请先绑定邮箱或微信");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getPhone, null));
    }

    @Override
    @Transactional
    public void setPassword(Long userId, String newPassword) {
        requireUser(userId);
        if (newPassword == null || !PASSWORD_PATTERN.matcher(newPassword).matches()) {
            throw new BizException("密码长度 8-64 位");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getPassword, passwordEncoder.encode(newPassword)));
    }

    @Override
    @Transactional
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        VhUser user = getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        if (user.getPassword() == null || user.getPassword().isBlank()
            || oldPassword == null || !passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new BizException(401, "原密码不正确");
        }
        if (newPassword == null || !PASSWORD_PATTERN.matcher(newPassword).matches()) {
            throw new BizException("密码长度 8-64 位");
        }
        update(Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getPassword, passwordEncoder.encode(newPassword)));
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
