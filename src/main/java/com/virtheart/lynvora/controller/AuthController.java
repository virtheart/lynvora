package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.dto.LoginDTO;
import com.virtheart.lynvora.entity.dto.WechatTicketDTO;
import com.virtheart.lynvora.entity.vo.AuthMethodsVO;
import com.virtheart.lynvora.entity.vo.EmailLoginVO;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.entity.vo.WechatQrVO;
import com.virtheart.lynvora.service.AlipayLoginService;
import com.virtheart.lynvora.service.AuthIdentityService;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.AuthService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.EmailLoginService;
import com.virtheart.lynvora.service.PhoneLoginService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.WechatLoginService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录与登录态。这里只有路由与出入参，取数和校验全在 service。
 *
 * <p>Sa-Token 默认全部路径要登录，匿名口子逐个用 {@code @SaIgnore} 就近声明。
 */
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final WechatLoginService wechatLoginService;
    private final ExternalLoginService externalLoginService;
    private final AuthPendingService authPendingService;
    private final AlipayLoginService alipayLoginService;
    private final EmailLoginService emailLoginService;
    private final AuthIdentityService authIdentityService;
    private final PhoneLoginService phoneLoginService;
    private final SmsService smsService;
    private final com.virtheart.lynvora.service.ConfigService configService;
    private final com.virtheart.lynvora.service.VhUserService userService;

    @SaIgnore
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginDTO dto) {
        return Result.ok(authService.login(dto));
    }

    @GetMapping("/me")
    public Result<UserVO> me() {
        return Result.ok(authService.currentAccount());
    }

    @PostMapping("/logout")
    public Result<Void> logout() {
        authService.logout();
        return Result.ok();
    }

    @SaIgnore
    @GetMapping("/wechat/qrcode")
    public Result<WechatQrVO> wechatQrcode(@RequestParam(required = false) String returnTo) {
        return Result.ok(wechatLoginService.qrCode(returnTo));
    }

    /**
     * 微信授权回调。它是浏览器被 302 打到这里的，不是前端 fetch 调的，所以回的是跳转而不是 JSON。
     */
    @SaIgnore
    @GetMapping("/wechat/callback")
    public ResponseEntity<Void> wechatCallback(@RequestParam(required = false) String code,
        @RequestParam(required = false) String state) {
        return redirectAfterLogin(() -> wechatLoginService.authorizeCallback(code, state));
    }

    @SaIgnore
    @PostMapping("/wechat/exchange")
    public Result<LoginVO> wechatExchange(@Valid @RequestBody WechatTicketDTO dto) {
        return Result.ok(wechatLoginService.loginByTicket(dto.ticket()));
    }

    /* ===== 支付宝登录 ===== */

    /**
     * 授权跳转入口：浏览器 302 过去（整页跳转授权，页面上直接展示二维码）。
     */
    @SaIgnore
    @GetMapping("/alipay/authorize")
    public ResponseEntity<Void> alipayAuthorize(@RequestParam(required = false) String returnTo) {
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(URI.create(alipayLoginService.authorizeUrl(returnTo))).build();
    }

    /**
     * 支付宝授权回调：浏览器被 302 打到这里，回跳转而不是 JSON。
     *
     * <p>参数名是 {@code auth_code}（支付宝 OAuth 回跳的官方拼写，下划线）——
     * 曾经按驼峰读成 {@code authCode}，授权码明明带回来了却报「没有带回授权码」，
     * 支付宝登录从来没通过。相对路径 Location 在各部署同源可用。
     */
    @SaIgnore
    @GetMapping("/alipay/callback")
    public ResponseEntity<Void> alipayCallback(
        @RequestParam(value = "auth_code", required = false) String authCode,
        @RequestParam(required = false) String state) {
        return redirectAfterLogin(() -> alipayLoginService.handleCallback(authCode, state));
    }

    /**
     * 授权类回调的统一收尾。
     *
     * <p>成功：302 到 service 给的站内地址（带 ticket / pending_ticket）。
     * 失败：也 302，回登录页并带上原因——把一段 JSON 糊在用户脸上、还占着
     * 地址栏，不如回登录页给一句人话（前端读 loginError 展示）。
     */
    private ResponseEntity<Void> redirectAfterLogin(Supplier<String> successTarget) {
        try {
            return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(successTarget.get())).build();
        } catch (BizException ex) {
            String encoded = URLEncoder.encode(ex.getMessage(), StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("/login?loginError=" + encoded)).build();
        }
    }

    /** 支付宝登录是否可用（前端据此决定展示哪个登录方式） */
    @SaIgnore
    @GetMapping("/alipay/available")
    public Result<Boolean> alipayAvailable() {
        return Result.ok(alipayLoginService.available());
    }

    /* ===== 邮箱验证码登录 ===== */

    @SaIgnore
    @PostMapping("/email/code")
    public Result<Void> emailCode(@Valid @RequestBody EmailCodeRequestDTO dto) {
        emailLoginService.sendCode(dto.email());
        return Result.ok();
    }

    /**
     * 验证码登录：认得出账号直接返回 token；认不出返回 pendingTicket，
     * 前端据此弹「绑定现有账号 / 注册新账号」。
     */
    @SaIgnore
    @PostMapping("/email/login")
    public Result<EmailLoginVO> emailLogin(@Valid @RequestBody EmailLoginDTO dto) {
        EmailLoginService.LoginOutcome outcome = emailLoginService.login(dto.email(), dto.code());
        return Result.ok(new EmailLoginVO(outcome.login(), outcome.pendingTicket()));
    }

    /** 仅验证邮箱（不登录），给绑定流程签发待定票据 */
    @SaIgnore
    @PostMapping("/email/verify")
    public Result<String> emailVerify(@Valid @RequestBody EmailLoginDTO dto) {
        return Result.ok(emailLoginService.verifyOnly(dto.email(), dto.code()));
    }

    /** 用已验证的邮箱注册新账号并登录 */
    @SaIgnore
    @PostMapping("/email/register")
    public Result<LoginVO> emailRegister(@Valid @RequestBody EmailRegisterDTO dto) {
        return Result.ok(emailLoginService.register(dto.pendingTicket(), dto.nickname(),
            dto.inviteCode()));
    }

    /**
     * 绑定现有账号：扫码（微信/支付宝）带来的身份 + 已验证的邮箱，绑到邮箱所属账号并登录。
     *
     * <p>这是「邮箱不存在 → 扫码绑定现有账号」那条路的落点：两张待定票据在这里合流。
     */
    @SaIgnore
    @PostMapping("/identity/bind-to-email")
    public Result<LoginVO> bindToEmail(@Valid @RequestBody IdentityBindDTO dto) {
        return Result.ok(authIdentityService.bindIdentityToEmail(dto.identityPendingTicket(),
            dto.emailPendingTicket()));
    }

    /**
     * 用扫码身份直接注册新账号并登录（「不绑定，直接注册」那条路）。
     *
     * <p>不带邮箱：邮箱以后在个人中心验证后绑。
     */
    @SaIgnore
    @PostMapping("/identity/register")
    public Result<LoginVO> identityRegister(@Valid @RequestBody IdentityRegisterDTO dto) {
        AuthPendingService.Identity identity = authPendingService.takeIdentity(dto.pendingTicket());
        if (identity == null) {
            throw new com.virtheart.lynvora.core.exception.BizException(401, "扫码会话已过期，请重新扫码");
        }
        com.virtheart.lynvora.entity.VhUser user =
            externalLoginService.registerWithIdentity(identity, null, dto.nickname(), dto.inviteCode());
        return Result.ok(externalLoginService.loginAs(user.getId()));
    }

    /**
     * @param inviteCode 推广邀请码，可为 null；前端从落地页的 ?ref= 里带上来
     */
    public record IdentityRegisterDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空")
                                      String pendingTicket,
                                      String nickname,
                                      String inviteCode) {
    }

    /* ===== 登录方式开关（登录页据此渲染 tab） ===== */

    /**
     * 当前启用的登录方式。每个开关都在后台「系统配置 → auth」组里控制。
     * alipay 额外要求登录回调已配置——开关开了但没配置，前端也不展示。
     */
    @SaIgnore
    @GetMapping("/methods")
    public Result<AuthMethodsVO> methods() {
        boolean wechat = configService.getBool("auth.method.wechat", true)
            && wechatLoginServiceConfigured();
        boolean alipay = configService.getBool("auth.method.alipay", false) && alipayLoginService.available();
        boolean email = configService.getBool("auth.method.email_code", true);
        boolean phone = configService.getBool("auth.method.phone_code", false);
        boolean password = configService.getBool("auth.method.password", false);
        return Result.ok(new AuthMethodsVO(wechat, alipay, email, phone, password));
    }

    private boolean wechatLoginServiceConfigured() {
        try {
            return wechatLoginService.qrCode("/chat") != null;
        } catch (Exception ex) {
            return false;
        }
    }

    /* ===== 手机号短信验证码登录 ===== */

    /** 发送登录验证码（后台开关 + 风控全在 SmsService） */
    @SaIgnore
    @PostMapping("/phone/code")
    public Result<Void> phoneCode(@Valid @RequestBody PhoneCodeDTO dto,
                                  HttpServletRequest request) {
        requirePhoneLogin();
        phoneLoginService.sendCode(dto.phone(), "login", clientIpOf(request), null);
        return Result.ok();
    }

    /** 验证码登录：认得出账号直接返回 token；认不出返回 pendingTicket 让用户选 */
    @SaIgnore
    @PostMapping("/phone/login")
    public Result<EmailLoginVO> phoneLogin(@Valid @RequestBody PhoneLoginDTO dto,
                                           HttpServletRequest request) {
        requirePhoneLogin();
        PhoneLoginService.LoginOutcome outcome =
            phoneLoginService.login(dto.phone(), dto.code(), clientIpOf(request));
        return Result.ok(new EmailLoginVO(outcome.login(), outcome.pendingTicket()));
    }

    /** 用已验证的手机号注册新账号并登录 */
    @SaIgnore
    @PostMapping("/phone/register")
    public Result<LoginVO> phoneRegister(@Valid @RequestBody PhoneRegisterDTO dto) {
        requirePhoneLogin();
        return Result.ok(phoneLoginService.register(dto.pendingTicket(), dto.nickname(),
            dto.inviteCode()));
    }

    /** 仅验证手机号（不登录），给绑定流程签发待定票据 */
    @SaIgnore
    @PostMapping("/phone/verify")
    public Result<String> phoneVerify(@Valid @RequestBody PhoneLoginDTO dto,
                                      HttpServletRequest request) {
        requirePhoneLogin();
        return Result.ok(phoneLoginService.verifyOnly(dto.phone(), dto.code(), clientIpOf(request)));
    }

    /** 绑定现有账号：扫码身份 + 已验证手机号，绑到手机号所属账号并登录 */
    @SaIgnore
    @PostMapping("/identity/bind-to-phone")
    public Result<LoginVO> bindToPhone(@Valid @RequestBody IdentityBindPhoneDTO dto) {
        return Result.ok(authIdentityService.bindIdentityToPhone(dto.identityPendingTicket(),
            dto.phonePendingTicket()));
    }

    /** 忘记密码：手机号验证码验证后重置密码（要求账号绑定了该手机号） */
    @SaIgnore
    @PostMapping("/password/reset")
    public Result<Void> passwordReset(@Valid @RequestBody PasswordResetDTO dto) {
        requirePhoneLogin();
        // 直接校验验证码（verify 返回 void）：这里要的是手机号本身，不是待定票据
        smsService.verify(dto.phone(), dto.code());
        VhUser user = userService.getOne(com.baomidou.mybatisplus.core.toolkit.Wrappers
            .<VhUser>lambdaQuery().eq(VhUser::getPhone, dto.phone().trim()), false);
        if (user == null) {
            throw new com.virtheart.lynvora.core.exception.BizException(404, "该手机号未绑定任何账号");
        }
        userService.setPassword(user.getId(), dto.newPassword());
        return Result.ok();
    }

    private void requirePhoneLogin() {
        if (!configService.getBool("auth.method.phone_code", false)) {
            throw new com.virtheart.lynvora.core.exception.BizException(403, "手机号验证码登录未开启");
        }
    }

    private static String clientIpOf(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }

    /* ===== 请求体 ===== */

    public record EmailCodeRequestDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空")
                                      @jakarta.validation.constraints.Email(message = "邮箱格式不正确")
                                      String email) {
    }

    public record EmailLoginDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String email,
                                @jakarta.validation.constraints.NotBlank(message = "不能为空") String code) {
    }

    /** @param inviteCode 推广邀请码，可为 null */
    public record EmailRegisterDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String pendingTicket,
                                   String nickname,
                                   String inviteCode) {
    }

    public record IdentityBindDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String identityPendingTicket,
                                  @jakarta.validation.constraints.NotBlank(message = "不能为空") String emailPendingTicket) {
    }

    public record IdentityBindPhoneDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String identityPendingTicket,
                                       @jakarta.validation.constraints.NotBlank(message = "不能为空") String phonePendingTicket) {
    }

    public record PhoneCodeDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String phone,
                               @jakarta.validation.constraints.NotBlank(message = "不能为空") String scene) {
    }

    public record PhoneLoginDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String phone,
                                @jakarta.validation.constraints.NotBlank(message = "不能为空") String code) {
    }

    /** @param inviteCode 推广邀请码，可为 null */
    public record PhoneRegisterDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String pendingTicket,
                                   String nickname,
                                   String inviteCode) {
    }

    public record PasswordResetDTO(@jakarta.validation.constraints.NotBlank(message = "不能为空") String phone,
                                   @jakarta.validation.constraints.NotBlank(message = "不能为空") String code,
                                   @jakarta.validation.constraints.NotBlank(message = "不能为空") String newPassword) {
    }
}
