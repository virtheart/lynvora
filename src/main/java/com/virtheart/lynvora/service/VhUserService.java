package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.UserVO;

public interface VhUserService extends MPJBaseService<VhUser> {

    /**
     * 账号分页：keyword 同时匹配昵称与登录名，空则不过滤。
     *
     * <p>每行带启用中的角色码——用户管理页要按角色判断"这行能不能动"，不该让前端再逐行问一次。
     */
    PageResult<UserVO> pageUsers(String keyword, long pageNum, long pageSize);

    /** 启用/禁用账号。禁用不删除，也不动登录态以外的东西 */
    void setEnabled(Long userId, boolean enabled);

    /** 授予角色。重复授予是幂等的，不报错 */
    void grantRole(Long userId, Long roleId);

    /**
     * 按角色码授予，给"注册时挂默认角色"这类不持有角色 ID 的调用方用。
     *
     * <p>角色不存在或已禁用时只记日志跳过：基础角色缺失不该挡登录。
     */
    void grantRoleByCode(Long userId, String code);

    /** 撤销角色。撤销不删除角色本身，只把关联置为已删 */
    void revokeRole(Long userId, Long roleId);

    /**
     * 绑定微信。规则：一个微信只能属于一个账号。
     *
     * <p>登录建号走的是"按 unionid 找人、找不到才建"，天然不会重复；但以后加了
     * 账号密码注册 + 自助绑定微信，就得有一个统一的写入口来查重，不能各写一遍。
     *
     * <p>冲突分三种：这个微信已属于别的账号、这个账号已绑了别的微信、并发/软删账号占着唯一索引。
     * 前两种给 409 并说明怎么解，第三种由库的唯一索引兜底。
     *
     * @param unionId 微信 unionid，前后空白会被去掉
     */
    void bindWechat(Long userId, String unionId);

    /** 解绑微信。解绑后这个微信才能去绑别的账号，账号也能换绑 */
    void unbindWechat(Long userId);
}
