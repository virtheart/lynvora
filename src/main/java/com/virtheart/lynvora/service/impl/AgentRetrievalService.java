package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.service.ConfigService;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 会话检索能力：先查站内岗位库，再（可选）补一轮联网搜索。
 *
 * <p>联网搜索优先走 DeepSeek 的 {@code /v1/tools/search}：返回结构化结果（相关度、
 * 站点、发布时间、长摘要），比解析搜索引擎结果页稳定得多。Key 与模型 Key 分开配在
 * vh_config 的 search 组，方便单独轮换与对账；没配 Key 时回退必应解析，保证功能不空转。
 *
 * <p>站内岗位库那一跳不依赖任何外部服务：模型不知道 Lynvora 收录了什么，硬答只能编，
 * 所以每轮「联网/检索」的对话都先把命中岗位喂进上下文，同时作为 sources 推给前端。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentRetrievalService {

    /**
     * 一条引用来源。
     *
     * @param description 给前端展示的一句话（短）
     * @param detail      给模型读的正文/长摘要（长）
     */
    public record Source(String key, String title, String url, String description, String detail,
                         String kind) {
    }

    /** 岗位库命中项，喂模型的上下文比 Source 多带要求原文 */
    public record JobHit(Long id, String title, String company, String city, String education,
                         String batch, String deadline, String experience, String requirements,
                         String sourceUrl) {
    }

    /**
     * 岗位关键词词典。中文没有分词器可用，靠词表命中比硬切字符可靠：
     * 宁可少检索几类，也不要把「帮我」这种噪声当条件去 LIKE。
     */
    private static final List<String> ROLE_WORDS = List.of(
        "产品经理", "产品运营", "产品", "运营", "市场营销", "市场", "品牌", "公关", "新媒体",
        "前端", "后端", "服务端", "客户端", "全栈", "java", "python", "golang", "go", "c++", "c#",
        "算法", "机器学习", "深度学习", "大模型", "nlp", "cv", "数据挖掘", "数据分析", "数据开发",
        "大数据", "数据仓库", "测试", "测开", "运维", "sre", "devops", "安全", "网络安全",
        "ui", "ux", "视觉设计", "交互设计", "设计师", "嵌入式", "硬件", "电子", "电气", "机械",
        "结构", "土木", "建筑", "化工", "材料", "医药", "临床", "护理", "教师", "教研",
        "财务", "会计", "审计", "税务", "法务", "律师", "人力", "hr", "招聘", "行政",
        "销售", "商务", "采购", "供应链", "物流", "客服", "项目管理", "项目经理", "咨询",
        "投资", "投研", "风控", "精算", "银行", "管培生", "实习生");

    /** 城市词表：与 vh_region 的市级名称对齐，用来在问句里识别地点 */
    private static final List<String> CITY_WORDS = List.of(
        "北京", "上海", "广州", "深圳", "杭州", "南京", "苏州", "成都", "重庆", "武汉",
        "西安", "天津", "长沙", "郑州", "合肥", "厦门", "福州", "济南", "青岛", "大连",
        "沈阳", "哈尔滨", "长春", "昆明", "贵阳", "南宁", "海口", "南昌", "太原", "石家庄",
        "呼和浩特", "兰州", "西宁", "银川", "乌鲁木齐", "拉萨", "无锡", "宁波", "东莞", "佛山");

    private static final Pattern BING_ITEM = Pattern.compile(
        "<li class=\"b_algo\"[\\s\\S]*?</li>");
    private static final Pattern BING_LINK = Pattern.compile(
        "<h2[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>");
    private static final Pattern BING_SNIPPET = Pattern.compile(
        "<p[^>]*>([\\s\\S]*?)</p>");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern EN_TOKEN = Pattern.compile("[a-z][a-z+#.]{1,15}");

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final JdbcTemplate jdbcTemplate;

    private final ConfigService configService;

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    /** 从问句里抽检索词：角色词优先，其次英文技术词，最后城市 */
    public List<String> keywords(String question) {
        if (question == null || question.isBlank()) {
            return List.of();
        }
        String lower = question.toLowerCase(Locale.ROOT);
        Set<String> hits = new LinkedHashSet<>();
        for (String word : ROLE_WORDS) {
            if (lower.contains(word)) {
                hits.add(word);
            }
        }
        Matcher en = EN_TOKEN.matcher(lower);
        while (en.find() && hits.size() < 4) {
            hits.add(en.group());
        }
        int roleCount = hits.size();
        for (String city : CITY_WORDS) {
            if (question.contains(city)) {
                hits.add(city);
            }
        }
        // 全是城市等于没有岗位条件：这时按城市过滤反而把结果筛空
        if (roleCount == 0) {
            hits.removeIf(CITY_WORDS::contains);
        }
        return hits.stream().limit(4).toList();
    }

    /**
     * 按关键词检索岗位库。标题命中优先于要求正文命中，同档按收录时间倒序。
     * 关键词为空直接返回空——没有条件时把整库前 N 条倒出来对用户没有意义。
     */
    public List<JobHit> searchJobs(List<String> keywords, int limit) {
        if (keywords == null || keywords.isEmpty()) {
            return List.of();
        }
        List<String> roleKeywords = keywords.stream().filter(k -> !CITY_WORDS.contains(k)).toList();
        List<String> cities = keywords.stream().filter(CITY_WORDS::contains).toList();
        if (roleKeywords.isEmpty()) {
            return List.of();
        }

        List<JobHit> hits = queryJobs(roleKeywords, cities, limit);
        // 指定城市查不到时放宽到全国：只回「该城市没有」对用户没用，
        // 让模型拿到同类岗位再自己说明地点差异，比空手而归有价值
        if (hits.isEmpty() && !cities.isEmpty()) {
            hits = queryJobs(roleKeywords, List.of(), limit);
        }
        return hits;
    }

    private List<JobHit> queryJobs(List<String> roleKeywords, List<String> cities, int limit) {
        StringBuilder sql = new StringBuilder("""
            SELECT p.id, p.title, p.requirements, p.deadline, p.education_floor,
                   p.batch_year, p.batch_season, p.source_url, p.experience_requirement,
                   c.name AS company, r.name AS city
            FROM vh_position p
            JOIN vh_company c ON c.id = p.company_id AND c.deleted = 0
            LEFT JOIN vh_region r ON r.adcode = p.city_code
            WHERE p.status = 1 AND p.deleted = 0
            """);
        List<Object> args = new ArrayList<>();
        // 与 /jobs 同一条可见性规则：截止日期为空（常年/招满即止）或还没到才算在架，
        // 否则 Agent 会推荐一个用户在岗位列表里根本看不到的岗位
        sql.append(" AND (p.deadline IS NULL OR p.deadline >= ?)");
        args.add(new Date());
        sql.append(" AND (");
        for (int i = 0; i < roleKeywords.size(); i++) {
            if (i > 0) {
                sql.append(" OR ");
            }
            sql.append("p.title LIKE ? OR p.requirements LIKE ?");
            args.add("%" + roleKeywords.get(i) + "%");
            args.add("%" + roleKeywords.get(i) + "%");
        }
        sql.append(")");
        // 城市词命中城市名或岗位要求里提到该城市，两者都算
        if (!cities.isEmpty()) {
            sql.append(" AND (r.name LIKE ? OR p.requirements LIKE ?)");
            args.add("%" + cities.get(0) + "%");
            args.add("%" + cities.get(0) + "%");
        }
        sql.append(" ORDER BY CASE WHEN p.title LIKE ? THEN 0 ELSE 1 END, p.create_time DESC LIMIT ?");
        args.add("%" + roleKeywords.get(0) + "%");
        args.add(limit);

        try {
            return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> new JobHit(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("company"),
                rs.getString("city"),
                rs.getString("education_floor"),
                batchText(rs.getString("title"), rs.getObject("batch_year"), rs.getString("batch_season")),
                formatDeadline(rs.getDate("deadline")),
                rs.getString("experience_requirement"),
                abbreviate(rs.getString("requirements"), 260),
                rs.getString("source_url")), args.toArray());
        } catch (Exception ex) {
            log.warn("岗位库检索失败：{}", ex.getMessage());
            return List.of();
        }
    }

    /**
     * 按岗位 ID 取岗位，供模型指定要展示哪几个。
     *
     * <p>顺序按传入的 ID 排列：模型排的顺序就是卡片上的顺序，服务端不按匹配度重排。
     */
    public List<JobHit> jobsByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder("""
            SELECT p.id, p.title, p.requirements, p.deadline, p.education_floor,
                   p.batch_year, p.batch_season, p.source_url, p.experience_requirement,
                   c.name AS company, r.name AS city
            FROM vh_position p
            JOIN vh_company c ON c.id = p.company_id AND c.deleted = 0
            LEFT JOIN vh_region r ON r.adcode = p.city_code
            WHERE p.status = 1 AND p.deleted = 0
              AND (p.deadline IS NULL OR p.deadline >= ?)
              AND p.id IN (
            """);
        List<Object> args = new ArrayList<>();
        args.add(new Date());
        for (int i = 0; i < ids.size(); i++) {
            sql.append(i == 0 ? "?" : ",?");
            args.add(ids.get(i));
        }
        sql.append(")");
        try {
            Map<Long, JobHit> byId = new LinkedHashMap<>();
            for (JobHit hit : jdbcTemplate.query(sql.toString(), (rs, rowNum) -> new JobHit(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("company"),
                rs.getString("city"),
                rs.getString("education_floor"),
                batchText(rs.getString("title"), rs.getObject("batch_year"), rs.getString("batch_season")),
                formatDeadline(rs.getDate("deadline")),
                rs.getString("experience_requirement"),
                abbreviate(rs.getString("requirements"), 260),
                rs.getString("source_url")), args.toArray())) {
                byId.put(hit.id(), hit);
            }
            List<JobHit> ordered = new ArrayList<>();
            for (Long id : ids) {
                JobHit hit = byId.get(id);
                if (hit != null) {
                    ordered.add(hit);
                }
            }
            return ordered;
        } catch (Exception ex) {
            log.warn("按 ID 取岗位失败：{}", ex.getMessage());
            return List.of();
        }
    }

    /**
     * 联网搜索：DeepSeek 优先，没配 Key 或调用失败时回退必应结果页解析。
     * 任何异常都降级成空列表——联网只是增强项，不该让整轮对话失败。
     */
    public List<Source> searchWeb(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String apiKey = configService.get("search.api_key", "");
        String provider = configService.get("search.provider", "deepseek");
        if (!apiKey.isBlank() && "deepseek".equalsIgnoreCase(provider)) {
            List<Source> hits = deepSeekSearch(query, apiKey);
            if (!hits.isEmpty()) {
                return hits;
            }
            log.info("DeepSeek 搜索没有结果，回退必应解析");
        }
        return bingSearch(query);
    }

    private List<Source> deepSeekSearch(String query, String apiKey) {
        String baseUrl = configService.get("search.base_url", "https://api.deepseek.com");
        int count = Math.max(1, Math.min(50, configService.getInt("search.count", 6)));
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("query", query.length() > 128 ? query.substring(0, 128) : query);
            body.put("count", count);
            body.put("need_content", false);
            HttpRequest request = HttpRequest.newBuilder(
                    URI.create(baseUrl.replaceAll("/+$", "") + "/v1/tools/search"))
                .timeout(Duration.ofSeconds(12))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                    objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("DeepSeek 搜索返回 {}：{}", response.statusCode(),
                    abbreviate(response.body(), 160));
                return List.of();
            }
            return parseDeepSeek(response.body(), count);
        } catch (Exception ex) {
            log.warn("DeepSeek 搜索失败：{}", ex.getMessage());
            return List.of();
        }
    }

    /** 结果按 rerank_score 降序取前 N；摘要给模型，snippet 给前端 */
    private List<Source> parseDeepSeek(String body, int count) throws Exception {
        JsonNode results = objectMapper.readTree(body).path("results");
        List<JsonNode> nodes = new ArrayList<>();
        for (JsonNode node : results) {
            if (!node.path("url").asText("").isBlank()) {
                nodes.add(node);
            }
        }
        nodes.sort(Comparator.comparingDouble(
            (JsonNode node) -> node.path("rerank_score").asDouble(0)).reversed());

        List<Source> sources = new ArrayList<>();
        for (JsonNode node : nodes) {
            if (sources.size() >= count) {
                break;
            }
            String title = node.path("title").asText("").trim();
            String url = node.path("url").asText("").trim();
            if (title.isBlank() || url.isBlank()) {
                continue;
            }
            String site = node.path("site_name").asText("");
            String snippet = node.path("snippet").asText("");
            if (snippet.isBlank()) {
                snippet = node.path("summary").asText("");
            }
            String summary = node.path("summary").asText("");
            if (summary.isBlank()) {
                summary = snippet;
            }
            String desc = site.isBlank() ? abbreviate(snippet, 120)
                : site + " · " + abbreviate(snippet, 110);
            sources.add(new Source(sourceKey(url), title, url, desc,
                abbreviate(summary, 700), "web"));
        }
        return sources;
    }

    private List<Source> bingSearch(String query) {
        try {
            int count = Math.max(1, Math.min(10, configService.getInt("search.count", 6)));
            String url = "https://cn.bing.com/search?q="
                + URLEncoder.encode(query, StandardCharsets.UTF_8) + "&setlang=zh-CN&count=10";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .GET()
                .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.info("必应返回 {}，本轮不带联网来源", response.statusCode());
                return List.of();
            }
            return parseBing(response.body(), count);
        } catch (Exception ex) {
            log.warn("联网检索失败：{}", ex.getMessage());
            return List.of();
        }
    }

    private List<Source> parseBing(String html, int limit) {
        List<Source> sources = new ArrayList<>();
        Matcher item = BING_ITEM.matcher(html);
        Set<String> seen = new LinkedHashSet<>();
        while (item.find() && sources.size() < limit) {
            String block = item.group();
            Matcher link = BING_LINK.matcher(block);
            if (!link.find()) {
                continue;
            }
            String href = link.group(1);
            String title = text(link.group(2));
            if (href.isBlank() || title.isBlank() || !seen.add(href)) {
                continue;
            }
            Matcher snippet = BING_SNIPPET.matcher(block);
            String description = snippet.find() ? text(snippet.group(1)) : "";
            sources.add(new Source(sourceKey(href), title, href,
                abbreviate(description, 160), abbreviate(description, 700), "web"));
        }
        return sources;
    }

    private static String text(String html) {
        return html == null ? "" : TAG.matcher(html).replaceAll("")
            .replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&nbsp;", " ").replace("&lt;", "<")
            .replace("&gt;", ">").replaceAll("\\s+", " ").trim();
    }

    private static String abbreviate(String value, int max) {
        if (value == null) {
            return "";
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }

    /**
     * 来源 key 由 URL 派生，不用「本次第几条」。
     *
     * <p>一轮里搜好几次时，按序号编号会让两次搜索撞成同号，后一次直接顶掉前一次的来源；
     * 按 URL 取哈希则同一篇网页永远同一个 key，合并时自然去重。
     */
    private static String sourceKey(String url) {
        String target = url == null ? "" : url.trim();
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                .digest(target.getBytes(StandardCharsets.UTF_8));
            return "W" + HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException ex) {
            return "W" + Integer.toHexString(target.hashCode());
        }
    }

    /**
     * 届别文案。优先取标题里写明的「20XX 届」：库里的 batch_year 是批量导入的，
     * 和公告标题未必一致（现有数据全是 2026，标题却写 2027 届），标题才是公告原文。
     */
    private static String batchText(String title, Object year, String season) {
        String s = season == null ? "" : season;
        if (title != null) {
            Matcher stated = Pattern.compile("(20\\d{2})\\s*届").matcher(title);
            if (stated.find()) {
                return stated.group(1) + " 届" + (s.isBlank() ? "" : " " + s);
            }
        }
        String y = year == null ? "" : String.valueOf(year);
        if (y.isEmpty()) {
            return s;
        }
        return s.isEmpty() ? y + " 届" : y + " 届 " + s;
    }

    private static String formatDeadline(java.sql.Date deadline) {
        if (deadline == null) {
            return "公告未注明";
        }
        LocalDate date = deadline.toLocalDate();
        return date.toString();
    }
}
