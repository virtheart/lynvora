package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.profile.ProfileNormalizer;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.VhUserProfile;
import com.virtheart.lynvora.entity.dto.ProfileUpdateDTO;
import com.virtheart.lynvora.entity.vo.FileVO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.mapper.VhUserProfileMapper;
import com.virtheart.lynvora.service.UserProfileService;
import com.virtheart.lynvora.service.VhFileService;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserProfileServiceImpl implements UserProfileService {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    /** 完整度只看这五段：其他的填了加分，但缺了不影响判断。标签与个人信息表单的分段标题一致 */
    private static final List<String> MISSING_LABELS = List.of(
        "姓名", "教育经历", "工作 / 实习 / 项目经历", "技能", "目标岗位");

    /** 用户显式传了空值 → 清洗后字段消失 → 说明是要清空这一列，而不是「不修改」 */
    private static final Map<String, Consumer<VhUserProfile>> BASIC_CLEARERS = Map.ofEntries(
        Map.entry("realName", row -> row.setRealName(null)),
        Map.entry("phone", row -> row.setPhone(null)),
        Map.entry("email", row -> row.setEmail(null)),
        Map.entry("wechatId", row -> row.setWechatId(null)),
        Map.entry("qq", row -> row.setQq(null)),
        Map.entry("cityCode", row -> row.setCityCode(null)),
        Map.entry("jobStatus", row -> row.setJobStatus(null)),
        Map.entry("graduationYear", row -> row.setGraduationYear(null)),
        Map.entry("targetRole", row -> row.setTargetRole(null)),
        Map.entry("targetCity", row -> row.setTargetCity(null)),
        Map.entry("expectedSalary", row -> row.setExpectedSalary(null)),
        Map.entry("summary", row -> row.setSummary(null)));

    private final VhUserProfileMapper profileMapper;

    private final VhUserMapper userMapper;

    private final VhFileService fileService;


    @Override
    public ProfileVO get(Long userId) {
        return toVO(ensure(userId));
    }

    @Override
    @Transactional
    public ProfileVO updateBasic(Long userId, ProfileUpdateDTO dto) {
        VhUserProfile row = ensure(userId);
        if (dto == null) {
            return toVO(row);
        }
        // 基本字段与 AI 写入共用 normalizeBasic：空串归一成 null、枚举收敛、超长/越界拒绝。
        // 以前这里直接 trimToNull 落库，超长姓名要等 MySQL 报 Data too long 才炸成 500。
        ObjectNode basic = objectMapper.createObjectNode();
        putIfPresent(basic, "realName", dto.realName());
        putIfPresent(basic, "phone", dto.phone());
        putIfPresent(basic, "email", dto.email());
        putIfPresent(basic, "wechatId", dto.wechatId());
        putIfPresent(basic, "qq", dto.qq());
        putIfPresent(basic, "cityCode", dto.cityCode());
        putIfPresent(basic, "jobStatus", dto.jobStatus());
        if (dto.graduationYear() != null) {
            basic.put("graduationYear", dto.graduationYear());
        }
        putIfPresent(basic, "targetRole", dto.targetRole());
        putIfPresent(basic, "targetCity", dto.targetCity());
        putIfPresent(basic, "expectedSalary", dto.expectedSalary());
        putIfPresent(basic, "summary", dto.summary());
        JsonNode normalizedBasic = ProfileNormalizer.normalizeBasic(basic);
        applyBasicNode(row, normalizedBasic);
        // 传了值但被清洗成空（"" / 纯空格）= 用户想清空这一项；不这样处理，空值会被当成「不修改」
        basic.fieldNames().forEachRemaining(field -> {
            if (normalizedBasic.has(field)) {
                return;
            }
            Consumer<VhUserProfile> clearer = BASIC_CLEARERS.get(field);
            if (clearer != null) {
                clearer.accept(row);
            }
        });

        // 列表段同样是整段覆盖：用户表单里清空的控件会提交 ""，不能原样落库。
        // 这里允许清空（用户自己删光某段是合法操作），AI 路径在 applySection 里不允许。
        if (dto.educations() != null) {
            row.setEducations(writeJson(ProfileNormalizer.normalizeList(
                "educations", objectMapper.valueToTree(dto.educations()))));
        }
        if (dto.experiences() != null) {
            row.setExperiences(writeJson(ProfileNormalizer.normalizeList(
                "experiences", objectMapper.valueToTree(dto.experiences()))));
        }
        if (dto.skills() != null) {
            row.setSkills(writeJson(ProfileNormalizer.normalizeList(
                "skills", objectMapper.valueToTree(dto.skills()))));
        }
        if (dto.awards() != null) {
            row.setAwards(writeJson(ProfileNormalizer.normalizeList(
                "awards", objectMapper.valueToTree(dto.awards()))));
        }
        if (dto.certificates() != null) {
            row.setCertificates(writeJson(ProfileNormalizer.normalizeList(
                "certificates", objectMapper.valueToTree(dto.certificates()))));
        }
        profileMapper.updateById(row);
        return toVO(row);
    }

    @Override
    @Transactional
    public String updateAvatar(Long userId, MultipartFile file) {
        FileVO uploaded = fileService.upload(file, "avatar");
        VhFile row = fileService.getById(uploaded.id());
        if (row == null) {
            throw new BizException(500, "头像文件记录不存在");
        }
        userMapper.update(null, Wrappers.<VhUser>lambdaUpdate()
            .eq(VhUser::getId, userId)
            .set(VhUser::getAvatar, row.getObjectKey()));
        return uploaded.url();
    }

    /** 只把 DTO 里「显式传了值」的字段放进待清洗对象，null 表示不动这一项 */
    private static void putIfPresent(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    /**
     * 批量写入。一次确认可能同时改动基本信息、教育、经历、技能、奖项、证书与自我描述，
     * 全部清洗完才落一次库——一张确认卡对应一次事务，不会出现「确认了三段、只写进两段」。
     */
    @Override
    @Transactional
    public ProfileVO applySections(Long userId, Map<String, String> sections) {
        if (sections == null || sections.isEmpty()) {
            throw new BizException("没有要更新的个人信息内容");
        }
        VhUserProfile row = ensure(userId);
        sections.forEach((section, payload) -> applySection(row, section, payload));
        profileMapper.updateById(row);
        return toVO(row);
    }

    /** 真正落库的唯一入口：用户确认后才会走到这里。内容一律先清洗，空结果直接拒绝 */
    private void applySection(VhUserProfile row, String section, String payload) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            switch (section) {
                case "educations" -> row.setEducations(writeJson(
                    requireContent(section, ProfileNormalizer.normalizeList(section, node))));
                case "experiences" -> row.setExperiences(writeJson(
                    requireContent(section, ProfileNormalizer.normalizeList(section, node))));
                case "skills" -> row.setSkills(writeJson(
                    requireContent(section, ProfileNormalizer.normalizeList(section, node))));
                case "awards" -> row.setAwards(writeJson(
                    requireContent(section, ProfileNormalizer.normalizeList(section, node))));
                case "certificates" -> row.setCertificates(writeJson(
                    requireContent(section, ProfileNormalizer.normalizeList(section, node))));
                case "summary" -> row.setSummary(ProfileNormalizer.normalizeSummary(node));
                case "basic" -> applyBasicNode(row,
                    requireContent(section, ProfileNormalizer.normalizeBasic(node)));
                default -> throw new BizException("不支持的个人信息段：" + section);
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException("变更内容不是合法 JSON");
        }
    }

    /**
     * AI 路径不接受「清洗后为空」：那说明模型给的内容没有有效字段（例如只写了 {"level":""}），
     * 真落库等于把用户已有资料清空。用户要清空，走个人中心自己删。
     */
    private <T extends JsonNode> T requireContent(String section, T normalized) {
        if (ProfileNormalizer.isEmpty(normalized)) {
            throw new BizException(ProfileNormalizer.label(section)
                + " 清洗后没有任何有效内容，请补充完整后再确认");
        }
        return normalized;
    }

    @Override
    public Object section(Long userId, String section) {
        VhUserProfile row = ensure(userId);
        return switch (section) {
            case "educations" -> readList(row.getEducations());
            case "experiences" -> readList(row.getExperiences());
            case "skills" -> readList(row.getSkills());
            case "awards" -> readList(row.getAwards());
            case "certificates" -> readList(row.getCertificates());
            case "summary" -> row.getSummary();
            case "basic" -> Map.of(
                "realName", row.getRealName() == null ? "" : row.getRealName(),
                "jobStatus", row.getJobStatus() == null ? "" : row.getJobStatus(),
                "targetRole", row.getTargetRole() == null ? "" : row.getTargetRole());
            default -> null;
        };
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> sectionList(Long userId, String section) {
        Object value = section(userId, section);
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private void applyBasicNode(VhUserProfile row, JsonNode node) {
        if (node.hasNonNull("realName")) row.setRealName(trimToNull(node.get("realName").asText()));
        if (node.hasNonNull("phone")) row.setPhone(trimToNull(node.get("phone").asText()));
        if (node.hasNonNull("email")) row.setEmail(trimToNull(node.get("email").asText()));
        if (node.hasNonNull("wechatId")) row.setWechatId(trimToNull(node.get("wechatId").asText()));
        if (node.hasNonNull("qq")) row.setQq(trimToNull(node.get("qq").asText()));
        if (node.hasNonNull("cityCode")) row.setCityCode(trimToNull(node.get("cityCode").asText()));
        if (node.hasNonNull("jobStatus")) row.setJobStatus(trimToNull(node.get("jobStatus").asText()));
        if (node.hasNonNull("graduationYear")) row.setGraduationYear(node.get("graduationYear").asInt());
        if (node.hasNonNull("targetRole")) row.setTargetRole(trimToNull(node.get("targetRole").asText()));
        if (node.hasNonNull("targetCity")) row.setTargetCity(trimToNull(node.get("targetCity").asText()));
        if (node.hasNonNull("expectedSalary")) {
            row.setExpectedSalary(trimToNull(node.get("expectedSalary").asText()));
        }
        if (node.hasNonNull("summary")) row.setSummary(trimToNull(node.get("summary").asText()));
    }

    private VhUserProfile ensure(Long userId) {
        VhUserProfile row = profileMapper.selectOne(Wrappers.<VhUserProfile>lambdaQuery()
            .eq(VhUserProfile::getUserId, userId)
            .last("LIMIT 1"));
        if (row != null) {
            return row;
        }
        row = new VhUserProfile();
        row.setUserId(userId);
        profileMapper.insert(row);
        return row;
    }

    private ProfileVO toVO(VhUserProfile row) {
        List<Map<String, Object>> educations = readList(row.getEducations());
        List<Map<String, Object>> experiences = readList(row.getExperiences());
        List<Map<String, Object>> skills = readList(row.getSkills());
        List<Map<String, Object>> awards = readList(row.getAwards());
        List<Map<String, Object>> certificates = readList(row.getCertificates());

        List<String> missing = new ArrayList<>();
        if (isBlank(row.getRealName())) {
            missing.add(MISSING_LABELS.get(0));
        }
        if (educations.isEmpty()) {
            missing.add(MISSING_LABELS.get(1));
        }
        if (experiences.isEmpty()) {
            missing.add(MISSING_LABELS.get(2));
        }
        if (skills.isEmpty()) {
            missing.add(MISSING_LABELS.get(3));
        }
        if (isBlank(row.getTargetRole())) {
            missing.add(MISSING_LABELS.get(4));
        }
        int completeness = (MISSING_LABELS.size() - missing.size()) * 100 / MISSING_LABELS.size();

        return new ProfileVO(row.getRealName(), row.getPhone(), row.getEmail(), row.getWechatId(),
            row.getQq(), row.getCityCode(), row.getJobStatus(), row.getGraduationYear(),
            row.getTargetRole(), row.getTargetCity(), row.getExpectedSalary(), row.getSummary(),
            educations, experiences, skills, awards, certificates, completeness, missing);
    }

    private static List<Map<String, Object>> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception ex) {
            log.warn("个人信息 JSON 段解析失败：{}", ex.getMessage());
            return List.of();
        }
    }

    private static String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new BizException("内容无法序列化");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

}
