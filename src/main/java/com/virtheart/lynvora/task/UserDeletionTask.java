package com.virtheart.lynvora.task;

import com.virtheart.lynvora.service.VhUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 账号注销清理：冷冻期（24 小时）届满后物理删除账号与全部个人数据。
 *
 * <p>删除是幂等的：失败的账号留在下轮重试，不会因为一次异常丢删。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserDeletionTask {

    private final VhUserService userService;

    /** 每 10 分钟扫一轮到期的注销申请 */
    @Scheduled(cron = "0 */10 * * * ?")
    public void purgeDueDeletions() {
        int purged = userService.purgeDueDeletions();
        if (purged > 0) {
            log.info("注销清理完成: 本轮物理删除 {} 个账号", purged);
        }
    }
}
