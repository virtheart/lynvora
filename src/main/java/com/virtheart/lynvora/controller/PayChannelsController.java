package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.PayChannelVO;
import com.virtheart.lynvora.service.OrderService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 支付渠道的公开信息（匿名可查）。
 *
 * <p>单独一个控制器而不是挂在需要登录的订单控制器上：Sa-Token 的类级鉴权注解
 * 会盖过方法级 @SaIgnore，混在一起这个端点就 Anonymous 不了。
 *
 * <p>只暴露「支持哪些支付方式」——密钥、商户资料一律不出现在这里。
 */
@RestController
@RequestMapping("/pay/channels")
@RequiredArgsConstructor
public class PayChannelsController {

    private final OrderService orderService;

    @SaIgnore
    @GetMapping
    public Result<List<PayChannelVO>> list() {
        return Result.ok(orderService.availableChannels());
    }
}
