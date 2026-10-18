package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.UserVO;
import java.util.Date;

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

    /* ===== 自助账号安全（/account 端点的实现）===== */

    /**
     * 当前账号的绑定信息：哪些登录凭据已就位。
     *
     * <p>解绑闸门、个人中心展示都用它，一处口径别处不重复判断。
     */
    Bindings bindingsOf(Long userId);

    /**
     * 一次性设置 username。
     *
     * <p>规则：账号的 username 一旦设置就永久不可改（防钓百示弱、防冒充，
     * 也是对外身份锚点）。已设置时抛 409；格式 3-32 位字母数字 _ -。
     */
    void setUsernameOnce(Long userId, String username);

    /** 绑定邮箱。邮箱被别的账号占用时 409（唯一索引兜底并发） */
    void bindEmail(Long userId, String email);

    /**
     * 解绑邮箱。
     *
     * <p>安全闸门：解绑后账号必须至少还剩一种登录凭据（username / 手机号 / 微信）。
     * 什么都不剩的账号等于丢了钥匙，谁也进不去。验证码校验由控制器先做（验证所绑邮箱）。
     */
    void unbindEmail(Long userId);

    /**
     * 自助解绑微信（管理员那套 {@link #unbindWechat} 不做闸门，这里是用户自助入口）。
     *
     * <p>安全闸门：账号必须绑定了邮箱或手机号之一（验证码验证由控制器先做——
     * 微信是「凭据」，解绑它必须用另一种已验证的凭据证明身份；只有 username 的账号
     * 没有可验证的通道，不能解绑）。
     */
    void unbindSelfWechat(Long userId);

    /**
     * 申请注销：记下冷冻期截止时间（24 小时后），期间可撤销；到期由任务物理删除。
     * 管理员账号不支持自助注销（避免把后台唯一钥匙注销掉）。
     */
    Date requestDeletion(Long userId);

    /** 撤销注销申请，冷冻期内随时可反悔 */
    void cancelDeletion(Long userId);

    /**
     * 物理删除已过冷冻期的账号及其全部个人数据（用户、角色关联、会员、额度、
     * 通知、订单、投递记录、头像文件记录）。微信/支付宝登录态一并踢出。
     *
     * @return 本次删除的账号数
     */
    int purgeDueDeletions();

    /* ===== 手机号与密码 ===== */

    /** 绑定手机号。手机号被别的账号占用时 409（唯一索引兜底并发） */
    void bindPhone(Long userId, String phone);

    /**
     * 解绑手机号。安全闸门：解绑后账号必须至少还剩一种登录凭据
     * （username / 邮箱 / 微信）。验证码校验由控制器先做（验证所绑手机号）。
     */
    void unbindPhone(Long userId);

    /** 设置/重置密码（调用方先完成短信验证码校验）。8-64 位 */
    void setPassword(Long userId, String newPassword);

    /** 修改密码：校验旧密码后再改（个人中心已设密码场景） */
    void changePassword(Long userId, String oldPassword, String newPassword);

    /**
     * 账号绑定概况：手机号 / 邮箱 / username / 微信是否已绑定。
     *
     * @param deleteAt    注销冷冻期截止时间；null = 未申请注销
     * @param passwordSet 是否已设置密码（决定个人中心显示「设置密码」还是「修改密码」）
     */
    record Bindings(String username, String email, String phone, boolean wxBound,
                    Date deleteAt, boolean passwordSet) {

        /** 是否至少还有一种登录凭据（不含微信） */
        public boolean hasCredentialBesidesWechat() {
            return (username != null && !username.isBlank())
                || (phone != null && !phone.isBlank())
                || (email != null && !email.isBlank());
        }

        /** 是否至少还有一种登录凭据（不含邮箱） */
        public boolean hasCredentialBesidesEmail() {
            return (username != null && !username.isBlank())
                || (phone != null && !phone.isBlank())
                || wxBound;
        }

        /** 是否有可用于验证码验证的凭据（短信通道未开通，目前只有邮箱） */
        public boolean hasVerifiableCredential() {
            return email != null && !email.isBlank();
        }
    }
}
