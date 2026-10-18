package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.VhPayChannel;
import com.virtheart.lynvora.entity.dto.PayChannelUpdateDTO;
import com.virtheart.lynvora.entity.vo.PayChannelItemVO;
import com.virtheart.lynvora.service.VhPayChannelService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 支付渠道参数管理（仅管理员）。
 *
 * <p>密钥类参数（valueType=secret）出参只报「是否已配置」，绝不下发值——
 * 密钥出了服务端就收不回来。更新时 secret 传空串表示「不修改」。
 */
@RestController
@RequestMapping("/pay/channel")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class PayChannelController {

    private final VhPayChannelService payChannelService;

    @GetMapping("/{channel}")
    public Result<List<PayChannelItemVO>> params(@PathVariable String channel) {
        List<PayChannelItemVO> items = payChannelService.lambdaQuery()
            .eq(VhPayChannel::getChannel, channel)
            .orderByAsc(VhPayChannel::getSort)
            .list()
            .stream()
            .map(PayChannelItemVO::of)
            .toList();
        return Result.ok(items);
    }

    /**
     * 批量更新一个渠道的参数。
     *
     * <p>secret 传空串 = 保持原值（后台每次打开再保存不该把密钥清掉）；
     * 传了新值才覆盖。未知参数键直接拒绝，防止拼错键还静默成功。
     */
    @PutMapping("/{channel}")
    public Result<Void> update(@PathVariable String channel,
                               @RequestBody List<@Valid PayChannelUpdateDTO> items) {
        payChannelService.updateChannelParams(channel, items);
        return Result.ok();
    }
}
