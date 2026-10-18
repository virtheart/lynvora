package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhDict;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhRegion;
import com.virtheart.lynvora.entity.dto.JobQuery;
import com.virtheart.lynvora.entity.dto.JobRow;
import com.virtheart.lynvora.entity.vo.JobCardVO;
import com.virtheart.lynvora.entity.vo.JobDetailVO;
import com.virtheart.lynvora.entity.vo.JobListVO;
import com.virtheart.lynvora.mapper.VhDictMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhRegionMapper;
import com.virtheart.lynvora.service.JobService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 前台岗位库的读取实现。
 *
 * <h2>权益边界（服务端唯一裁判，前端传什么都不作数）</h2>
 * 免费集是**全库最新的 20 条上架岗位**，是一个固定集合，不是"每次查询的前 20 条"。
 * 搜索与筛选只在免费集内发生——否则用户换着条件反复查，就能把全库一行行拼出来，
 * 那等于没有限制。被挡住的条数用 {@code locked} 报给前端做升级提示：只报数、不下发行。
 *
 * <p>未登录与已登录非会员共用同一条边界，差别只在提示文案（去登录 / 去开通），
 * 由前端按登录态决定；后端不区分这两者，少一个可能被绕过的分支。
 *
 * <p>公告原文与网申入口单独一门：会员才带值，非会员拿到 null。
 */
@Service
@RequiredArgsConstructor
public class JobServiceImpl implements JobService {

    /** 免费预览条数：全库最新这么多条，登录与否都一样 */
    private static final int FREE_PREVIEW_LIMIT = 20;

    /** 详情页「同公司其它在招」取几条 */
    private static final int RELATED_LIMIT = 5;

    private static final String TYPE_INDUSTRY = "industry";

    private final VhPositionMapper positionMapper;
    private final VhDictMapper dictMapper;
    private final VhRegionMapper regionMapper;

    @Override
    public JobListVO list(JobQuery query, boolean member) {
        long pageNum = Pages.pageNum(query.pageNum());
        long pageSize = Pages.pageSize(query.pageSize());
        List<String> industryCodes = expandIndustries(query.industry());

        // 行业筛选传了值、但一个都不认识：结果是空集，不能退化成「不限」
        if (query.industry() != null && !query.industry().isEmpty() && industryCodes.isEmpty()) {
            return new JobListVO(List.of(), 0, 0, 0);
        }

        int total = count(filterWrapper(query, industryCodes));
        int available = count(onlyAvailable(filterWrapper(query, industryCodes)));

        if (member) {
            Page<JobRow> page = positionMapper.selectJoinPage(new Page<>(pageNum, pageSize), JobRow.class,
                selecting(filterWrapper(query, industryCodes), query.sort()));
            return new JobListVO(toCards(page.getRecords(), member), total, available, 0);
        }

        // 非会员：先算出免费集内命中多少条，再只在这个集合里分页
        List<Long> freeIds = freePreviewIds();
        int freeTotal = freeIds.isEmpty() ? 0
            : count(filterWrapper(query, industryCodes).in(VhPosition::getId, freeIds));
        int locked = Math.max(0, total - freeTotal);

        long offset = (pageNum - 1) * pageSize;
        long room = FREE_PREVIEW_LIMIT - offset;
        if (freeIds.isEmpty() || room <= 0) {
            return new JobListVO(List.of(), total, available, locked);
        }
        Page<JobRow> page = positionMapper.selectJoinPage(new Page<>(pageNum, Math.min(pageSize, room)),
            JobRow.class,
            selecting(filterWrapper(query, industryCodes).in(VhPosition::getId, freeIds), query.sort()));
        return new JobListVO(toCards(page.getRecords(), false), total, available, locked);
    }

    @Override
    public JobDetailVO detail(Long id, boolean member) {
        JobRow row = positionMapper.selectJoinOne(JobRow.class,
            selecting(filterWrapper(emptyQuery(), List.of()), "listed").eq(VhPosition::getId, id));
        if (row == null) {
            throw BizException.notFound("岗位不存在或已下架");
        }
        if (!member && newerCount(row) >= FREE_PREVIEW_LIMIT) {
            // 免费集是「最新 20 条」，比它更早的岗位就落在集合外
            throw new BizException(403, "该岗位不在免费预览范围内，开通会员后可查看全量职位库");
        }

        Map<String, String> industries = industryNames(singleton(row.getIndustryCode()));
        Map<String, String> cities = cityNames(singleton(row.getCityCode()));
        // 不可变 Map.of() 对 null key 会抛 NPE：岗位没填城市/行业时按「无名称」处理
        return JobDetailVO.of(row,
            row.getIndustryCode() == null ? null : industries.get(row.getIndustryCode()),
            row.getCityCode() == null ? null : cities.get(row.getCityCode()),
            member, relatedOf(row.getCompanyId(), row.getId(), member));
    }

