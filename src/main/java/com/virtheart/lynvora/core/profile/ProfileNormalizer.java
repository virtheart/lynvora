package com.virtheart.lynvora.core.profile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.virtheart.lynvora.core.exception.BizException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 个人信息的统一清洗层。用户在前端保存（updateBasic）与 AI 确认后的写入（applySection）
 * 两条路都必须先过这里。
 *
 * <p>规则只有四类，按「丢弃 → 归一 → 校验 → 去重」的顺序：
 * <ol>
 *   <li>丢弃：空白字符串、纯空对象、未知字段、数组里的非对象元素；</li>
 *   <li>归一：文本去首尾空白、枚举别名收敛（学士→本科、internship→实习）、月份补零（2026.3→2026-03）；</li>
 *   <li>校验：长度上限、年份/熟练度范围、起止年份先后——<b>超限直接拒绝而不是截断</b>，
 *       静默截断会让用户以为存进去了；</li>
 *   <li>去重：教育按 学校+专业+学历、经历按 公司+职位+开始时间、技能按名称、
 *       奖项/证书按 名称+时间，重复项合并缺失字段。</li>
 * </ol>
 *
 * <p>清洗后为空（比如只给了 {"level":""}）时异常抛出，由调用方决定当成错误还是允许清空——
 * AI 路径拒绝，用户在个人中心自己删则允许。
 */
public final class ProfileNormalizer {

    private ProfileNormalizer() {
    }

    /** 单个列表最多保留的条数：再多基本是模型把一段话拆错了 */
    public static final int MAX_ITEMS = 50;

    public static final List<String> LIST_SECTIONS =
        List.of("educations", "experiences", "skills", "awards", "certificates");

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    private static final Map<String, String> DEGREE_ALIASES = Map.ofEntries(
        Map.entry("本科", "本科"), Map.entry("学士", "本科"), Map.entry("学士学位", "本科"),
        Map.entry("bachelor", "本科"), Map.entry("bachelors", "本科"), Map.entry("undergraduate", "本科"),
        Map.entry("硕士", "硕士"), Map.entry("研究生", "硕士"), Map.entry("硕士学位", "硕士"),
        Map.entry("master", "硕士"), Map.entry("masters", "硕士"), Map.entry("msc", "硕士"),
        Map.entry("博士", "博士"), Map.entry("博士学位", "博士"),
        Map.entry("phd", "博士"), Map.entry("doctor", "博士"), Map.entry("doctorate", "博士"),
        Map.entry("大专", "大专"), Map.entry("专科", "大专"), Map.entry("高职", "大专"),
        Map.entry("college", "大专"), Map.entry("associate", "大专"),
        Map.entry("高中", "高中"), Map.entry("高中及以下", "高中"), Map.entry("中专", "高中"));

    private static final Map<String, String> JOB_STATUS_ALIASES = Map.ofEntries(
        Map.entry("在校生", "在校生"), Map.entry("在校", "在校生"), Map.entry("在读", "在校生"),
        Map.entry("学生", "在校生"), Map.entry("student", "在校生"),
        Map.entry("应届生", "应届生"), Map.entry("应届", "应届生"), Map.entry("应届毕业生", "应届生"),
        Map.entry("fresh graduate", "应届生"), Map.entry("graduate", "应届生"),
        Map.entry("在职", "在职"), Map.entry("已工作", "在职"), Map.entry("工作中", "在职"),
        Map.entry("working", "在职"), Map.entry("employed", "在职"),
        Map.entry("待业", "待业"), Map.entry("离职", "待业"), Map.entry("求职中", "待业"),
        Map.entry("unemployed", "待业"), Map.entry("job seeking", "待业"));

    private static final Map<String, String> EXPERIENCE_TYPE_ALIASES = Map.ofEntries(
        Map.entry("全职", "全职"), Map.entry("正式", "全职"), Map.entry("full-time", "全职"),
        Map.entry("full time", "全职"), Map.entry("fulltime", "全职"),
        Map.entry("实习", "实习"), Map.entry("intern", "实习"), Map.entry("internship", "实习"),
        Map.entry("项目", "项目"), Map.entry("项目经历", "项目"), Map.entry("project", "项目"));

