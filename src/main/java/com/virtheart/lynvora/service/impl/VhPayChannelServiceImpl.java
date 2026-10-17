package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.entity.VhPayChannel;
import com.virtheart.lynvora.mapper.VhPayChannelMapper;
import com.virtheart.lynvora.service.VhPayChannelService;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VhPayChannelServiceImpl extends MPJBaseServiceImpl<VhPayChannelMapper, VhPayChannel>
    implements VhPayChannelService {

    @Override
    public Map<String, String> paramsOf(String channel) {
        Map<String, String> result = new HashMap<>();
        for (VhPayChannel row : list(Wrappers.<VhPayChannel>lambdaQuery()
            .eq(VhPayChannel::getChannel, channel)
            .orderByAsc(VhPayChannel::getSort))) {
            result.put(row.getCfgKey(), row.getCfgValue());
        }
        return result;
    }

    @Override
    public boolean enabled(String channel) {
        Map<String, String> params = paramsOf(channel);
        if (!"1".equals(params.get("enabled"))) {
            return false;
        }
        // 关键参数缺一项就不能下单：缺公钥验不了回调，缺私钥签不了名
        for (String key : REQUIRED) {
            String value = params.get(key);
            if (value == null || value.isBlank()) {
                return false;
            }
        }
        return true;
    }

    /** 支付宝渠道的必需项；微信渠道启用时再补它自己的一套 */
    private static final String[] REQUIRED = {"gateway", "app_id", "private_key", "alipay_public_key"};
}
