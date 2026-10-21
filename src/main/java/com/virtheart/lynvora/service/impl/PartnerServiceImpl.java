package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhPartner;
import com.virtheart.lynvora.entity.VhPartnerCommission;
import com.virtheart.lynvora.entity.VhPartnerPayout;
import com.virtheart.lynvora.entity.VhPartnerReferral;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.dto.PartnerPayoutDTO;
import com.virtheart.lynvora.entity.vo.AdminPayoutVO;
import com.virtheart.lynvora.entity.vo.CommissionAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerAdminVO;
import com.virtheart.lynvora.entity.vo.PartnerCommissionVO;
import com.virtheart.lynvora.entity.vo.PartnerPayoutVO;
import com.virtheart.lynvora.entity.vo.PartnerProfileVO;
import com.virtheart.lynvora.mapper.VhPartnerCommissionMapper;
import com.virtheart.lynvora.mapper.VhPartnerPayoutMapper;
import com.virtheart.lynvora.mapper.VhPartnerMapper;
import com.virtheart.lynvora.mapper.VhPartnerReferralMapper;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.VhUserService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 推广伙伴：发码、归因、计佣。
 *
 * <p>等级不落库，按「累计有效邀请数」实时算。落库就要在注册、退款、后台改数据时
 * 各维护一遍，迟早对不上；这里每次读都重新数，代价只是一个 count。
 *
 * <p>返佣比例随等级变化，但流水里存的是**下单那一刻的费率快照**——
 * 后续升级或调价不会改写历史佣金。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PartnerServiceImpl extends MPJBaseServiceImpl<VhPartnerMapper, VhPartner>
    implements PartnerService {

    /** 与前端展示一致：去掉 I/L/O/U，口头报码、手抄不容易错 */
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int CODE_LENGTH = 6;
    private static final int MAX_CODE_RETRY = 8;

    private static final String STATUS_PENDING = VhPartnerCommission.STATUS_PENDING;
    private static final String STATUS_SETTLED = VhPartnerCommission.STATUS_SETTLED;
    private static final String STATUS_REVERSED = VhPartnerCommission.STATUS_REVERSED;

    private static final int LEDGER_LIMIT = 20;

    /** 单笔最低提现：太低会让运营的转账成本超过金额本身 */
    private static final BigDecimal MIN_PAYOUT = new BigDecimal("20.00");

    private final SecureRandom random = new SecureRandom();

    private final VhPartnerReferralMapper referralMapper;
    private final VhPartnerCommissionMapper commissionMapper;
    private final VhPartnerPayoutMapper payoutMapper;
    private final VhUserService userService;

    private record Level(int level, String name, int minInvites, BigDecimal rate) {

    }

    /** 门槛从低到高排：升级只升不降 */
    private static final List<Level> LEVELS = List.of(
        new Level(1, "推广达人", 0, new BigDecimal("0.20")),
        new Level(2, "金牌伙伴", 10, new BigDecimal("0.25")),
        new Level(3, "城市合伙人", 50, new BigDecimal("0.30")));

    @Override
    public PartnerProfileVO profile(Long userId) {
        VhPartner partner = ensurePartner(userId);
        int invites = countInvites(userId);
        Level level = levelOf(invites);
        BigDecimal pending = sumCommission(userId, STATUS_PENDING);
        BigDecimal settled = sumCommission(userId, STATUS_SETTLED);
        BigDecimal withdrawn = sumPayout(userId, List.of(VhPartnerPayout.STATUS_PAID));
        BigDecimal reserved = sumPayout(userId,
            List.of(VhPartnerPayout.STATUS_PENDING, VhPartnerPayout.STATUS_PAID));
        BigDecimal available = settled.subtract(reserved).max(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP);
        return new PartnerProfileVO(partner.getInviteCode(), level.level(), level.name(), level.rate(),
            nextLevelGap(invites), invites, pending, settled, pending.add(settled), available,
            withdrawn, MIN_PAYOUT);
    }

    @Override
    public List<PartnerCommissionVO> commissions(Long userId, int limit) {
        int size = limit <= 0 ? LEDGER_LIMIT : Math.min(limit, 50);
        return commissionMapper.selectList(Wrappers.<VhPartnerCommission>lambdaQuery()
                .eq(VhPartnerCommission::getPartnerId, userId)
                .orderByDesc(VhPartnerCommission::getCreateTime)
                .orderByDesc(VhPartnerCommission::getId)
                .last("LIMIT " + size))
            .stream()
            .map(item -> new PartnerCommissionVO(item.getId(), item.getOrderNo(), item.getOrderKind(),
                item.getOrderAmount(), item.getRate(), item.getAmount(), item.getStatus(),
                item.getSettleTime(), item.getCreateTime()))
            .toList();
    }

    @Override
    public void bindInviter(Long inviteeId, String inviteCode, String source) {
        if (inviteeId == null || inviteCode == null || inviteCode.isBlank()) {
            return;
        }
        String code = inviteCode.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[0-9A-Z]{6}")) {
            return;
        }
        VhPartner partner = getOne(Wrappers.<VhPartner>lambdaQuery()
            .eq(VhPartner::getInviteCode, code)
            .eq(VhPartner::getStatus, 1), false);
        if (partner == null) {
            log.info("邀请码无效，忽略归因: code={} invitee={}", code, inviteeId);
            return;
        }
        if (partner.getUserId().equals(inviteeId)) {
            log.info("自邀，忽略归因: userId={}", inviteeId);
            return;
        }
        Long exists = referralMapper.selectCount(Wrappers.<VhPartnerReferral>lambdaQuery()
            .eq(VhPartnerReferral::getInviteeId, inviteeId));
        if (exists != null && exists > 0) {
            return;
        }
        VhPartnerReferral referral = new VhPartnerReferral();
        referral.setInviterId(partner.getUserId());
        referral.setInviteeId(inviteeId);
        referral.setInviteCode(code);
        referral.setSource(source == null || source.isBlank() ? "web" : source.trim());
        try {
            referralMapper.insert(referral);
            log.info("推广归因建立: inviter={} invitee={} code={}", partner.getUserId(), inviteeId, code);
        } catch (DuplicateKeyException ex) {
            // 并发注册：唯一索引已经保证只有一条，这里认输不报错
            log.info("并发归因，保留首条: invitee={}", inviteeId);
        }
    }

    @Override
    public void recordMembershipCommission(VhOrder order) {
        if (order == null || !"membership".equals(order.getKind()) || order.getAmountYuan() == null
            || "gift".equals(order.getChannel())) {
            // 赠送不是成交：0 元订单不该产生佣金，哪怕将来有金额调整也不进推广口径
            return;
        }
        VhPartnerReferral referral = referralMapper.selectOne(Wrappers.<VhPartnerReferral>lambdaQuery()
            .eq(VhPartnerReferral::getInviteeId, order.getUserId()), false);
        if (referral == null) {
            return;
        }
        Level level = levelOf(countInvites(referral.getInviterId()));
        BigDecimal amount = order.getAmountYuan().multiply(level.rate())
            .setScale(2, RoundingMode.HALF_UP);
        VhPartnerCommission commission = new VhPartnerCommission();
        commission.setPartnerId(referral.getInviterId());
        commission.setOrderNo(order.getOrderNo());
        commission.setBuyerId(order.getUserId());
        commission.setOrderKind(order.getKind());
        commission.setOrderAmount(order.getAmountYuan());
        commission.setRate(level.rate());
        commission.setAmount(amount);
        commission.setStatus(STATUS_PENDING);
        try {
            commissionMapper.insert(commission);
            log.info("推广佣金入账: partner={} orderNo={} amount={}", referral.getInviterId(),
                order.getOrderNo(), amount);
        } catch (DuplicateKeyException ex) {
            // 回调重放 / 主动查询补发货：订单号唯一，只计一次
            log.info("佣金已存在，跳过: orderNo={}", order.getOrderNo());
        }
    }

    @Override
    @Transactional
    public void reverseCommission(String orderNo, String note) {
        commissionMapper.update(null, Wrappers.<VhPartnerCommission>lambdaUpdate()
            .eq(VhPartnerCommission::getOrderNo, orderNo)
            .in(VhPartnerCommission::getStatus, STATUS_PENDING, STATUS_SETTLED)
            .set(VhPartnerCommission::getStatus, STATUS_REVERSED)
            .set(VhPartnerCommission::getReverseNote, note));
    }

    @Override
    public PageResult<PartnerAdminVO> page(String keyword, long pageNum, long pageSize) {
        String kw = keyword == null ? "" : keyword.trim();
        Page<VhPartner> page = new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize));
        var query = Wrappers.<VhPartner>lambdaQuery().orderByDesc(VhPartner::getCreateTime);
        if (!kw.isBlank()) {
            List<Long> userIds = matchingUserIds(kw);
            query.and(wrapper -> {
                if (!userIds.isEmpty()) {
                    wrapper.in(VhPartner::getUserId, userIds).or();
                }
                wrapper.like(VhPartner::getInviteCode, kw.toUpperCase(Locale.ROOT));
            });
        }
        var result = page(page, query);
        Map<Long, VhUser> users = usersOf(result.getRecords().stream().map(VhPartner::getUserId).toList());
        List<PartnerAdminVO> rows = result.getRecords().stream().map(partner -> {
            int invites = countInvites(partner.getUserId());
            BigDecimal pending = sumCommission(partner.getUserId(), STATUS_PENDING);
            BigDecimal settled = sumCommission(partner.getUserId(), STATUS_SETTLED);
            VhUser user = users.get(partner.getUserId());
            return new PartnerAdminVO(partner.getUserId(), user == null ? "已注销" : user.getNickname(),
                partner.getInviteCode(), partner.getStatus(), invites, pending, settled,
                pending.add(settled), partner.getCreateTime());
        }).toList();
        return PageResult.of(result, rows);
    }

    @Override
    public PageResult<CommissionAdminVO> pageCommissions(String status, String keyword, long pageNum,
                                                          long pageSize) {
        String kw = keyword == null ? "" : keyword.trim();
        Page<VhPartnerCommission> page = new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize));
        var query = Wrappers.<VhPartnerCommission>lambdaQuery()
            .orderByDesc(VhPartnerCommission::getCreateTime)
            .orderByDesc(VhPartnerCommission::getId);
        if (status != null && !status.isBlank()) {
            query.eq(VhPartnerCommission::getStatus, status.trim());
        }
        if (!kw.isBlank()) {
            List<Long> userIds = matchingUserIds(kw);
            query.and(wrapper -> {
                wrapper.like(VhPartnerCommission::getOrderNo, kw);
                if (!userIds.isEmpty()) {
                    wrapper.or().in(VhPartnerCommission::getPartnerId, userIds)
                        .or().in(VhPartnerCommission::getBuyerId, userIds);
                }
            });
        }
        var result = commissionMapper.selectPage(page, query);
        Map<Long, VhUser> users = usersOf(result.getRecords().stream()
            .flatMap(item -> java.util.stream.Stream.of(item.getPartnerId(), item.getBuyerId()))
            .toList());
        Map<Long, String> codes = partnerCodesOf(result.getRecords().stream()
            .map(VhPartnerCommission::getPartnerId).toList());
        List<CommissionAdminVO> rows = result.getRecords().stream()
            .map(item -> new CommissionAdminVO(item.getId(), codes.get(item.getPartnerId()),
                nickname(users, item.getPartnerId()), nickname(users, item.getBuyerId()),
                item.getOrderNo(), item.getOrderKind(), item.getOrderAmount(), item.getRate(),
                item.getAmount(), item.getStatus(), item.getSettleTime(), item.getCreateTime()))
            .toList();
        return PageResult.of(result, rows);
    }

    @Override
    public BigDecimal availableAmount(Long partnerId) {
        BigDecimal settled = sumCommission(partnerId, STATUS_SETTLED);
        BigDecimal reserved = sumPayout(partnerId,
            List.of(VhPartnerPayout.STATUS_PENDING, VhPartnerPayout.STATUS_PAID));
        return settled.subtract(reserved).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public List<PartnerPayoutVO> payouts(Long userId, int limit) {
        int size = limit <= 0 ? LEDGER_LIMIT : Math.min(limit, 50);
        return payoutMapper.selectList(Wrappers.<VhPartnerPayout>lambdaQuery()
                .eq(VhPartnerPayout::getPartnerId, userId)
                .orderByDesc(VhPartnerPayout::getCreateTime)
                .orderByDesc(VhPartnerPayout::getId)
                .last("LIMIT " + size))
            .stream().map(PartnerPayoutVO::of).toList();
    }

    @Override
    @Transactional
    public PartnerPayoutVO requestPayout(Long userId, PartnerPayoutDTO dto) {
        if (dto == null || dto.amount() == null) {
            throw new BizException("请填写提现金额");
        }
        BigDecimal amount = dto.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(MIN_PAYOUT) < 0) {
            throw new BizException("单笔最低提现 " + MIN_PAYOUT.toPlainString() + " 元");
        }
        String accountType = dto.accountType() == null ? "" : dto.accountType().trim().toLowerCase(Locale.ROOT);
        if (!List.of(VhPartnerPayout.ACCOUNT_ALIPAY, VhPartnerPayout.ACCOUNT_WECHAT,
            VhPartnerPayout.ACCOUNT_BANK).contains(accountType)) {
            throw new BizException("请选择收款方式");
        }
        String accountName = dto.accountName() == null ? "" : dto.accountName().trim();
        String accountNo = dto.accountNo() == null ? "" : dto.accountNo().trim();
        if (accountName.length() < 2 || accountName.length() > 32) {
            throw new BizException("请填写收款人姓名（2-32 字）");
        }
        if (accountNo.length() < 4 || accountNo.length() > 64) {
            throw new BizException("请填写正确的收款账号");
        }

        // 锁伙伴行：同一人的提现申请串行化，避免并发把同一笔余额提两次
        VhPartner partner = getOne(Wrappers.<VhPartner>lambdaQuery()
            .eq(VhPartner::getUserId, userId)
            .last("FOR UPDATE"), false);
        if (partner == null) {
            throw BizException.notFound("请先打开推广页领取邀请码");
        }
        Long processing = payoutMapper.selectCount(Wrappers.<VhPartnerPayout>lambdaQuery()
            .eq(VhPartnerPayout::getPartnerId, userId)
            .eq(VhPartnerPayout::getStatus, VhPartnerPayout.STATUS_PENDING));
        if (processing != null && processing > 0) {
            throw new BizException(409, "已有一笔待打款的提现申请，请等待处理");
        }
        BigDecimal available = availableAmount(userId);
        if (amount.compareTo(available) > 0) {
            throw new BizException("可提现余额不足，当前可提 " + available.toPlainString() + " 元");
        }

        VhPartnerPayout payout = new VhPartnerPayout();
        payout.setPayoutNo(newPayoutNo());
        payout.setPartnerId(userId);
        payout.setAmount(amount);
        payout.setAccountType(accountType);
        payout.setAccountName(accountName);
        payout.setAccountNo(accountNo);
        payout.setStatus(VhPartnerPayout.STATUS_PENDING);
        payout.setRequestNote(dto.note() == null ? null
            : dto.note().trim().substring(0, Math.min(dto.note().trim().length(), 200)));
        payoutMapper.insert(payout);
        log.info("提现申请: userId={} amount={} accountType={}", userId, amount, accountType);
        return PartnerPayoutVO.of(payout);
    }

    @Override
    public PageResult<AdminPayoutVO> pagePayouts(String status, String keyword, long pageNum,
                                                 long pageSize) {
        String kw = keyword == null ? "" : keyword.trim();
        Page<VhPartnerPayout> page = new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize));
        var query = Wrappers.<VhPartnerPayout>lambdaQuery()
            .orderByDesc(VhPartnerPayout::getCreateTime)
            .orderByDesc(VhPartnerPayout::getId);
        if (status != null && !status.isBlank()) {
            query.eq(VhPartnerPayout::getStatus, status.trim());
        }
        if (!kw.isBlank()) {
            List<Long> userIds = matchingUserIds(kw);
            query.and(wrapper -> {
                wrapper.like(VhPartnerPayout::getPayoutNo, kw);
                if (!userIds.isEmpty()) {
                    wrapper.or().in(VhPartnerPayout::getPartnerId, userIds);
                }
            });
        }
        var result = payoutMapper.selectPage(page, query);
        Map<Long, VhUser> users = usersOf(result.getRecords().stream()
            .map(VhPartnerPayout::getPartnerId).toList());
        Map<Long, String> codes = partnerCodesOf(result.getRecords().stream()
            .map(VhPartnerPayout::getPartnerId).toList());
        List<AdminPayoutVO> rows = result.getRecords().stream()
            .map(item -> new AdminPayoutVO(item.getId(), item.getPayoutNo(), item.getPartnerId(),
                nickname(users, item.getPartnerId()), codes.get(item.getPartnerId()),
                item.getAmount(), item.getAccountType(), item.getAccountName(), item.getAccountNo(),
                item.getStatus(), item.getRejectReason(), item.getOperatorId(), item.getPaidTime(),
                item.getCreateTime()))
            .toList();
        return PageResult.of(result, rows);
    }

    @Override
    @Transactional
    public void markPayoutPaid(Long id, Long operatorId) {
        int changed = payoutMapper.update(null, Wrappers.<VhPartnerPayout>lambdaUpdate()
            .eq(VhPartnerPayout::getId, id)
            .eq(VhPartnerPayout::getStatus, VhPartnerPayout.STATUS_PENDING)
            .set(VhPartnerPayout::getStatus, VhPartnerPayout.STATUS_PAID)
            .set(VhPartnerPayout::getOperatorId, operatorId)
            .set(VhPartnerPayout::getPaidTime, new Date()));
        if (changed == 0) {
            throw new BizException(409, "提现单状态已变化，请刷新");
        }
        log.info("提现已打款: payoutId={} operator={}", id, operatorId);
    }

    @Override
    @Transactional
    public void rejectPayout(Long id, Long operatorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BizException("请填写驳回原因");
        }
        int changed = payoutMapper.update(null, Wrappers.<VhPartnerPayout>lambdaUpdate()
            .eq(VhPartnerPayout::getId, id)
            .eq(VhPartnerPayout::getStatus, VhPartnerPayout.STATUS_PENDING)
            .set(VhPartnerPayout::getStatus, VhPartnerPayout.STATUS_REJECTED)
            .set(VhPartnerPayout::getOperatorId, operatorId)
            .set(VhPartnerPayout::getRejectReason,
                reason.trim().substring(0, Math.min(reason.trim().length(), 200))));
        if (changed == 0) {
            throw new BizException(409, "提现单状态已变化，请刷新");
        }
        log.info("提现被驳回: payoutId={} operator={} reason={}", id, operatorId, reason);
    }

    @Override
    @Transactional
    public void settle(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        commissionMapper.update(null, Wrappers.<VhPartnerCommission>lambdaUpdate()
            .in(VhPartnerCommission::getId, ids)
            .eq(VhPartnerCommission::getStatus, STATUS_PENDING)
            .set(VhPartnerCommission::getStatus, STATUS_SETTLED)
            .set(VhPartnerCommission::getSettleTime, new Date()));
    }

    /* ===== 内部 ===== */

    /** 取不到就建：推广页第一次打开时才有伙伴行，之前不占库 */
    private VhPartner ensurePartner(Long userId) {
        VhPartner existing = getOne(Wrappers.<VhPartner>lambdaQuery()
            .eq(VhPartner::getUserId, userId), false);
        if (existing != null) {
            return existing;
        }
        for (int attempt = 0; attempt < MAX_CODE_RETRY; attempt += 1) {
            VhPartner partner = new VhPartner();
            partner.setUserId(userId);
            partner.setInviteCode(randomCode());
            partner.setStatus(1);
            try {
                save(partner);
                return partner;
            } catch (DuplicateKeyException ex) {
                // 要么并发建了同一个人的行，要么码撞了：前者直接返回，后者换一个码重试
                VhPartner raced = getOne(Wrappers.<VhPartner>lambdaQuery()
                    .eq(VhPartner::getUserId, userId), false);
                if (raced != null) {
                    return raced;
                }
            }
        }
        throw new BizException(500, "邀请码生成失败，请稍后重试");
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i += 1) {
            builder.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private int countInvites(Long inviterId) {
        Long count = referralMapper.selectCount(Wrappers.<VhPartnerReferral>lambdaQuery()
            .eq(VhPartnerReferral::getInviterId, inviterId));
        return count == null ? 0 : Math.toIntExact(count);
    }

    private static Level levelOf(int invites) {
        Level current = LEVELS.get(0);
        for (Level level : LEVELS) {
            if (invites >= level.minInvites()) {
                current = level;
            }
        }
        return current;
    }

    private static int nextLevelGap(int invites) {
        for (Level level : LEVELS) {
            if (level.minInvites() > invites) {
                return level.minInvites() - invites;
            }
        }
        return 0;
    }

    private BigDecimal sumPayout(Long partnerId, List<String> statuses) {
        List<Map<String, Object>> rows = payoutMapper.selectMaps(
            new QueryWrapper<VhPartnerPayout>()
                .select("COALESCE(SUM(amount), 0) AS total")
                .eq("partner_id", partnerId)
                .in("status", statuses));
        return sumOf(rows);
    }

    private static BigDecimal sumOf(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        Object total = rows.get(0).get("total");
        if (total instanceof BigDecimal value) {
            return value.setScale(2, RoundingMode.HALF_UP);
        }
        if (total instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal sumCommission(Long partnerId, String status) {
        List<Map<String, Object>> rows = commissionMapper.selectMaps(
            new QueryWrapper<VhPartnerCommission>()
                .select("COALESCE(SUM(amount), 0) AS total")
                .eq("partner_id", partnerId)
                .eq("status", status));
        if (rows.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        Object total = rows.get(0).get("total");
        if (total instanceof BigDecimal value) {
            return value.setScale(2, RoundingMode.HALF_UP);
        }
        if (total instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private String newPayoutNo() {
        String time = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        return "PO" + time + (random.nextInt(90000) + 10000);
    }

    private List<Long> matchingUserIds(String keyword) {
        List<VhUser> users = userService.list(Wrappers.<VhUser>lambdaQuery()
            .select(VhUser::getId)
            .and(wrapper -> wrapper.like(VhUser::getNickname, keyword)
                .or().like(VhUser::getUsername, keyword))
            .last("LIMIT 200"));
        return users.stream().map(VhUser::getId).toList();
    }

    private Map<Long, VhUser> usersOf(List<Long> ids) {
        List<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Collections.emptyMap();
        }
        return userService.listByIds(distinct).stream()
            .collect(Collectors.toMap(VhUser::getId, Function.identity(), (a, b) -> a));
    }

    private static String nickname(Map<Long, VhUser> users, Long userId) {
        VhUser user = users.get(userId);
        if (user == null) {
            return "已注销";
        }
        return user.getNickname() == null ? user.getUsername() : user.getNickname();
    }

    private Map<Long, String> partnerCodesOf(List<Long> userIds) {
        List<Long> distinct = userIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Collections.emptyMap();
        }
        return list(Wrappers.<VhPartner>lambdaQuery().in(VhPartner::getUserId, distinct)).stream()
            .collect(Collectors.toMap(VhPartner::getUserId, VhPartner::getInviteCode, (a, b) -> a));
    }
}
