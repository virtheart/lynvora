package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.PartnerPayoutDTO;
import com.virtheart.lynvora.entity.vo.AdminPayoutVO;
import com.virtheart.lynvora.entity.vo.CommissionAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerCommissionVO;
import com.virtheart.lynvora.entity.vo.PartnerPayoutVO;
import com.virtheart.lynvora.entity.vo.PartnerProfileVO;
import com.virtheart.lynvora.service.PartnerService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 推广伙伴：C 端面板 + 后台管理。
 *
 * <p>个人面板要登录才有意义（邀请码跟账号绑定）；后台接口逐个方法挂 {@code @SaCheckRole(admin)}，
 * 不用另开一个 AdminPartnerController——同一份领域服务，前缀分开就够清楚了。
 */
@RestController
@RequestMapping("/partner")
@RequiredArgsConstructor
@SaCheckLogin
public class PartnerController {

    private final PartnerService partnerService;

    /** 我的推广面板：邀请码、等级、邀请数、佣金汇总 */
    @GetMapping("/profile")
    public Result<PartnerProfileVO> profile() {
        return Result.ok(partnerService.profile(StpUtil.getLoginIdAsLong()));
    }

    /** 我的佣金流水 */
    @GetMapping("/commissions")
    public Result<List<PartnerCommissionVO>> commissions(
        @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(partnerService.commissions(StpUtil.getLoginIdAsLong(), limit));
    }

    /** 我的提现记录 */
    @GetMapping("/payouts")
    public Result<List<PartnerPayoutVO>> payouts(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(partnerService.payouts(StpUtil.getLoginIdAsLong(), limit));
    }

    /** 发起提现：金额不超过可提现余额，同一时间只允许一笔待打款 */
    @PostMapping("/payouts")
    public Result<PartnerPayoutVO> requestPayout(@RequestBody PartnerPayoutDTO dto) {
        return Result.ok(partnerService.requestPayout(StpUtil.getLoginIdAsLong(), dto));
    }

    /* ===== 后台 ===== */

    /** 伙伴列表：keyword 匹配昵称 / 登录名 / 邀请码 */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @GetMapping("/admin/page")
    public Result<PageResult<PartnerAdminVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                   @RequestParam(defaultValue = "20") long pageSize,
                                                   @RequestParam(required = false) String keyword) {
        return Result.ok(partnerService.page(keyword, pageNum, pageSize));
    }

    /** 佣金流水：status 过滤 pending / settled / reversed */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @GetMapping("/admin/commissions")
    public Result<PageResult<CommissionAdminVO>> commissions(
        @RequestParam(defaultValue = "1") long pageNum,
        @RequestParam(defaultValue = "20") long pageSize,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String keyword) {
        return Result.ok(partnerService.pageCommissions(status, keyword, pageNum, pageSize));
    }

    /** 批量结算：只把 pending 的行置为 settled，重复提交无副作用 */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PostMapping("/admin/commissions/settle")
    public Result<Void> settle(@RequestBody SettleDTO dto) {
        partnerService.settle(dto.ids());
        return Result.ok();
    }

    /** 提现台账：status 过滤 pending / paid / rejected */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @GetMapping("/admin/payouts")
    public Result<PageResult<AdminPayoutVO>> pagePayouts(@RequestParam(defaultValue = "1") long pageNum,
                                                         @RequestParam(defaultValue = "20") long pageSize,
                                                         @RequestParam(required = false) String status,
                                                         @RequestParam(required = false) String keyword) {
        return Result.ok(partnerService.pagePayouts(status, keyword, pageNum, pageSize));
    }

    /** 标记已打款：运营在支付宝/微信/银行完成转账后回填 */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PostMapping("/admin/payouts/{id}/paid")
    public Result<Void> markPayoutPaid(@PathVariable Long id) {
        partnerService.markPayoutPaid(id, StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    /** 驳回提现：金额回到可提现余额 */
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    @PostMapping("/admin/payouts/{id}/reject")
    public Result<Void> rejectPayout(@PathVariable Long id, @RequestBody RejectDTO dto) {
        partnerService.rejectPayout(id, StpUtil.getLoginIdAsLong(), dto.reason());
        return Result.ok();
    }

    public record RejectDTO(String reason) {

    }

    public record SettleDTO(List<Long> ids) {

    }
}
