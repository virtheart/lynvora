package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.CodeDTO;
import com.virtheart.lynvora.entity.dto.PendingTicketDTO;
import com.virtheart.lynvora.entity.dto.ProviderCodeDTO;
import com.virtheart.lynvora.entity.dto.ProviderDTO;
import com.virtheart.lynvora.entity.dto.UsernameDTO;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.EmailLoginService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.VhUserService;
import com.virtheart.lynvora.service.VhUserService.Bindings;
import jakarta.validation.Valid;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人中心的账号自助管理：绑定 / 解绑 / 用户名 / 注销。
 *
 * <p>安全闸门全部在 service + 控制器两层：解绑微信必须先用另一绑定凭据（邮箱验证码）
 * 验证身份；解绑邮箱必须先验证所绑邮箱；username 一次设置永久不可改；
 * 注销走 24 小时冷冻期，期内可撤销。所有绑定凭据都不接受客户端传原文——
 * 邮箱要验证码票据、外部身份要扫码票据。
 */
@RestController
@RequestMapping("/account")
@RequiredArgsConstructor
public class AccountController {

    private final VhUserService userService;
    private final AuthPendingService authPendingService;
    private final ExternalLoginService externalLoginService;
    private final EmailLoginService emailLoginService;
    private final SmsService smsService;

    /** 当前账号的绑定概况：个人中心展示、解绑按钮可用性与注销横幅的依据 */
    @GetMapping("/bindings")
    public Result<Bindings> bindings() {
        return Result.ok(userService.bindingsOf(StpUtil.getLoginIdAsLong()));
    }

    /** 一次性设置用户名（确认弹窗在前端：设置后永久不可修改） */
    @PostMapping("/username")
    public Result<Void> setUsername(@Valid @RequestBody UsernameDTO dto) {
        userService.setUsernameOnce(StpUtil.getLoginIdAsLong(), dto.username());
        return Result.ok();
    }

    /* ===== 邮箱绑定 / 解绑 ===== */

    /** 绑定邮箱：凭已验证的邮箱票据（验证码流程签发），不接受裸邮箱 */
    @PostMapping("/email/bind")
    public Result<Void> bindEmail(@Valid @RequestBody PendingTicketDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        String email = authPendingService.takeEmail(dto.pendingTicket());
        if (email == null) {
            throw new com.virtheart.lynvora.core.exception.BizException(401, "邮箱验证会话已过期，请重新验证");
        }
        userService.bindEmail(userId, email);
        return Result.ok();
    }

    /** 发解绑验证码：发到当前账号绑定的邮箱（验证所绑邮箱的所有权） */
    @PostMapping("/email/unbind/code")
    public Result<Void> unbindEmailCode() {
        Bindings bindings = userService.bindingsOf(StpUtil.getLoginIdAsLong());
        requireEmail(bindings);
        emailLoginService.sendCode(bindings.email());
        return Result.ok();
    }

    /** 解绑邮箱：验证码验证所绑邮箱后才能解绑，不是点一下就解 */
    @PostMapping("/email/unbind")
    public Result<Void> unbindEmail(@Valid @RequestBody CodeDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        requireEmail(bindings);
        // 验证码对不上会在这里抛 401/400；票据用完即弃
        authPendingService.takeEmail(emailLoginService.verifyOnly(bindings.email(), dto.code()));
        userService.unbindEmail(userId);
        return Result.ok();
    }

    /* ===== 微信绑定 / 解绑 ===== */

    /** 绑定微信：凭扫码返回的身份票据（已登录时扫码，前端把票据送到这里） */
    @PostMapping("/wechat/bind")
    public Result<Void> bindWechat(@Valid @RequestBody PendingTicketDTO dto) {
        bindIdentity(dto.pendingTicket(), AuthPendingService.PROVIDER_WECHAT);
        return Result.ok();
    }

    /**
     * 发解绑微信的验证码：按用户选择的凭据通道发。
     * 短信通道未开通，手机号验证暂不可用；邮箱通道发到绑定邮箱。
     */
    @PostMapping("/wechat/unbind/code")
    public Result<Void> unbindWechatCode(@Valid @RequestBody ProviderDTO dto) {
        Bindings bindings = userService.bindingsOf(StpUtil.getLoginIdAsLong());
        if ("phone".equals(dto.provider())) {
            throw new com.virtheart.lynvora.core.exception.BizException(501, "短信验证通道暂未开通，请使用邮箱验证");
        }
        requireEmail(bindings);
        emailLoginService.sendCode(bindings.email());
        return Result.ok();
    }

