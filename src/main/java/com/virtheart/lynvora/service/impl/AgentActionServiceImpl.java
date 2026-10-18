package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.profile.ProfileNormalizer;
import com.virtheart.lynvora.entity.VhAgentAction;
import com.virtheart.lynvora.entity.dto.ApplicationEventDTO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.mapper.VhAgentActionMapper;
import com.virtheart.lynvora.service.AgentActionService;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.UserProfileService;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 待确认动作的唯一执行点。模型只能 propose，apply 只由用户点确认卡片触发。
 *
 * <p>每个 kind 的 payload 结构在这里重新校验一遍——不能因为「是模型写的」就信它，
 * 落库前的最后一道关必须自己守。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentActionServiceImpl implements AgentActionService {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private static final List<String> KINDS = List.of("profile_update", "application_event");

    private static final List<String> PROFILE_SECTIONS =
        List.of("basic", "educations", "experiences", "skills", "summary");

    private static final List<String> STAGES =
        List.of("applied", "assessment", "interview", "intent", "offer", "closed");

    private final VhAgentActionMapper actionMapper;

    private final UserProfileService profileService;

    private final ApplicationService applicationService;

    @Override
    @Transactional
    public VhAgentAction propose(Long userId, String kind, String section, String payload,
                                String summary) {
        if (kind == null || !KINDS.contains(kind)) {
            throw new BizException("不支持的动作类型：" + kind);
        }
        if (payload == null || payload.isBlank()) {
            throw new BizException("动作内容不能为空");
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(payload);
        } catch (Exception ex) {
            throw new BizException("动作内容不是合法 JSON");
        }

        // 提议阶段就清洗：确认卡上展示的摘要、以及用户点确认后真正落库的内容必须是同一份，
        // 否则会出现「卡片说 3 条技能、实际写进去 1 条」这种对不上的情况。
        String stored;
        String autoSummary;
        if ("profile_update".equals(kind)) {
            if (section == null || !PROFILE_SECTIONS.contains(section)) {
                throw new BizException("不支持的个人信息段：" + section);
            }
            JsonNode normalized = normalizeProfileSection(section, node);
            if (ProfileNormalizer.isEmpty(normalized)) {
                throw new BizException(ProfileNormalizer.label(section)
                    + " 清洗后没有有效内容（空白值不算），请让用户补充后再试");
            }
            stored = write(normalized);
            autoSummary = ProfileNormalizer.describe(section, normalized);
        } else {
            JsonNode normalized = normalizeApplicationEvent(userId, node);
            stored = write(normalized);
            autoSummary = "投递进展：" + normalized.path("stage").asText()
                + " · " + normalized.path("at").asText();
        }

        VhAgentAction action = new VhAgentAction();
        action.setUserId(userId);
        action.setKind(kind);
        action.setSection(section);
        action.setPayload(stored);
        action.setSummary(abbreviate(summary, 500, autoSummary));
        action.setStatus("pending");
        actionMapper.insert(action);
        return action;
    }

    private JsonNode normalizeProfileSection(String section, JsonNode node) {
        return switch (section) {
            case "educations" -> ProfileNormalizer.normalizeList(section, node);
            case "experiences" -> ProfileNormalizer.normalizeList(section, node);
            case "skills" -> ProfileNormalizer.normalizeList(section, node);
            case "basic" -> ProfileNormalizer.normalizeBasic(node);
            case "summary" -> {
                String text = ProfileNormalizer.normalizeSummary(node);
                if (text == null) {
                    throw new BizException("自我描述不能为空");
                }
                yield objectMapper.getNodeFactory().textNode(text);
            }
            default -> throw new BizException("不支持的个人信息段：" + section);
        };
    }

    /**
     * 投递进展在这里做第二遍校验。工具层已经归一过 stage，但 propose 是公共入口，
     * 未来别的地方写进来也必须守同样的约束；applicationId 还额外校验归属——
     * 模型拿到别人的 id 也写不进来。
     */
    private JsonNode normalizeApplicationEvent(Long userId, JsonNode node) {
        long applicationId = node.path("applicationId").asLong(0);
        if (applicationId <= 0) {
            throw new BizException("缺少有效的 applicationId");
        }
        boolean owned = applicationService.mine(userId).stream()
            .anyMatch(row -> row.id() != null && row.id() == applicationId);
        if (!owned) {
            throw new BizException("投递记录不存在或不属于当前用户：" + applicationId);
        }
        String stage = node.path("stage").asText("").trim();
        if (!STAGES.contains(stage)) {
            throw new BizException("非法阶段：" + stage + "，可用 applied/assessment/interview/intent/offer/closed");
        }
        String at = node.path("at").asText("").trim();
        LocalDate date;
        try {
            date = at.isEmpty() ? LocalDate.now() : LocalDate.parse(at);
        } catch (Exception ex) {
            throw new BizException("日期格式应为 yyyy-MM-dd：" + at);
        }
        String step = text(node, "step", 64, "子步骤");
        String note = text(node, "note", 500, "备注");
        ObjectNode out = objectMapper.createObjectNode();
        out.put("applicationId", String.valueOf(applicationId));
        out.put("stage", stage);
        out.put("at", date.toString());
        if (step != null) {
            out.put("step", step);
        }
        if (note != null) {
            out.put("note", note);
        }
        return out;
    }

    private static String text(JsonNode node, String field, int max, String label) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String trimmed = value.asText().trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > max) {
            throw new BizException(label + " 超过 " + max + " 个字符，请精简");
        }
        return trimmed;
    }

    private String write(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception ex) {
            throw new BizException("动作内容无法序列化");
        }
    }

    /** 摘要列是 varchar(500)：卡片标题超长只会让落库报错，这里截一下不影响语义 */
    private static String abbreviate(String summary, int max, String fallback) {
        String value = summary == null || summary.isBlank() ? fallback : summary.trim();
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    @Override
    @Transactional
    public Applied apply(Long userId, Long actionId) {
        VhAgentAction action = owned(userId, actionId);
        if (!"pending".equals(action.getStatus())) {
            throw new BizException("这条操作已经处理过了");
        }
        ProfileVO profile = null;
        switch (action.getKind()) {
            case "profile_update" -> profile = profileService.applySection(
                userId, action.getSection(), action.getPayload());
            case "application_event" -> applyApplicationEvent(userId, action.getPayload());
            default -> throw new BizException("不支持的动作类型：" + action.getKind());
        }
        action.setStatus("applied");
        action.setAppliedTime(new Date());
        actionMapper.updateById(action);
        return new Applied(action.getKind(), profile);
    }

    @Override
    @Transactional
    public void reject(Long userId, Long actionId) {
        VhAgentAction action = owned(userId, actionId);
        if (!"pending".equals(action.getStatus())) {
            return;
        }
        action.setStatus("rejected");
        action.setAppliedTime(new Date());
        actionMapper.updateById(action);
    }

    private void applyApplicationEvent(Long userId, String payload) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            long applicationId = node.path("applicationId").asLong(0);
            String stage = node.path("stage").asText("");
            if (applicationId <= 0) {
                throw new BizException("缺少 applicationId");
            }
            if (!STAGES.contains(stage)) {
                throw new BizException("非法阶段：" + stage);
            }
            LocalDate at = node.hasNonNull("at")
                ? LocalDate.parse(node.get("at").asText()) : LocalDate.now();
            String step = node.hasNonNull("step") ? node.get("step").asText() : null;
            String note = node.hasNonNull("note") ? node.get("note").asText() : null;
            applicationService.addEvent(userId, applicationId,
                new ApplicationEventDTO(stage, blankToNull(step), at, blankToNull(note)));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException("进展内容不合法：" + ex.getMessage());
        }
    }

    private VhAgentAction owned(Long userId, Long actionId) {
        VhAgentAction action = actionId == null ? null : actionMapper.selectById(actionId);
        if (action == null || !action.getUserId().equals(userId)) {
            throw BizException.notFound("操作不存在");
        }
        return action;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
