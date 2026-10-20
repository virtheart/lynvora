package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.entity.VhPayChannel;
import com.virtheart.lynvora.entity.dto.PayChannelUpdateDTO;
import com.virtheart.lynvora.mapper.VhPayChannelMapper;
import com.virtheart.lynvora.service.VhPayChannelService;
import java.util.HashMap;
import java.util.List;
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
    public void updateChannelParams(String channel, List<PayChannelUpdateDTO> items) {
        Map<String, VhPayChannel> rows = new HashMap<>();
        for (VhPayChannel row : list(Wrappers.<VhPayChannel>lambdaQuery()
            .eq(VhPayChannel::getChannel, channel))) {
            rows.put(row.getCfgKey(), row);
        }
        for (PayChannelUpdateDTO dto : items) {
            VhPayChannel row = rows.get(dto.cfgKey());
            if (row == null) {
                continue; // 未知键忽略：参数清单由种子定义，不接受运行时新增
            }
            String value = dto.cfgValue();
            if ("secret".equals(row.getValueType()) && (value == null || value.isBlank())) {
                continue; // 密钥留空 = 不修改
            }
            if (value == null || value.equals(row.getCfgValue())) {
                continue;
            }
            update(Wrappers.<VhPayChannel>lambdaUpdate()
                .eq(VhPayChannel::getId, row.getId())
                .set(VhPayChannel::getCfgValue, value));
        }
    }

    /** 各渠道的必需项：缺一项就不能下单——缺公钥验不了回调，缺私钥签不了名 */
    private static final Map<String, String[]> REQUIRED_BY_CHANNEL = Map.of(
        "alipay", new String[] {"gateway", "app_id", "private_key", "alipay_public_key"},
        // 微信按 APIv3 + 微信支付公钥模式：公钥 ID/公钥用于验应答与回调，serial_no 用于请求签名。
        // 键名与 V1__baseline 的种子保持一致：微信是 appid（不是 alipay 那种 app_id）
        "wechat", new String[] {"appid", "mch_id", "api_v3_key", "private_key", "serial_no",
            "public_key_id", "public_key", "notify_url"});

    @Override
    public boolean enabled(String channel) {
        Map<String, String> params = paramsOf(channel);
        if (!"1".equals(params.get("enabled"))) {
            return false;
        }
        String[] required = REQUIRED_BY_CHANNEL.get(channel);
        if (required == null) {
            return false;
        }
        for (String key : required) {
            String value = params.get(key);
            if (value == null || value.isBlank()) {
                return false;
            }
        }
        return true;
    }
}