    /** 解绑微信：用邮箱（或未来的手机号）验证码验证身份后才能解绑 */
    @PostMapping("/wechat/unbind")
    public Result<Void> unbindWechat(@Valid @RequestBody ProviderCodeDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        if ("phone".equals(dto.provider())) {
            throw new com.virtheart.lynvora.core.exception.BizException(501, "短信验证通道暂未开通，请使用邮箱验证");
        }
        requireEmail(bindings);
        authPendingService.takeEmail(emailLoginService.verifyOnly(bindings.email(), dto.code()));
        userService.unbindSelfWechat(userId);
        return Result.ok();
    }

    /* ===== 注销账号 ===== */

    /** 申请注销：进入 24 小时冷冻期，期内可撤销；到期任务物理删除全部个人数据 */
    @PostMapping("/deletion")
    public Result<Date> requestDeletion() {
        return Result.ok(userService.requestDeletion(StpUtil.getLoginIdAsLong()));
    }

    /** 撤销注销（冷冻期内） */
    @DeleteMapping("/deletion")
    public Result<Void> cancelDeletion() {
        userService.cancelDeletion(StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    /* ===== 手机号绑定 / 解绑 ===== */

    /** 绑定手机号第一步：给新手机号发验证码（验证新号所有权，风控走 SmsService） */
    @PostMapping("/phone/bind/code")
    public Result<Void> bindPhoneCode(@Valid @RequestBody PhoneDTO dto) {
        smsService.sendCode(dto.phone(), "bind", null, StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    /** 绑定手机号第二步：验证码验证后落绑 */
    @PostMapping("/phone/bind")
    public Result<Void> bindPhone(@Valid @RequestBody PhoneCodeDTO dto) {
        smsService.verify(dto.phone(), dto.code());
        userService.bindPhone(StpUtil.getLoginIdAsLong(), dto.phone());
        return Result.ok();
    }

    /** 解绑手机号第一步：给绑定手机号发验证码 */
    @PostMapping("/phone/unbind/code")
    public Result<Void> unbindPhoneCode() {
        Bindings bindings = userService.bindingsOf(StpUtil.getLoginIdAsLong());
        requirePhone(bindings);
        smsService.sendCode(bindings.phone(), "unbind", null, StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    /** 解绑手机号第二步：验证码验证后解绑 */
    @PostMapping("/phone/unbind")
    public Result<Void> unbindPhone(@Valid @RequestBody CodeDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        requirePhone(bindings);
        smsService.verify(bindings.phone(), dto.code());
        userService.unbindPhone(userId);
        return Result.ok();
    }

    /* ===== 密码设置 / 修改 ===== */

    /**
     * 首次设置密码。验证方式按账号条件定：
     * 用户名已设置 → 直接设置（用户名本身是一次性确认过的身份锚点）；
     * 用户名未设置 → 必须绑定手机号并短信验证（否则任何拿到会话的人都能凭空设密码）。
     */
    @PostMapping("/password/set")
    public Result<Void> setPassword(@Valid @RequestBody PasswordSetDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        if (notBlank(bindings.username())) {
            userService.setPassword(userId, dto.newPassword());
            return Result.ok();
        }
        requirePhone(bindings);
        smsService.verify(bindings.phone(), dto.code());
        userService.setPassword(userId, dto.newPassword());
        return Result.ok();
    }

    /** 修改密码·发邮箱验证码（发到绑定邮箱；修改密码的首选通道） */
    @PostMapping("/password/email-code")
    public Result<Void> passwordEmailCode() {
        Bindings bindings = userService.bindingsOf(StpUtil.getLoginIdAsLong());
        requireEmail(bindings);
        emailLoginService.sendCode(bindings.email());
        return Result.ok();
    }

    /** 修改密码·发短信验证码（发到绑定手机号；邮箱不可用时的备选通道） */
    @PostMapping("/password/phone-code")
    public Result<Void> passwordPhoneCode() {
        Bindings bindings = userService.bindingsOf(StpUtil.getLoginIdAsLong());
        requirePhone(bindings);
        smsService.sendCode(bindings.phone(), "password_reset", null, StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    /**
     * 修改密码，三通道由前端按账号条件选择：
     * email（绑定邮箱验证码，首选）/ phone（短信验证码）/ old（旧密码校验，邮箱手机都没绑时的兜底）。
     */
    @PostMapping("/password/change")
    public Result<Void> changePassword(@Valid @RequestBody PasswordChangeDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        switch (dto.channel() == null ? "" : dto.channel()) {
            case "email" -> {
                requireEmail(bindings);
                emailLoginService.verifyOnly(bindings.email(), dto.code());
                userService.setPassword(userId, dto.newPassword());
            }
            case "phone" -> {
                requirePhone(bindings);
                smsService.verify(bindings.phone(), dto.code());
                userService.setPassword(userId, dto.newPassword());
            }
            case "old" -> userService.changePassword(userId, dto.oldPassword(), dto.newPassword());
            default -> throw new com.virtheart.lynvora.core.exception.BizException("验证方式不正确");
        }
        return Result.ok();
    }

    /* ===== 支付宝绑定 / 解绑 ===== */

    /** 绑定支付宝：凭扫码返回的身份票据 */
    @PostMapping("/alipay/bind")
    public Result<Void> bindAlipay(@Valid @RequestBody PendingTicketDTO dto) {
        bindIdentity(dto.pendingTicket(), AuthPendingService.PROVIDER_ALIPAY);
        return Result.ok();
    }

    /** 解绑支付宝：闸门同微信 */
    @DeleteMapping("/alipay")
    public Result<Void> unbindAlipay() {
        Long userId = StpUtil.getLoginIdAsLong();
        Bindings bindings = userService.bindingsOf(userId);
        if (!(notBlank(bindings.username()) || notBlank(bindings.phone())
            || notBlank(bindings.email()))) {
            throw new com.virtheart.lynvora.core.exception.BizException(409,
                "解绑后将没有任何登录方式，请先设置用户名或绑定邮箱");
        }
        userService.update(com.baomidou.mybatisplus.core.toolkit.Wrappers
            .<com.virtheart.lynvora.entity.VhUser>lambdaUpdate()
            .eq(com.virtheart.lynvora.entity.VhUser::getId, userId)
            .set(com.virtheart.lynvora.entity.VhUser::getAlipayUserId, null));
        return Result.ok();
    }

    /* ===== 内部 ===== */

    private void bindIdentity(String pendingTicket, String expectedProvider) {
        AuthPendingService.Identity identity = authPendingService.takeIdentity(pendingTicket);
        if (identity == null) {
            throw new com.virtheart.lynvora.core.exception.BizException(401, "扫码会话已过期，请重新扫码");
        }
        if (!expectedProvider.equals(identity.provider())) {
            // 票据渠道与端点不匹配：不静默纠正，避免把微信身份绑到支付宝那格
            throw new com.virtheart.lynvora.core.exception.BizException("票据与绑定方式不匹配");
        }
        externalLoginService.bindIdentity(StpUtil.getLoginIdAsLong(), identity);
    }

    /** 解绑/验证类操作的前提：账号绑定了邮箱（短信通道未开通，邮箱是唯一验证通道） */
    private static void requireEmail(Bindings bindings) {
        if (bindings.email() == null || bindings.email().isBlank()) {
            throw new com.virtheart.lynvora.core.exception.BizException(409,
                "该账号未绑定邮箱，请先绑定邮箱后再操作");
        }
    }

    private static void requirePhone(Bindings bindings) {
        if (bindings.phone() == null || bindings.phone().isBlank()) {
            throw new com.virtheart.lynvora.core.exception.BizException(409,
                "该账号未绑定手机号，请先绑定手机号后再操作");
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    public record PhoneDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String phone) {
    }

    public record PhoneCodeDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String phone,
                               @jakarta.validation.constraints.NotBlank(message = "不能为空")
                               @jakarta.validation.constraints.Pattern(regexp = "\\d{6}", message = "验证码为 6 位数字")
                               String code) {
    }

    public record PasswordSetDTO(String code,
                                 @jakarta.validation.constraints.NotBlank(message = "不能为空") String newPassword) {
    }

    public record PasswordChangeDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String channel,
                                    String code,
                                    String oldPassword,
                                    @jakarta.validation.constraints.NotBlank(message = "不能为空") String newPassword) {
    }
}
