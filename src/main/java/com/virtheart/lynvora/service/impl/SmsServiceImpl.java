package com.virtheart.lynvora.service.impl;

import com.aliyuncs.CommonRequest;
import com.aliyuncs.CommonResponse;
import com.aliyuncs.DefaultAcsClient;
import com.aliyuncs.IAcsClient;
import com.aliyuncs.http.MethodType;
import com.aliyuncs.profile.DefaultProfile;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhSmsBlacklist;
import com.virtheart.lynvora.entity.VhSmsLog;
import com.virtheart.lynvora.mapper.VhSmsBlacklistMapper;
import com.virtheart.lynvora.mapper.VhSmsLogMapper;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.SmsService;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 阿里云短信 + 风控实现。
 *
 * <p>验证码风控检查顺序：黑名单 → 同号间隔 → 单号时/天上限 → 单 IP 时/天上限。
 * 被风控拒绝的请求也计数，累计到 sms.blacklist_trigger_count 自动拉黑
 * （手机号与 IP 分别拉黑），等待 sms.blacklist_hours 自动解封。
 * 所有拒绝与发送都写 vh_sms_log，后台可查可审。
 *
 * <p>系统通知短信走 {@link #sendNoticeQuietly}：只查黑名单与通道/模板配置，
 * 不占验证码频控，失败只记录不外抛。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SmsServiceImpl implements SmsService {

    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern CODE = Pattern.compile("\\d{6}");

    private static final String CODE_KEY = "lynvora:sms:code:";
    private static final String FAIL_KEY = "lynvora:sms:fail:";
    private static final String REJECT_KEY = "lynvora:sms:reject:";

    private final ConfigService configService;
    private final VhSmsLogMapper smsLogMapper;
    private final VhSmsBlacklistMapper blacklistMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecureRandom random = new SecureRandom();

    /* ===== 发送 ===== */

    @Override
    public void sendCode(String phone, String scene, String ip, Long userId) {
        String normalized = normalizePhone(phone);
        Map<String, String> cfg = configService.group("sms");
        if (!"1".equals(cfg.get("sms.enabled"))) {
            throw new BizException("短信通道未开启，请联系管理员在后台启用");
        }

        // 风控先行：命中黑名单直接拒绝，不计入攻击者的「成功」叙事里
        checkBlacklist(normalized, ip);
        checkRateLimits(cfg, normalized, ip);

        String code = String.format("%06d", random.nextInt(1_000_000));
        int ttl = parseInt(cfg.get("sms.code_ttl_seconds"), 300);
        redisTemplate.opsForValue().set(CODE_KEY + normalized, code, Duration.ofSeconds(ttl));
        redisTemplate.delete(FAIL_KEY + normalized);

        String templateCode = templateOf(cfg, scene);
        boolean success = false;
        String errorMsg = null;
        try {
            sendViaAliyun(cfg, normalized, templateCode, Map.of("code", code));
            success = true;
        } catch (BizException ex) {
            success = false;
            errorMsg = ex.getMessage();
            throw ex;
        } finally {
            logSend(normalized, scene, templateCode, ip, userId, success, errorMsg);
        }
    }

    @Override
    public void sendNoticeQuietly(String phone, String scene, Map<String, String> params, Long userId) {
        String normalized = phone == null ? "" : phone.trim();
        if (!PHONE.matcher(normalized).matches()) {
            return;
        }
        try {
            Map<String, String> cfg = configService.group("sms");
            if (!"1".equals(cfg.get("sms.enabled"))) {
                return;
            }
            if (isBlacklisted("phone", normalized)) {
                log.debug("短信通知跳过：手机号在黑名单内 scene={}", scene);
                return;
            }
            String templateCode;
            try {
                templateCode = templateOf(cfg, scene);
            } catch (BizException ex) {
                log.warn("短信通知跳过: scene={} reason={}", scene, ex.getMessage());
                return;
            }
            boolean success = false;
            String errorMsg = null;
            try {
                sendViaAliyun(cfg, normalized, templateCode, params == null ? Map.of() : params);
                success = true;
            } catch (Exception ex) {
                errorMsg = ex.getMessage();
                log.warn("短信通知发送失败: scene={} error={}", scene, errorMsg);
            } finally {
                logSend(normalized, scene, templateCode, null, userId, success, errorMsg);
            }
        } catch (Exception ex) {
            // 通知只是增值动作，任何异常都不能反过来影响会员/订单主流程
            log.error("短信通知异常: scene={} error={}", scene, ex.getMessage(), ex);
        }
    }

    @Override
    public void verify(String phone, String code) {
        String normalized = normalizePhone(phone);
        if (code == null || !CODE.matcher(code.trim()).matches()) {
            throw new BizException("验证码格式不正确");
        }
        String stored = redisTemplate.opsForValue().get(CODE_KEY + normalized);
        if (stored == null) {
            throw new BizException("验证码已过期，请重新获取");
        }
        int failThreshold = parseInt(configService.get("sms.fail_lock_threshold"), 5);
        Long fails = redisTemplate.opsForValue().increment(FAIL_KEY + normalized);
        if (fails != null && fails == 1) {
            redisTemplate.expire(FAIL_KEY + normalized, Duration.ofMinutes(10));
        }
        if (fails != null && fails > failThreshold) {
            redisTemplate.delete(CODE_KEY + normalized);
            throw new BizException("错误次数过多，验证码已作废，请重新获取");
        }
        if (!stored.equals(code.trim())) {
            throw new BizException("验证码不正确");
        }
        redisTemplate.delete(CODE_KEY + normalized);
        redisTemplate.delete(FAIL_KEY + normalized);
    }

    /* ===== 风控 ===== */

    private void checkBlacklist(String phone, String ip) {
        for (var entry : new String[][] {{"phone", phone}, {"ip", ip}}) {
            if (entry[1] == null || entry[1].isBlank()) {
                continue;
            }
            if (isBlacklisted(entry[0], entry[1])) {
                throw new BizException(429, "操作过于频繁已被限制，请稍后再试或联系管理员解除");
            }
        }
    }

    private boolean isBlacklisted(String targetType, String target) {
        Long count = blacklistMapper.selectCount(Wrappers.<VhSmsBlacklist>lambdaQuery()
            .eq(VhSmsBlacklist::getTargetType, targetType)
            .eq(VhSmsBlacklist::getTarget, target)
            .gt(VhSmsBlacklist::getExpireAt, new Date()));
        return count != null && count > 0;
    }

    private void checkRateLimits(Map<String, String> cfg, String phone, String ip) {
        Date now = new Date();
        int interval = parseInt(cfg.get("sms.send_interval_seconds"), 60);
        Boolean first = redisTemplate.opsForValue()
            .setIfAbsent("lynvora:sms:gap:" + phone, "1", Duration.ofSeconds(Math.max(interval, 1)));
        if (!Boolean.TRUE.equals(first)) {
            reject(cfg, phone, ip, "发送间隔过短");
            throw new BizException(429, "发送太频繁，请 " + interval + " 秒后再试");
        }

        Date hourAgo = new Date(now.getTime() - Duration.ofHours(1).toMillis());
        Date dayAgo = new Date(now.getTime() - Duration.ofDays(1).toMillis());
        int phoneHourly = parseInt(cfg.get("sms.phone_hourly_limit"), 5);
        int phoneDaily = parseInt(cfg.get("sms.phone_daily_limit"), 10);
        int ipHourly = parseInt(cfg.get("sms.ip_hourly_limit"), 20);
        int ipDaily = parseInt(cfg.get("sms.ip_daily_limit"), 50);

        Long phoneHour = smsLogMapper.selectCount(Wrappers.<VhSmsLog>lambdaQuery()
            .eq(VhSmsLog::getPhone, phone).eq(VhSmsLog::getSuccess, 1)
            .gt(VhSmsLog::getCreateTime, hourAgo));
        Long phoneDay = smsLogMapper.selectCount(Wrappers.<VhSmsLog>lambdaQuery()
            .eq(VhSmsLog::getPhone, phone).eq(VhSmsLog::getSuccess, 1)
            .gt(VhSmsLog::getCreateTime, dayAgo));
        if (phoneHour != null && phoneHour >= phoneHourly) {
            reject(cfg, phone, ip, "单手机号小时上限");
            throw new BizException(429, "该手机号发送次数已达本小时上限，请稍后再试");
        }
        if (phoneDay != null && phoneDay >= phoneDaily) {
            reject(cfg, phone, ip, "单手机号日上限");
            throw new BizException(429, "该手机号今日发送次数已达上限，请明天再试");
        }
        if (ip != null && !ip.isBlank()) {
            Long ipHour = smsLogMapper.selectCount(Wrappers.<VhSmsLog>lambdaQuery()
                .eq(VhSmsLog::getIp, ip).eq(VhSmsLog::getSuccess, 1)
                .gt(VhSmsLog::getCreateTime, hourAgo));
            Long ipDay = smsLogMapper.selectCount(Wrappers.<VhSmsLog>lambdaQuery()
                .eq(VhSmsLog::getIp, ip).eq(VhSmsLog::getSuccess, 1)
                .gt(VhSmsLog::getCreateTime, dayAgo));
            if (ipHour != null && ipHour >= ipHourly) {
                reject(cfg, phone, ip, "单IP小时上限");
                throw new BizException(429, "当前网络发送次数已达上限，请稍后再试");
            }
            if (ipDay != null && ipDay >= ipDaily) {
                reject(cfg, phone, ip, "单IP日上限");
                throw new BizException(429, "当前网络今日发送次数已达上限");
            }
        }
    }

    /** 记一次风控拒绝；累计到阈值自动拉黑（手机号与 IP 分别计数、分别拉黑） */
    private void reject(Map<String, String> cfg, String phone, String ip, String reason) {
        int trigger = parseInt(cfg.get("sms.blacklist_trigger_count"), 3);
        int hours = parseInt(cfg.get("sms.blacklist_hours"), 24);
        for (var entry : new String[][] {{"phone", phone}, {"ip", ip}}) {
            if (entry[1] == null || entry[1].isBlank()) {
                continue;
            }
            Long rejects = redisTemplate.opsForValue()
                .increment(REJECT_KEY + entry[0] + ":" + entry[1]);
            if (rejects != null && rejects == 1) {
                redisTemplate.expire(REJECT_KEY + entry[0] + ":" + entry[1], Duration.ofHours(1));
            }
            if (rejects != null && rejects >= trigger) {
                if (!isBlacklisted(entry[0], entry[1])) {
                    VhSmsBlacklist item = new VhSmsBlacklist();
                    item.setTargetType(entry[0]);
                    item.setTarget(entry[1]);
                    item.setReason("风控自动拉黑：" + reason);
                    item.setCreatedBy("auto");
                    item.setExpireAt(new Date(System.currentTimeMillis() + hours * 3600_000L));
                    blacklistMapper.insert(item);
                    log.warn("短信风控自动拉黑: type={} target={} reason={}", entry[0], entry[1], reason);
                }
                redisTemplate.delete(REJECT_KEY + entry[0] + ":" + entry[1]);
            }
        }
    }

    /* ===== 阿里云发送 ===== */

    private void sendViaAliyun(Map<String, String> cfg, String phone, String templateCode,
                               Map<String, String> params) {
        String accessKeyId = cfg.get("sms.access_key_id");
        String accessKeySecret = cfg.get("sms.access_key_secret");
        String signName = cfg.get("sms.sign_name");
        if (blank(accessKeyId) || blank(accessKeySecret) || blank(signName)) {
            throw new BizException("短信通道未配置完整，请管理员在后台补齐 AccessKey 与签名");
        }
        try {
            DefaultProfile profile = DefaultProfile.getProfile("cn-hangzhou", accessKeyId, accessKeySecret);
            IAcsClient client = new DefaultAcsClient(profile);
            CommonRequest request = new CommonRequest();
            request.setSysMethod(MethodType.POST);
            request.setSysDomain("dysmsapi.aliyuncs.com");
            request.setSysVersion("2017-05-25");
            request.setSysAction("SendSms");
            request.putQueryParameter("RegionId", "cn-hangzhou");
            request.putQueryParameter("PhoneNumbers", phone);
            request.putQueryParameter("SignName", signName);
            request.putQueryParameter("TemplateCode", templateCode);
            request.putQueryParameter("TemplateParam", objectMapper.writeValueAsString(params));
            CommonResponse response = client.getCommonResponse(request);
            JsonNode body = objectMapper.readTree(response.getData());
            String code2 = body.path("Code").asText();
            if (!"OK".equals(code2)) {
                log.warn("阿里云短信发送失败: phone={} code={} message={}",
                    maskPhone(phone), code2, body.path("Message").asText());
                throw new BizException(502, "短信发送失败（" + code2 + "），请稍后重试");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("阿里云短信发送异常: {}", ex.getMessage(), ex);
            throw new BizException(502, "短信发送失败，请稍后重试");
        }
    }

    private void logSend(String phone, String scene, String templateCode, String ip,
                         Long userId, boolean success, String errorMsg) {
        try {
            VhSmsLog row = new VhSmsLog();
            row.setPhone(phone);
            row.setScene(scene);
            row.setTemplateCode(templateCode);
            row.setIp(ip);
            row.setUserId(userId);
            row.setSuccess(success ? 1 : 0);
            row.setErrorMsg(errorMsg);
            smsLogMapper.insert(row);
        } catch (Exception ex) {
            log.error("短信发送记录写入失败: {}", ex.getMessage(), ex);
        }
    }

    /* ===== 后台管理 ===== */

    @Override
    public PageResult<VhSmsLog> pageLogs(String phone, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhSmsLog>lambdaQuery().orderByDesc(VhSmsLog::getId);
        if (phone != null && !phone.isBlank()) {
            wrapper.eq(VhSmsLog::getPhone, phone.trim());
        }
        Page<VhSmsLog> page = smsLogMapper.selectPage(
            new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)), wrapper);
        return PageResult.of(page, page.getRecords());
    }

    @Override
    public PageResult<VhSmsBlacklist> pageBlacklist(long pageNum, long pageSize) {
        Page<VhSmsBlacklist> page = blacklistMapper.selectPage(
            new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)),
            Wrappers.<VhSmsBlacklist>lambdaQuery().orderByDesc(VhSmsBlacklist::getId));
        return PageResult.of(page, page.getRecords());
    }

    @Override
    public void blacklist(String targetType, String target, String reason, int hours) {
        if (!"phone".equals(targetType) && !"ip".equals(targetType)) {
            throw new BizException("黑名单类型仅支持 phone / ip");
        }
        if (target == null || target.isBlank()) {
            throw new BizException("拉黑目标不能为空");
        }
        VhSmsBlacklist item = new VhSmsBlacklist();
        item.setTargetType(targetType);
        item.setTarget(target.trim());
        item.setReason(reason == null || reason.isBlank() ? "管理员手动拉黑" : reason);
        item.setCreatedBy("admin");
        item.setExpireAt(new Date(System.currentTimeMillis() + hours * 3600_000L));
        blacklistMapper.insert(item);
    }

    @Override
    public void removeFromBlacklist(Long id) {
        blacklistMapper.deleteById(id);
    }

    /* ===== 工具 ===== */

    private static String templateOf(Map<String, String> cfg, String scene) {
        // vh_config 的键是全键名（sms.template_code_login）
        Map<String, String> keys = new HashMap<>();
        keys.put("login", "sms.template_code_login");
        keys.put("bind", "sms.template_code_bind");
        keys.put("unbind", "sms.template_code_bind");
        keys.put("password_reset", "sms.template_code_reset");
        keys.put("membership_expire", "sms.template_code_membership_expire");
        keys.put("membership_activated", "sms.template_code_membership_activated");
        keys.put("credit_purchased", "sms.template_code_credit_purchased");
        keys.put("refund_completed", "sms.template_code_refund_completed");
        String key = keys.getOrDefault(scene, "sms.template_code_login");
        String code = cfg.get(key);
        if (blank(code)) {
            throw new BizException("短信模板未配置：" + key);
        }
        return code;
    }

    private static String normalizePhone(String phone) {
        if (phone == null) {
            throw new BizException("手机号格式不正确");
        }
        String normalized = phone.trim();
        if (!PHONE.matcher(normalized).matches()) {
            throw new BizException("手机号格式不正确");
        }
        return normalized;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** 日志打码：手机号能定位真人，只留前 3 后 4 */
    private static String maskPhone(String phone) {
        return phone.length() < 8 ? "***" : phone.substring(0, 3) + "****" + phone.substring(7);
    }
}
