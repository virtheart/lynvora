package com.virtheart.lynvora.task;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.entity.VhOrderRefund;
import com.virtheart.lynvora.entity.vo.RefundVO;
import com.virtheart.lynvora.mapper.VhOrderRefundMapper;
import com.virtheart.lynvora.service.OrderAdminService;
import java.util.Date;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 退款状态自动推进：每 5 分钟把「处理中」的退款同步一次渠道。
 *
 * <p>微信退款是异步的（受理后返回 PROCESSING，钱到账要几分钟），而我们没有接退款结果回调，
 * 只能靠查询接口。没有这个任务时，运营不发话订单就一直停在 refunding：
 * 钱已经退了、权益却没回收，用户还能继续用会员。
 *
 * <p>只处理创建满 2 分钟的单（给渠道一点处理时间），每批 50 笔；
 * 单笔失败只记日志，不影响同一批里的其他退款。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundSyncTask {

    private final VhOrderRefundMapper refundMapper;
    private final OrderAdminService orderAdminService;

    @Scheduled(cron = "0 */5 * * * ?")
    public void syncPendingRefunds() {
        Date olderThan = new Date(System.currentTimeMillis() - 2 * 60 * 1000L);
        List<VhOrderRefund> pending = refundMapper.selectList(
            Wrappers.<VhOrderRefund>lambdaQuery()
                .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
                .lt(VhOrderRefund::getCreateTime, olderThan)
                .orderByAsc(VhOrderRefund::getId)
                .last("LIMIT 50"));
        if (pending.isEmpty()) {
            return;
        }
        int done = 0;
        for (VhOrderRefund refund : pending) {
            try {
                // 走代理调用，保留 syncRefund 上的事务边界（单笔退款要么全改要么全不改）
                RefundVO vo = orderAdminService.syncRefund(refund.getOrderNo(), null);
                if (vo != null && (VhOrderRefund.STATUS_SUCCESS.equals(vo.status())
                    || VhOrderRefund.STATUS_FAILED.equals(vo.status()))) {
                    done++;
                }
            } catch (Exception ex) {
                log.warn("自动同步退款失败: orderNo={} refundNo={} cause={}",
                    refund.getOrderNo(), refund.getRefundNo(), ex.getMessage());
            }
        }
        log.info("自动同步退款: 待处理={} 本次落定={}", pending.size(), done);
    }
}