    /** 免费集：全库最新的 N 条上架岗位 id，与筛选条件无关 */
    private List<Long> freePreviewIds() {
        return positionMapper.selectList(Wrappers.<VhPosition>lambdaQuery()
                .select(VhPosition::getId)
                .eq(VhPosition::getStatus, 1)
                .orderByDesc(VhPosition::getCreateTime)
                .orderByDesc(VhPosition::getId)
                .last("LIMIT " + FREE_PREVIEW_LIMIT))
            .stream().map(VhPosition::getId).toList();
    }

    /** 比这条更新的上架岗位条数：>= 免费集容量就说明它不在免费集里 */
    private long newerCount(JobRow row) {
        Date created = row.getCreateTime();
        if (created == null) {
            return 0;
        }
        return positionMapper.selectCount(Wrappers.<VhPosition>lambdaQuery()
            .eq(VhPosition::getStatus, 1)
            .and(w -> w.gt(VhPosition::getCreateTime, created)
                .or(inner -> inner.eq(VhPosition::getCreateTime, created).gt(VhPosition::getId, row.getId()))));
    }

    private List<JobCardVO> relatedOf(Long companyId, Long excludeId, boolean withLinks) {
        List<JobRow> rows = positionMapper.selectJoinPage(new Page<>(1, RELATED_LIMIT), JobRow.class,
                selecting(filterWrapper(emptyQuery(), List.of()), "listed")
                    .eq(VhPosition::getCompanyId, companyId)
                    .ne(VhPosition::getId, excludeId))
            .getRecords();
        return toCards(rows, withLinks);
    }

    /**
     * 只用条件和联表、不带 select 列的 wrapper。
     *
     * <p>计数必须用它：{@code selectJoinCount} 会把 select 列表原样塞进
     * {@code COUNT(...)}，带着列清单就会拼出 {@code COUNT(t.id, ...)} 这种非法 SQL。
     *
     * <p>招录主体被停用时它的岗位也一并下架：前台不展示「联系不上」的公司的岗位。
     */
    private MPJLambdaWrapper<VhPosition> filterWrapper(JobQuery query, List<String> industryCodes) {
        MPJLambdaWrapper<VhPosition> wrapper = new MPJLambdaWrapper<VhPosition>()
            .leftJoin(VhCompany.class, VhCompany::getId, VhPosition::getCompanyId)
            .eq(VhPosition::getStatus, 1)
            .eq(VhCompany::getStatus, 1);

        String keyword = trimToNull(query.keyword());
        if (keyword != null) {
            String like = "%" + keyword + "%";
            wrapper.and(w -> w.like(VhPosition::getTitle, like)
                .or().like(VhCompany::getName, like)
                .or().like(VhCompany::getFullName, like));
        }
        if (industryCodes != null && !industryCodes.isEmpty()) {
            wrapper.in(VhCompany::getIndustryCode, industryCodes);
        }
        List<String> cities = clean(query.city());
        if (!cities.isEmpty()) {
            wrapper.in(VhPosition::getCityCode, cities);
        }
        List<String> education = clean(query.education());
        if (!education.isEmpty()) {
            wrapper.in(VhPosition::getEducationFloor, education);
        }
        List<String> ownership = clean(query.ownership());
        if (!ownership.isEmpty()) {
            wrapper.in(VhCompany::getOwnership, ownership);
        }
        if (query.batchYear() != null) {
            wrapper.eq(VhPosition::getBatchYear, query.batchYear());
        }
        String season = trimToNull(query.batchSeason());
        if (season != null) {
            wrapper.eq(VhPosition::getBatchSeason, season);
        }
        if (query.hideClosed()) {
            wrapper.and(w -> w.isNull(VhPosition::getDeadline).or().ge(VhPosition::getDeadline, new Date()));
        }
        return wrapper;
    }

