package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhPayChannel;
import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.dto.PayChannelUpdateDTO;
import java.util.List;
import java.util.Map;

/**
 * 支付渠道参数（vh_pay_channel）。与系统配置分开：密钥更长、更敏感、更新节奏也不同。
 */
public interface VhPayChannelService extends MPJBaseService<VhPayChannel> {

    /** 一个渠道的全部参数；空值视为未配置 */
    Map<String, String> paramsOf(String channel);

    /** 渠道是否启用（enabled=1 且关键参数非空） */
    boolean enabled(String channel);

    /**
     * 批量更新一个渠道的参数。
     *
     * <p>secret 类型传空串表示「不修改」——后台打开再保存不该把密钥覆盖成空。
     */
    void updateChannelParams(String channel, List<PayChannelUpdateDTO> items);
}
