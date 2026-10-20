package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.DashboardVO;

/**
 * 后台仪表盘：一屏经营与内容健康。
 *
 * <p>没有任何汇总表与缓存表——所有数字都在请求时从业务表聚合。当前量级下
 * （万级用户、十万级消息）十几个 count 比维护一张会跟真相漂移的汇总表便宜得多。
 * 真到了需要缓存的那天，键就按 {@code days} 分，不要引入「每日 0 点跑批」的中间层。
 */
public interface DashboardService {

    /**
     * @param days 统计窗口天数，只接受 7 或 30（其他值按 7 处理）
     */
    DashboardVO overview(int days);
}
