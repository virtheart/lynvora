package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.JobQuery;
import com.virtheart.lynvora.entity.vo.JobDetailVO;
import com.virtheart.lynvora.entity.vo.JobListVO;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.service.JobService;
import com.virtheart.lynvora.service.MembershipService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前台岗位库（公开接口）。
 *
 * <p>匿名可访问：岗位库是获客入口，不该先撞登录墙。可见范围由服务端按会员身份裁剪——
 * 未登录与已登录非会员拿到的都是「最新 20 条」，会员才是全量。
 *
 * <p>会员判定只看服务端的会话与会员表，客户端传任何身份参数都不会被采纳。
 */
@SaIgnore
@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;
    private final MembershipService membershipService;

    @GetMapping
    public Result<JobListVO> list(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) List<String> industry,
        @RequestParam(required = false) List<String> city,
        @RequestParam(required = false) List<String> education,
        @RequestParam(required = false) List<String> ownership,
        @RequestParam(required = false) Integer batchYear,
        @RequestParam(required = false) String batchSeason,
        @RequestParam(required = false, defaultValue = "listed") String sort,
        @RequestParam(required = false, defaultValue = "false") boolean hideClosed,
        @RequestParam(required = false, defaultValue = "1") long pageNum,
        @RequestParam(required = false, defaultValue = "24") long pageSize) {
        JobQuery query = new JobQuery(keyword, industry, city, education, ownership, batchYear, batchSeason,
            sort, hideClosed, pageNum, pageSize);
        return Result.ok(jobService.list(query, isMember()));
    }

    @GetMapping("/{id}")
    public Result<JobDetailVO> detail(@PathVariable Long id) {
        return Result.ok(jobService.detail(id, isMember()));
    }

    /** 会员态：没登录直接 false；登录了就查一次会员表，别让前端传个 member=true 就放行 */
    private boolean isMember() {
        if (!StpUtil.isLogin()) {
            return false;
        }
        MembershipVO membership = membershipService.current(StpUtil.getLoginIdAsLong());
        return membership != null && membership.active();
    }
}