    private static final Pattern MONTH = Pattern.compile("^(\\d{4})[-/.年](\\d{1,2})月?$");

    private static final List<String> PRESENT_WORDS = List.of("至今", "现在", "今", "present", "now");

    public static boolean isListSection(String section) {
        return LIST_SECTIONS.contains(section);
    }

    public static String label(String section) {
        return switch (section) {
            case "basic" -> "基本信息";
            case "educations" -> "教育经历";
            case "experiences" -> "工作/实习经历";
            case "skills" -> "技能";
            case "awards" -> "荣誉奖项";
            case "certificates" -> "证书";
            case "summary" -> "自我描述";
            default -> section;
        };
    }

    /** 列表段：返回只含白名单字段、已去空去重的数组；非法内容抛 BizException */
    public static ArrayNode normalizeList(String section, JsonNode raw) {
        String label = label(section);
        if (raw == null || !raw.isArray()) {
            throw new BizException(label + " 需要数组");
        }
        ArrayNode out = F.arrayNode();
        Map<String, ObjectNode> index = new LinkedHashMap<>();
        for (JsonNode item : raw) {
            if (!item.isObject()) {
                // 数组里混进字符串之类的东西，说明上游结构就错了，不能当正常条目吞掉
                throw new BizException(label + " 的每一项都需要是对象");
            }
            ObjectNode built = buildItem(section, item);
            if (built == null) {
                continue;
            }
            String signature = signature(section, built);
            ObjectNode existing = index.get(signature);
            if (existing == null) {
                index.put(signature, built);
                out.add(built);
            } else {
                // 同一条经历被模型重复给出两次：合并缺失字段，而不是留两条一模一样的
                mergeMissing(existing, built);
            }
        }
        if (out.size() > MAX_ITEMS) {
            throw new BizException(label + " 最多保存 " + MAX_ITEMS + " 条");
        }
        return out;
    }

    /** 基本信息：只保留允许的列，空白与非法值丢弃/拒绝 */
    public static ObjectNode normalizeBasic(JsonNode raw) {
        if (raw == null || !raw.isObject()) {
            throw new BizException("基本信息需要对象");
        }
        ObjectNode out = F.objectNode();
        putText(out, "realName", text(raw, "realName", 64, "姓名"));
        putText(out, "phone", text(raw, "phone", 32, "手机号"));
        putText(out, "email", text(raw, "email", 128, "邮箱"));
        putText(out, "wechatId", text(raw, "wechatId", 64, "微信号"));
        putText(out, "qq", text(raw, "qq", 32, "QQ号"));
        putText(out, "cityCode", text(raw, "cityCode", 12, "城市"));
        putText(out, "jobStatus", enumValue(JOB_STATUS_ALIASES, text(raw, "jobStatus", 32, "求职身份")));
        putInt(out, "graduationYear", integer(raw, "graduationYear", 1950, 2100, "毕业年份"));
        putText(out, "targetRole", text(raw, "targetRole", 128, "目标岗位"));
        putText(out, "targetCity", text(raw, "targetCity", 64, "期望城市"));
        putText(out, "expectedSalary", text(raw, "expectedSalary", 64, "期望薪资"));
        putText(out, "summary", text(raw, "summary", 2000, "自我描述"));
        return out;
    }

    /** 自我描述：接受纯文本或 {summary:"..."} 两种形态 */
    public static String normalizeSummary(JsonNode raw) {
        if (raw == null || raw.isNull()) {
            return null;
        }
        if (raw.isTextual()) {
            return trimmed(raw.asText(), 2000, "自我描述");
        }
        if (raw.isObject()) {
            return text(raw, "summary", 2000, "自我描述");
        }
        throw new BizException("自我描述需要文本");
    }

