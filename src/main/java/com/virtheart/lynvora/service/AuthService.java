package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.LoginDTO;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;

/**
 * 账号密码登录与登录态。控制器只做参数搬运，校验、查库、发 token 都在这里。
 *
 * <p>微信扫码登录在 {@link WechatLoginService}，两条路径的差别不止一个接口。
 */
public interface AuthService {

    /**
     * 账号密码登录，成功后按设备类型建立会话。
     *
     * @param dto 账号、明文密码、设备类型
     * @return 一把 token 与它对应的人
     */
    LoginVO login(LoginDTO dto);

    /**
     * 当前登录者的账号本体，含启用中的角色码。
     */
    UserVO currentAccount();

    /**
     * 退出当前会话。
     */
    void logout();
}
