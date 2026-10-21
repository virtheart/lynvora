package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhApplication;
import java.util.List;

/**
 * 投递记录出参，字段与前端 types/progress.ts 的 Application 对齐。
 *
 * <p>没有独立的 stage 字段：当前阶段由前端按事件算（最后一条已发生事件），
 * 这样"排了一条未来的面试"不会被误算成已经面过。
 *
 * @param jobId           来源岗位，点进去还能看详情
 * @param resumeTitle     关联简历的标题快照；简历删除后仍保留，界面据此显示“简历已删除”
 * @param resumeAvailable 简历是否还在；false 时前端只展示标题快照，不再提供跳转
 */
public record ApplicationVO(Long id, String company, String role, String category, String city,
                           Long jobId, String announcementUrl, String applyUrl,
                           Long resumeId, Long resumeVersionId, String resumeTitle, boolean resumeAvailable,
                           List<ApplicationEventVO> events) {

    public static ApplicationVO of(VhApplication app, List<ApplicationEventVO> events, boolean resumeAvailable) {
        return new ApplicationVO(app.getId(), app.getCompany(), app.getRole(), app.getCategory(), app.getCity(),
            app.getPositionId(), app.getAnnouncementUrl(), app.getApplyUrl(),
            app.getResumeId(), app.getResumeVersionId(), app.getResumeTitle(), resumeAvailable, events);
    }
}