    public static boolean isEmpty(JsonNode normalized) {
        if (normalized == null || normalized.isNull()) {
            return true;
        }
        if (normalized.isArray()) {
            return normalized.isEmpty();
        }
        if (normalized.isObject()) {
            return normalized.isEmpty();
        }
        return normalized.asText().isBlank();
    }

    /** 把清洗后的内容压成一句摘要，供待确认卡的标题与日志使用 */
    public static String describe(String section, JsonNode normalized) {
        if (isEmpty(normalized)) {
            return label(section) + "：清洗后没有有效内容";
        }
        if (normalized.isArray()) {
            return label(section) + "：" + normalized.size() + " 条";
        }
        if (normalized.isObject()) {
            return label(section) + "：" + normalized.size() + " 个字段";
        }
        return label(section) + "：" + abbreviate(normalized.asText(), 40);
    }

    private static ObjectNode buildItem(String section, JsonNode item) {
        return switch (section) {
            case "educations" -> education(item);
            case "experiences" -> experience(item);
            case "skills" -> skill(item);
            case "awards" -> award(item);
            case "certificates" -> certificate(item);
            default -> throw new BizException("不支持的个人信息段：" + section);
        };
    }

    private static ObjectNode education(JsonNode item) {
        String school = text(item, "school", 120, "学校");
        String major = text(item, "major", 120, "专业");
        String degree = enumValue(DEGREE_ALIASES, text(item, "degree", 32, "学历"));
        Integer startYear = integer(item, "startYear", 1950, 2100, "入学年份");
        Integer endYear = integer(item, "endYear", 1950, 2100, "毕业年份");
        if (school == null && major == null && degree == null && startYear == null && endYear == null) {
            return null;
        }
        if (startYear != null && endYear != null && startYear > endYear) {
            throw new BizException("入学年份不能晚于毕业年份：" + school + " " + startYear + "–" + endYear);
        }
        ObjectNode node = F.objectNode();
        putText(node, "school", school);
        putText(node, "major", major);
        putText(node, "degree", degree);
        putInt(node, "startYear", startYear);
        putInt(node, "endYear", endYear);
        return node.isEmpty() ? null : node;
    }

    private static ObjectNode experience(JsonNode item) {
        String company = text(item, "company", 120, "公司/项目");
        String title = text(item, "title", 120, "职位/角色");
        String type = enumValue(EXPERIENCE_TYPE_ALIASES, text(item, "type", 32, "经历类型"));
        String startDate = month(text(item, "startDate", 32, "开始时间"), "开始时间");
        String endDate = month(text(item, "endDate", 32, "结束时间"), "结束时间");
        String description = text(item, "description", 2000, "经历描述");
        // 只有时间没有公司/职位/内容，多半是模型把字段拆错了，留着也没用
        if (company == null && title == null && description == null) {
            return null;
        }
        ObjectNode node = F.objectNode();
        putText(node, "company", company);
        putText(node, "title", title);
        putText(node, "type", type);
        putText(node, "startDate", startDate);
        putText(node, "endDate", endDate);
        putText(node, "description", description);
        return node.isEmpty() ? null : node;
    }

    private static ObjectNode skill(JsonNode item) {
        String name = text(item, "name", 64, "技能名");
        if (name == null) {
            // 没有名字的技能没有任何意义，整条丢弃
            return null;
        }
        ObjectNode node = F.objectNode();
        putText(node, "name", name);
        // 熟练度只接受 1–5；模型写「精通」这种没法量化，宁可不填也不要假数字
        putInt(node, "level", integer(item, "level", 1, 5, "技能熟练度", true));
        return node;
    }

    private static ObjectNode award(JsonNode item) {
        return honor(item, "奖项");
    }

    private static ObjectNode certificate(JsonNode item) {
        return honor(item, "证书");
    }

