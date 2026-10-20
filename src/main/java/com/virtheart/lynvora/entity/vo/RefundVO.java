package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhOrderRefund;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 退款单出参：发起人、确认人、原因、渠道状态、失败原因都留给后台审计。
 *
 * @param status        系统内状态：processing / success / failed / cancelled
 * @param channelStatus 渠道原样状态：SUCCESS / PROCESSING / CLOSED / ABNORMAL，手工确认时为 MANUAL
 * @param errorMsg      渠道失败原因；成功时为 null
 */
public record RefundVO(String refundNo, BigDecimal amount, String reason, String status,
                       String channelStatus, String channelRefundId, String errorMsg, Integer attempts,
                       Long requestOperatorId, Long confirmOperatorId, String channelRefundNo,
                       Date finishTime, Date channelTime, Date createTime) {

    public static RefundVO of(VhOrderRefund refund) {
        if (refund == null) {
            return null;
        }
        return new RefundVO(refund.getRefundNo(), refund.getAmount(), refund.getReason(),
            refund.getStatus(), refund.getChannelStatus(), refund.getChannelRefundId(),
            refund.getErrorMsg(), refund.getAttempts(), refund.getRequestOperatorId(),
            refund.getConfirmOperatorId(), refund.getChannelRefundNo(), refund.getFinishTime(),
            refund.getChannelTime(), refund.getCreateTime());
    }
}
