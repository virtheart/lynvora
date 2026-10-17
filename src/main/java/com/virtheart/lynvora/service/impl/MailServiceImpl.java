package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhMailTemplate;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.MailTemplateService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * 发信实现。
 *
 * <p>SMTP 参数全部来自 vh_config（后台可改），所以每次发送现场建 {@link JavaMailSenderImpl}，
 * 不用 Spring 的自动配置——yaml 里的固定连接改一次要重启，而配置表改完下一封就生效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailServiceImpl implements MailService {

    /** 占位符：{{key}}，容忍两侧空格 */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.]+)\\s*\\}\\}");

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ConfigService configService;
    private final MailTemplateService templateService;

    @Override
    public void send(String to, String templateCode, Map<String, Object> variables) {
        Map<String, String> mail = configService.group("mail");
        if (!isOn(mail.get("mail.enabled"))) {
            throw new BizException("邮件通道已关闭（系统配置 → 邮件 → 启用邮件）");
        }
        VhMailTemplate template = templateService.requireEnabled(templateCode);

        String subject = render(template.getSubject(), variables);
        String body = render(template.getBody(), variables);

        try {
            JavaMailSenderImpl sender = buildSender(mail);
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(
                mail.getOrDefault("mail.from_address", ""),
                mail.getOrDefault("mail.from_name", "Lynvora"),
                StandardCharsets.UTF_8.name()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, true);
            sender.send(message);
            log.info("邮件已发送: template={} to={}", templateCode, maskMail(to));
        } catch (MessagingException | java.io.UnsupportedEncodingException cause) {
            throw new BizException("邮件内容构造失败：" + cause.getMessage());
        } catch (MailException cause) {
            log.warn("邮件发送失败: template={} to={}", templateCode, maskMail(to), cause);
            throw new BizException("邮件发送失败：" + rootMessage(cause));
        }
    }

    @Override
    public void sendQuietly(String to, String templateCode, Map<String, Object> variables) {
        try {
            send(to, templateCode, variables);
        } catch (RuntimeException cause) {
            // 旁路功能：提醒发不出去不该把主流程带崩，但日志里必须留痕
            log.warn("邮件发送失败（已忽略）: template={} to={} reason={}", templateCode, maskMail(to),
                cause.getMessage());
        }
    }

    /** {{key}} 替换；缺变量渲染成空串——少一个名字不该让整封提醒发不出去 */
    private String render(String template, Map<String, Object> variables) {
        Map<String, Object> data = new HashMap<>();
        if (variables != null) {
            data.putAll(variables);
        }
        data.putIfAbsent("now", LocalDateTime.now().format(TIME_FORMAT));

        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            Object value = data.get(matcher.group(1));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : String.valueOf(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private JavaMailSenderImpl buildSender(Map<String, String> mail) {
        String host = mail.getOrDefault("mail.smtp_host", "");
        String username = mail.getOrDefault("mail.smtp_username", "");
        String password = mail.getOrDefault("mail.smtp_password", "");
        boolean ssl = "ssl".equalsIgnoreCase(mail.getOrDefault("mail.smtp_security", "ssl"));
        int port = parsePort(ssl ? mail.get("mail.smtp_port_ssl") : mail.get("mail.smtp_port_starttls"), ssl ? 465 : 587);

        if (host.isBlank() || username.isBlank() || password == null || password.isBlank()) {
            throw new BizException("SMTP 未配置完整（服务器地址 / 账号 / 密码）");
        }

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setUsername(username);
        sender.setPassword(password);
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        if (ssl) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
        }
        return sender;
    }

    private static int parsePort(String value, int fallback) {
        try {
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean isOn(String value) {
        return value != null && ("1".equals(value.trim()) || "true".equalsIgnoreCase(value.trim()));
    }

    /** 日志里只留域名：收件地址属于个人信息，整串落盘没必要 */
    private static String maskMail(String mail) {
        if (mail == null) {
            return "***";
        }
        int at = mail.indexOf('@');
        return at <= 0 ? "***" : mail.charAt(0) + "***" + mail.substring(at);
    }

    private static String rootMessage(Throwable cause) {
        Throwable cursor = cause;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        return cursor.getMessage() == null ? cause.getClass().getSimpleName() : cursor.getMessage();
    }
}