    /** 荣誉奖项与证书同构：{name,date,detail}；没有名称的行无法在简历里展示，整条丢弃。 */
    private static ObjectNode honor(JsonNode item, String label) {
        String name = text(item, "name", 100, label + "名称");
        if (name == null) {
            return null;
        }
        ObjectNode node = F.objectNode();
        putText(node, "name", name);
        putText(node, "date", month(text(item, "date", 32, label + "时间"), label + "时间"));
        putText(node, "detail", text(item, "detail", 300, label + "说明"));
        return node;
    }

    private static String signature(String section, ObjectNode item) {
        return switch (section) {
            case "educations" -> key(item, "school") + "|" + key(item, "major") + "|" + key(item, "degree");
            case "experiences" -> key(item, "company") + "|" + key(item, "title") + "|" + key(item, "startDate");
            case "skills" -> key(item, "name");
            case "awards", "certificates" -> key(item, "name") + "|" + key(item, "date");
            default -> item.toString();
        };
    }

    private static String key(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText().trim().toLowerCase(Locale.ROOT);
    }

    private static void mergeMissing(ObjectNode target, ObjectNode source) {
        source.fields().forEachRemaining(entry -> {
            JsonNode current = target.get(entry.getKey());
            if ((current == null || current.isNull())
                && entry.getValue() != null && !entry.getValue().isNull()) {
                target.set(entry.getKey(), entry.getValue());
            }
        });
    }

    /** 文本字段：空白 → null；容器/布尔 → 类型错误；超长 → 拒绝 */
    private static String text(JsonNode node, String field, int max, String label) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isContainerNode() || value.isBoolean()) {
            throw new BizException(label + " 应为文本");
        }
        return trimmed(value.asText(), max, label);
    }

    private static String trimmed(String raw, int max, String field) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > max) {
            throw new BizException(field + " 超过 " + max + " 个字符，请精简后再保存");
        }
        return value;
    }

    private static String enumValue(Map<String, String> aliases, String value) {
        if (value == null) {
            return null;
        }
        String normalized = aliases.get(value);
        if (normalized != null) {
            return normalized;
        }
        normalized = aliases.get(value.toLowerCase(Locale.ROOT));
        // 认不出来就原样保留：这是展示字段，收敛只是让同一含义的写法统一，不该丢掉信息
        return normalized == null ? value : normalized;
    }

    /**
     * 整数：接受数字或纯数字字符串，空白 → null。
     *
     * @param tolerant 为 true 时，无法解析的值当 null 而不是报错（技能熟练度用）
     */
    private static Integer integer(JsonNode node, String field, int min, int max, String label) {
        return integer(node, field, min, max, label, false);
    }

    private static Integer integer(JsonNode node, String field, int min, int max, String label,
                                   boolean tolerant) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        Integer parsed = null;
        if (value.isIntegralNumber()) {
            parsed = value.asInt();
        } else if (value.isTextual()) {
            String text = value.asText().trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                parsed = Integer.valueOf(text);
            } catch (NumberFormatException ignored) {
                if (tolerant) {
                    return null;
                }
                throw new BizException(label + " 应为数字：" + text);
            }
        } else if (tolerant) {
            return null;
        } else {
            throw new BizException(label + " 应为数字");
        }
        if (parsed < min || parsed > max) {
            if (tolerant) {
                return null;
            }
            throw new BizException(label + " 需在 " + min + "–" + max + " 之间：" + parsed);
        }
        return parsed;
    }

    /** 月份归一：2026.3 / 2026/3 / 2026年3月 → 2026-03；present/现在 → 至今 */
    private static String month(String value, String label) {
        if (value == null) {
            return null;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (PRESENT_WORDS.contains(lower)) {
            return "至今";
        }
        Matcher matcher = MONTH.matcher(lower);
        if (!matcher.matches()) {
            return value;
        }
        int month = Integer.parseInt(matcher.group(2));
        if (month < 1 || month > 12) {
            throw new BizException(label + " 的月份需在 1–12 之间：" + value);
        }
        return matcher.group(1) + "-" + String.format("%02d", month);
    }

    private static void putText(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    private static void putInt(ObjectNode node, String field, Integer value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    private static String abbreviate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
