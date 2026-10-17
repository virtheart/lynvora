package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.ConfigUpdateDTO;
import com.virtheart.lynvora.entity.vo.ConfigItemVO;
import java.util.List;
import java.util.Map;

/**
 * 系统配置的读写。
 *
 * <p>不缓存：配置改动要立刻生效，而 MySQL 上的单行读足够便宜。
 * 真要压这一下，也得先解决多实例间的失效广播，否则改了配置只有一台机器知道。
 */
public interface ConfigService {

    /** 单键取值，不存在返回 null */
    String get(String key);

    /** 单键取值，不存在或为空返回默认值 */
    String get(String key, String fallback);

    int getInt(String key, int fallback);

    boolean getBool(String key, boolean fallback);

    /** 一次取一组，避免发一封信查八次库 */
    Map<String, String> group(String group);

    /** 后台列表：secret 类型不出值，只报是否已配置 */
    List<ConfigItemVO> listAll();

    /** 批量更新；未知键直接拒绝，免得写成 typo 还静默成功 */
    void updateBatch(List<ConfigUpdateDTO> items);
}
