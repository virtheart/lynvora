package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.LoginDTO;
import com.virtheart.lynvora.entity.dto.WechatTicketDTO;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.entity.vo.WechatQrVO;
import com.virtheart.lynvora.service.AuthService;
import com.virtheart.lynvora.service.WechatLoginService;
import jakarta.validation.Valid;
import java.net.URI;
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
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(wechatLoginService.authorizeCallback(code, state))).build();
    }

    @SaIgnore
    @PostMapping("/wechat/exchange")
    public Result<LoginVO> wechatExchange(@Valid @RequestBody WechatTicketDTO dto) {
        return Result.ok(wechatLoginService.loginByTicket(dto.ticket()));
    }
}
