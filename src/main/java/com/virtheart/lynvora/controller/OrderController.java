package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.dto.CreateOrderDTO;
import com.virtheart.lynvora.entity.dto.OrderCreateVO;
import com.virtheart.lynvora.entity.vo.OrderVO;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下单与订单查询（需登录）。
 *
 * <p>支付表单 HTML 由服务端用官方 SDK 的 pageExecute 生成，前端渲染并自动提交——
 * 那是表单不是 URL，直接 location.href 会看到一串参数而不是收银台。
 */
@RestController
@RequestMapping("/order")
@RequiredArgsConstructor
@SaCheckLogin
public class OrderController {

    private final OrderService orderService;
    private final AlipayService alipayService;

    /**
     * 创建订单并取支付表单。
     *
     * @param scene pc / wap；不传则按 User-Agent 判断（手机浏览器走 H5）
     */
    @PostMapping
    public Result<OrderCreateVO> create(@Valid @RequestBody CreateOrderDTO dto,
                                        HttpServletRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        VhOrder order = orderService.create(userId, dto);
        String scene = dto.sceneOrDefault(mobileOf(request) ? "wap" : "pc");
        String subject = subjectOf(order);
        String html = alipayService.pagePay(order, subject, scene);
        return Result.ok(new OrderCreateVO(
            com.virtheart.lynvora.entity.vo.OrderVO.of(order), html));
    }

    @GetMapping
    public Result<List<OrderVO>> mine() {
        return Result.ok(orderService.mine(StpUtil.getLoginIdAsLong()));
    }

    /** 轮询支付结果：pending 超时的订单会触发一次渠道查询兜底 */
    @GetMapping("/{orderNo}")
    public Result<OrderVO> get(@PathVariable String orderNo) {
        return Result.ok(orderService.getForUser(StpUtil.getLoginIdAsLong(), orderNo));
    }

    private static boolean mobileOf(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        if (ua == null) {
            return false;
        }
        String lower = ua.toLowerCase(Locale.ROOT);
        return lower.contains("mobile") || lower.contains("android") || lower.contains("iphone");
    }

    private static String subjectOf(VhOrder order) {
        return "membership".equals(order.getKind())
            ? "Lynvora 会员"
            : "Lynvora Agent 额度 " + (order.getCredits() == null ? 0 : order.getCredits()) + " Credits";
    }
}