    /** 分页查询用：补上列清单与排序。联表字段必须逐个起别名，DTO 按别名映射 */
    private MPJLambdaWrapper<VhPosition> selecting(MPJLambdaWrapper<VhPosition> wrapper, String sort) {
        wrapper.selectAll(VhPosition.class)
            .selectAs(VhCompany::getName, JobRow::getCompany)
            .selectAs(VhCompany::getFullName, JobRow::getCompanyFullName)
            .selectAs(VhCompany::getIndustryCode, JobRow::getIndustryCode)
            .selectAs(VhCompany::getOwnership, JobRow::getOwnership)
            .selectAs(VhCompany::getAbout, JobRow::getCompanyAbout);

        String key = sort == null ? "" : sort;
        return switch (key) {
            // 截止时间升序：未注明截止的（常年招聘/招满即止）排在前面，MySQL 对 NULL 的默认顺序
            case "deadline" -> wrapper.orderByAsc(VhPosition::getDeadline).orderByDesc(VhPosition::getId);
            case "company" -> wrapper.orderByAsc(VhCompany::getName).orderByDesc(VhPosition::getId);
            default -> wrapper.orderByDesc(VhPosition::getCreateTime).orderByDesc(VhPosition::getId);
        };
    }

    private MPJLambdaWrapper<VhPosition> onlyAvailable(MPJLambdaWrapper<VhPosition> wrapper) {
        return wrapper.and(w -> w.isNull(VhPosition::getDeadline).or().ge(VhPosition::getDeadline, new Date()));
    }

    private static JobQuery emptyQuery() {
        return new JobQuery(null, null, null, null, null, null, null, "listed", false, 1, 1);
    }

    /** 计数走 int：出参要的是数字，不是 Long→String 之后的那串字符 */
    private int count(MPJLambdaWrapper<VhPosition> wrapper) {
        return Math.toIntExact(Math.min(positionMapper.selectJoinCount(wrapper), Integer.MAX_VALUE));
    }

    private List<JobCardVO> toCards(List<JobRow> rows, boolean withLinks) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, String> industries = industryNames(rows.stream().map(JobRow::getIndustryCode).toList());
        Map<String, String> cities = cityNames(rows.stream().map(JobRow::getCityCode).toList());
        return rows.stream()
            // Map.of 不可变集合对 null key 会抛 NPE：岗位的城市/行业允许不填，先判空再查
            .map(row -> JobCardVO.of(row,
                row.getIndustryCode() == null ? null : industries.get(row.getIndustryCode()),
                row.getCityCode() == null ? null : cities.get(row.getCityCode()),
                withLinks))
            .toList();
    }

    /**
     * 行业编码展开：传门类（如 C）时把它下面的大类一并算进来，这样「筛整个制造业」不用前端勾 31 个。
     * 不认识的编码直接丢掉。
     */
    private List<String> expandIndustries(List<String> codes) {
        List<String> input = clean(codes);
        if (input.isEmpty()) {
            return List.of();
        }
        List<VhDict> picked = dictMapper.selectList(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, TYPE_INDUSTRY)
            .in(VhDict::getCode, input));
        Set<String> result = new LinkedHashSet<>();
        List<Long> parentIds = new ArrayList<>();
        for (VhDict dict : picked) {
            result.add(dict.getCode());
            if (dict.getParentId() == null || dict.getParentId() == 0L) {
                parentIds.add(dict.getId());
            }
        }
        if (!parentIds.isEmpty()) {
            dictMapper.selectList(Wrappers.<VhDict>lambdaQuery()
                    .eq(VhDict::getType, TYPE_INDUSTRY)
                    .in(VhDict::getParentId, parentIds))
                .forEach(child -> result.add(child.getCode()));
        }
        return new ArrayList<>(result);
    }

    private Map<String, String> industryNames(Collection<String> codes) {
        List<String> keys = clean(codes);
        if (keys.isEmpty()) {
            return Map.of();
        }
        return dictMapper.selectList(Wrappers.<VhDict>lambdaQuery()
                .eq(VhDict::getType, TYPE_INDUSTRY)
                .in(VhDict::getCode, keys))
            .stream()
            .collect(Collectors.toMap(VhDict::getCode, VhDict::getName, (left, right) -> left));
    }

    private Map<String, String> cityNames(Collection<String> codes) {
        List<String> keys = clean(codes);
        if (keys.isEmpty()) {
            return Map.of();
        }
        return regionMapper.selectList(Wrappers.<VhRegion>lambdaQuery().in(VhRegion::getAdcode, keys))
            .stream()
            .collect(Collectors.toMap(VhRegion::getAdcode, VhRegion::getName, (left, right) -> left));
    }

    private static List<String> clean(Collection<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
            .map(JobServiceImpl::trimToNull)
            .filter(value -> value != null)
            .distinct()
            .toList();
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * 单值集合，值允许为 null。
     *
     * <p>{@link List#of(Object)} 不接受 null 元素（当场 NPE），而岗位没填城市/行业
     * 是合法数据——cityNames/industryNames 里的 clean 本来就会滤掉 null，这里只是
     * 别在构造集合那一步先炸掉。
     */
    private static Collection<String> singleton(String value) {
        return value == null ? List.of() : List.of(value);
    }
}
