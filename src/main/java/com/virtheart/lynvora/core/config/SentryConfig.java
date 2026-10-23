package com.virtheart.lynvora.core.config;

import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Request;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 异常上报的过滤规则。
 *
 * <p>默认配置下 Sentry 的 {@code SentryExceptionResolver} 会把<b>所有</b>控制器异常都收上去，
 * 包括我们用 {@code @RestControllerAdvice} 正常处理掉的那些。这个项目里异常同时承担业务分支
 * （「确认已过期」「额度不足」「当前有多个对话正在进行」），原样上报只会把真正的缺陷淹掉，
 * 所以这里做两件事：
 *
 * <ol>
 *   <li>预期内的失败直接丢弃——它们已经变成正常响应，不是缺陷；</li>
 *   <li>剩下真正要上报的事件，先把请求头里的凭据摘掉再发。</li>
 * </ol>
 *
 * <p>第二条是必须的：{@code sentry.send-default-pii=true} 会把请求头一起带上，
 * 而我们的鉴权 token 就在 {@code Authorization} 里，不摘等于把会话凭据写进第三方存储。
 */
@Configuration(proxyBeanMethods = false)
public class SentryConfig {

    /**
     * 预期内的失败，按全限定名登记。
     *
     * <p>用字符串而不是直接引用类：这份清单只关心「是不是这几种」，不需要在编译期绑定；
     * 拼错的话 {@code SentryConfigTest} 会在 {@code Class.forName} 那步当场红。
     */
    static final Set<String> EXPECTED_FAILURES = Set.of(
        // 业务规则不满足：确认已过期、额度不足、并发闸拦住……
        "com.virtheart.lynvora.core.exception.BizException",
        // 会员/额度门禁：403 是设计的一部分，前端据此弹升级卡
        "com.virtheart.lynvora.core.exception.ResumeAccessException",
        // 未登录、无权限、无角色：401/403，不是缺陷
        "cn.dev33.satoken.exception.NotLoginException",
        "cn.dev33.satoken.exception.NotPermissionException",
        "cn.dev33.satoken.exception.NotRoleException",
        // 入参不合法：客户端的问题，响应里已经说清楚了
        "org.springframework.web.bind.MethodArgumentNotValidException",
        "org.springframework.web.method.annotation.HandlerMethodValidationException",
        "org.springframework.web.bind.MissingServletRequestParameterException",
        "org.springframework.web.method.annotation.MethodArgumentTypeMismatchException",
        "org.springframework.http.converter.HttpMessageNotReadableException",
        "org.springframework.web.multipart.MaxUploadSizeExceededException",
        // 爬虫与探针打过来的不存在路径
        "org.springframework.web.servlet.resource.NoResourceFoundException"
    );

    /** 请求头里的凭据，大小写不敏感 */
    private static final Set<String> SENSITIVE_HEADERS = Set.of(
        "authorization", "cookie", "set-cookie", "proxy-authorization");

    @Bean
    SentryOptions.BeforeSendCallback sentryBeforeSend() {
        return SentryConfig::filter;
    }

    /** 返回 null 表示丢弃这条事件；返回原事件表示照常上报 */
    static SentryEvent filter(SentryEvent event, Hint hint) {
        if (isExpectedFailure(event.getThrowable())) {
            return null;
        }
        scrubCredentials(event.getRequest());
        return event;
    }

    /** 顺着 cause 链找：Sentry 拿到的可能是包装过的异常，根因才说明问题 */
    static boolean isExpectedFailure(Throwable throwable) {
        Throwable current = throwable;
        // 上限只是防御异常链成环（自己 cause 自己）
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (EXPECTED_FAILURES.contains(current.getClass().getName())) {
                return true;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return false;
    }

    static void scrubCredentials(Request request) {
        if (request == null) {
            return;
        }
        Map<String, String> headers = request.getHeaders();
        if (headers == null || headers.isEmpty()) {
            return;
        }
        Map<String, String> safe = new LinkedHashMap<>(headers);
        safe.keySet().removeIf(name -> name != null
            && SENSITIVE_HEADERS.contains(name.toLowerCase(Locale.ROOT)));
        request.setHeaders(safe);
    }
}
