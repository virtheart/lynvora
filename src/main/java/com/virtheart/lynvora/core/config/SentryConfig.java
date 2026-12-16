package com.virtheart.lynvora.core.config;

import io.sentry.Breadcrumb;
import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentrySpan;
import io.sentry.protocol.SentryTransaction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 异常上报的过滤规则。
 *
 * <p>真正把异常送到 Sentry 的是 {@code sentry-logback} 桥：{@code @RestControllerAdvice}
 * 会先把控制器异常吃掉，Sentry 自带的异常解析器轮不到。所以事件来源是
 * {@code GlobalExceptionHandler} 与各处 {@code log.error}，这个类负责在发送前做两件事：
 *
 * <ol>
 *   <li>预期内的失败直接丢弃——这个项目里异常同时承担业务分支（「确认已过期」「额度不足」
 *       「当前有多个对话正在进行」），原样上报只会把真正的缺陷淹掉；</li>
 *   <li>剩下真正要上报的事件与链路，先把请求头、URL/query 里的一次性凭据摘掉再发。</li>
 * </ol>
 *
 * <p>第二条是必须的：即使 {@code send-default-pii=false}，微信回调的
 * {@code code}/{@code state}、出网请求里的 {@code secret} 仍会出现在 URL 与 span 数据里。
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

    /**
     * URL/query 里的一次性凭据：登录票据、微信回调的 code/state、出网拿 access_token 的 secret。
     *
     * <p>命中后不逐项打码，整段 query 直接替换——query 里其余参数对排查链路没有价值，
     * 只留路径即可，避免漏掉某个没登记的口令参数。
     */
    private static final Pattern SENSITIVE_QUERY = Pattern.compile(
        "(^|[?&])(ticket|pending_ticket|code|state|token|secret|access_token|refresh_token)=[^&#]*",
        Pattern.CASE_INSENSITIVE);

    private static final String SCRUBBED = "[已脱敏]";

    @Bean
    SentryOptions.BeforeSendCallback sentryBeforeSend() {
        return SentryConfig::filter;
    }

    /**
     * 链路事件也要过一遍：请求 URL 与出网 span 的 {@code http.query} 都带着上面这些参数。
     *
     * <p>异步链路的模型回合里没有异常，这个回调是唯一能在发送前改链路数据的地方。
     */
    @Bean
    SentryOptions.BeforeSendTransactionCallback sentryBeforeSendTransaction() {
        return SentryConfig::filterTransaction;
    }

    /** 返回 null 表示丢弃这条事件；返回原事件表示照常上报 */
    static SentryEvent filter(SentryEvent event, Hint hint) {
        if (isExpectedFailure(event.getThrowable())) {
            return null;
        }
        scrubRequest(event.getRequest());
        scrubBreadcrumbs(event.getBreadcrumbs());
        return event;
    }

    static SentryTransaction filterTransaction(SentryTransaction transaction, Hint hint) {
        scrubRequest(transaction.getRequest());
        scrubBreadcrumbs(transaction.getBreadcrumbs());
        for (SentrySpan span : transaction.getSpans()) {
            Map<String, Object> data = span.getData();
            if (data == null || data.isEmpty()) {
                continue;
            }
            Map<String, Object> safe = new LinkedHashMap<>(data);
            if (scrubData(safe)) {
                span.setData(safe);
            }
        }
        return transaction;
    }

    /** 顺着 cause 链找：Sentry 拿到的可能是包装过的异常，根因才说明问题 */
    static boolean isExpectedFailure(Throwable throwable) {
        Throwable current = throwable;
        // 上限只是防御异常链成环（自己 cause 自己）
        for (int depth = 0; current != null && depth < 16; depth++) {
            // BizException 按状态码分：4xx 是业务分支，5xx 是「业务语义包着内部故障」，必须上报
            if (current instanceof com.virtheart.lynvora.core.exception.BizException biz) {
                return biz.getStatus() < 500;
            }
            if (EXPECTED_FAILURES.contains(current.getClass().getName())) {
                return true;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return false;
    }

    static void scrubRequest(Request request) {
        if (request == null) {
            return;
        }
        request.setUrl(scrubUrl(request.getUrl()));
        request.setQueryString(scrubUrl(request.getQueryString()));
        Map<String, String> headers = request.getHeaders();
        if (headers == null || headers.isEmpty()) {
            return;
        }
        Map<String, String> safe = new LinkedHashMap<>(headers);
        safe.keySet().removeIf(name -> name != null
            && SENSITIVE_HEADERS.contains(name.toLowerCase(Locale.ROOT)));
        request.setHeaders(safe);
    }

    static void scrubBreadcrumbs(List<Breadcrumb> breadcrumbs) {
        if (breadcrumbs == null) {
            return;
        }
        for (Breadcrumb breadcrumb : breadcrumbs) {
            breadcrumb.setMessage(scrubUrl(breadcrumb.getMessage()));
            Map<String, Object> data = breadcrumb.getData();
            if (data == null || data.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Object> entry : data.entrySet()) {
                if (!(entry.getValue() instanceof String value)) {
                    continue;
                }
                String safe = scrubUrl(value);
                if (!safe.equals(value)) {
                    breadcrumb.setData(entry.getKey(), safe);
                }
            }
        }
    }

    /** 原地替换 map 里的字符串值，返回是否改过 */
    private static boolean scrubData(Map<String, Object> data) {
        boolean changed = false;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (!(entry.getValue() instanceof String value)) {
                continue;
            }
            String safe = scrubUrl(value);
            if (!safe.equals(value)) {
                entry.setValue(safe);
                changed = true;
            }
        }
        return changed;
    }

    static String scrubUrl(String value) {
        if (value == null || value.isEmpty() || !SENSITIVE_QUERY.matcher(value).find()) {
            return value;
        }
        int query = value.indexOf('?');
        return query < 0 ? SCRUBBED : value.substring(0, query) + "?" + SCRUBBED;
    }
}
