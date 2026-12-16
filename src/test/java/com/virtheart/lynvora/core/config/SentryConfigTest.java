package com.virtheart.lynvora.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.sentry.Breadcrumb;
import io.sentry.Hint;
import io.sentry.IScopes;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.SpanId;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryId;
import io.sentry.protocol.SentrySpan;
import io.sentry.protocol.SentryTransaction;
import io.sentry.spring.boot4.SentryAutoConfiguration;
import io.sentry.spring.boot4.SentryProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 上报过滤的契约：业务失败不上去、真异常要上去、凭据不进事件与链路。
 *
 * <p>第一条尤其重要——这个项目的异常同时承担业务分支，不拦的话 Sentry 会被
 * 「确认已过期」这类正常响应灌满，真正的缺陷反而看不见。第三条在开启链路采样后
 * 同样关键：微信回调与出网请求把一次性凭据放在 query 里。
 */
class SentryConfigTest {

    @Test
    @DisplayName("清单里的异常类必须真实存在（防止改名后过滤静默失效）")
    void expectedFailureNamesResolve() {
        assertThat(SentryConfig.EXPECTED_FAILURES).isNotEmpty();
        for (String name : SentryConfig.EXPECTED_FAILURES) {
            assertThatCode(() -> Class.forName(name))
                .as("过滤清单里的类名必须能加载：%s", name)
                .doesNotThrowAnyException();
        }
    }

    @Test
    @DisplayName("4xx 业务失败（BizException）不上报")
    void dropsBizException() {
        SentryEvent event = new SentryEvent(
            new com.virtheart.lynvora.core.exception.BizException("确认已过期，请重新描述一次要修改的内容"));

        assertThat(SentryConfig.filter(event, new Hint())).isNull();
    }

    @Test
    @DisplayName("5xx 业务失败是内部故障，必须上报")
    void keepsServerSideBizException() {
        SentryEvent direct = new SentryEvent(
            new com.virtheart.lynvora.core.exception.BizException(500, "依赖服务不可用"));
        SentryEvent wrapped = new SentryEvent(new IllegalStateException("wrapper",
            new com.virtheart.lynvora.core.exception.BizException(503, "依赖服务不可用")));

        assertThat(SentryConfig.filter(direct, new Hint())).isSameAs(direct);
        assertThat(SentryConfig.filter(wrapped, new Hint())).isSameAs(wrapped);
    }

    @Test
    @DisplayName("被包装过的业务失败也要认出来")
    void dropsWrappedBizException() {
        SentryEvent event = new SentryEvent(new IllegalStateException("wrapper",
            new com.virtheart.lynvora.core.exception.BizException("额度不足")));

        assertThat(SentryConfig.filter(event, new Hint())).isNull();
    }

    @Test
    @DisplayName("未预期异常照常上报")
    void keepsUnexpectedException() {
        SentryEvent event = new SentryEvent(new NullPointerException("boom"));

        assertThat(SentryConfig.filter(event, new Hint())).isSameAs(event);
    }

    @Test
    @DisplayName("上报前摘掉 Authorization / Cookie，其余请求头保留")
    void scrubsCredentialsFromHeaders() {
        SentryEvent event = new SentryEvent(new NullPointerException("boom"));
        Request request = new Request();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "9f8a7b6c5d4e");
        headers.put("Cookie", "a=b");
        headers.put("authorization", "dup");
        headers.put("User-Agent", "curl/8");
        headers.put("X-Request-Id", "abc123");
        request.setHeaders(headers);
        event.setRequest(request);

        SentryEvent kept = SentryConfig.filter(event, new Hint());

        assertThat(kept).isNotNull();
        assertThat(kept.getRequest().getHeaders())
            .containsEntry("User-Agent", "curl/8")
            .containsEntry("X-Request-Id", "abc123")
            .doesNotContainKeys("Authorization", "Cookie", "authorization");
    }

    @Test
    @DisplayName("错误事件里的回调 code/state 不能进 URL 与 queryString")
    void scrubsCredentialsFromEventUrl() {
        SentryEvent event = new SentryEvent(new NullPointerException("boom"));
        Request request = new Request();
        request.setUrl("https://lynvora.virtheart.com/api/auth/wechat/callback?code=abc&state=xyz");
        request.setQueryString("code=abc&state=xyz");
        event.setRequest(request);

        SentryEvent kept = SentryConfig.filter(event, new Hint());

        assertThat(kept.getRequest().getUrl())
            .isEqualTo("https://lynvora.virtheart.com/api/auth/wechat/callback?[已脱敏]");
        assertThat(kept.getRequest().getQueryString()).isEqualTo("[已脱敏]");
    }

    @Test
    @DisplayName("链路事件里的请求、span 出网 query、breadcrumb 都要脱敏")
    void scrubsCredentialsFromTransaction() {
        Request request = new Request();
        request.setUrl("https://lynvora.virtheart.com/api/auth/wechat/callback?code=abc&state=xyz");
        Map<String, Object> spanData = new LinkedHashMap<>();
        spanData.put("http.query", "appid=wx123&secret=supersecret&code=abc");
        spanData.put("http.request.method", "GET");
        SentrySpan span = new SentrySpan(0.0, 1.0, new SentryId(), new SpanId(), null,
            "http.client", "GET https://api.weixin.qq.com/sns/oauth2/access_token",
            null, null, Map.of(), Map.of(), spanData);
        Breadcrumb breadcrumb = Breadcrumb.http(
            "https://api.weixin.qq.com/sns/oauth2/access_token?appid=wx123&secret=supersecret",
            "GET", 200);
        SentryTransaction transaction = new SentryTransaction(
            "GET /api/auth/wechat/callback", 0.0, 1.0, List.of(span), Map.of(), null);
        transaction.setRequest(request);
        transaction.setBreadcrumbs(List.of(breadcrumb));

        SentryTransaction kept = SentryConfig.filterTransaction(transaction, new Hint());

        assertThat(kept.getRequest().getUrl())
            .isEqualTo("https://lynvora.virtheart.com/api/auth/wechat/callback?[已脱敏]");
        assertThat(kept.getSpans().get(0).getData())
            .containsEntry("http.query", "[已脱敏]")
            .containsEntry("http.request.method", "GET");
        assertThat(kept.getBreadcrumbs().get(0).getData("url"))
            .isEqualTo("https://api.weixin.qq.com/sns/oauth2/access_token");
        assertThat(kept.getBreadcrumbs().get(0).getData("http.query")).isEqualTo("[已脱敏]");
    }

    @Test
    @DisplayName("没有敏感参数的 URL 原样保留")
    void keepsHarmlessUrls() {
        assertThat(SentryConfig.scrubUrl("https://lynvora.virtheart.com/jobs?page=2"))
            .isEqualTo("https://lynvora.virtheart.com/jobs?page=2");
        assertThat(SentryConfig.scrubUrl("GET https://api.weixin.qq.com/cgi-bin/token"))
            .isEqualTo("GET https://api.weixin.qq.com/cgi-bin/token");
        assertThat(SentryConfig.scrubUrl(null)).isNull();
    }

    @Test
    @DisplayName("application.yaml 里的 DSN 必须是环境变量占位，不能写死 URL")
    void dsnIsNotCommitted() throws Exception {
        String yaml = Files.readString(
            Path.of("src/main/resources/application.yaml"), StandardCharsets.UTF_8);

        assertThat(yaml).contains("dsn: ${SENTRY_DSN:}");
        // 占位符以外的任何 URL 都算写死：换项目/换环境就不得不改代码，也容易把 DSN 带进仓库
        assertThat(yaml.lines()
            .filter(line -> line.trim().startsWith("dsn:"))
            .toList())
            .isNotEmpty()
            .allSatisfy(line -> assertThat(line).doesNotContain("://"));
    }

    @Test
    @DisplayName("application.yaml 打开日志桥、保住 SSE 事务、关闭默认 PII")
    void observabilityBaselineIsConfigured() throws Exception {
        String yaml = Files.readString(
            Path.of("src/main/resources/application.yaml"), StandardCharsets.UTF_8);

        assertThat(yaml).contains("send-default-pii: false");
        assertThat(yaml).contains("context-tags: traceId");
        assertThat(yaml).contains("logging:");
        assertThat(yaml).contains("minimum-event-level: error");
        assertThat(yaml).contains("minimum-breadcrumb-level: warn");
        assertThat(yaml).contains("keep-transactions-open-for-async-responses: true");
        assertThat(yaml).contains("logs:");
    }

    @Test
    @DisplayName("自动配置能起来：日志、采样率、Hub 与两个过滤器都绑定上")
    void autoConfigurationBindsProperties() {
        // in-app-includes 在 SentryOptions 里只有 addInAppInclude 没有 setter，
        // 能不能绑上只能靠实际跑一次自动配置来验——绑不上的话应用启动就会失败
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SentryAutoConfiguration.class))
            .withUserConfiguration(SentryConfig.class)
            .withPropertyValues(
                "sentry.dsn=",
                "sentry.environment=test",
                "sentry.send-default-pii=false",
                "sentry.in-app-includes=com.virtheart.lynvora",
                "sentry.context-tags=traceId",
                "sentry.logs.enabled=true",
                "sentry.logging.enabled=true",
                "sentry.logging.minimum-event-level=error",
                "sentry.logging.minimum-breadcrumb-level=warn",
                "sentry.keep-transactions-open-for-async-responses=true",
                "sentry.traces-sample-rate=0.2")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(IScopes.class);
                assertThat(context).hasSingleBean(SentryOptions.BeforeSendCallback.class);
                assertThat(context).hasSingleBean(SentryOptions.BeforeSendTransactionCallback.class);
                SentryOptions options = context.getBean(SentryOptions.class);
                assertThat(options.getEnvironment()).isEqualTo("test");
                assertThat(options.isSendDefaultPii()).isFalse();
                assertThat(options.getInAppIncludes()).contains("com.virtheart.lynvora");
                assertThat(options.getContextTags()).contains("traceId");
                assertThat(options.getLogs().isEnabled()).isTrue();
                assertThat(options.getTracesSampleRate()).isEqualTo(0.2);

                SentryProperties properties = context.getBean(SentryProperties.class);
                assertThat(properties.getLogging().isEnabled()).isTrue();
                assertThat(properties.getLogging().getMinimumEventLevel())
                    .isEqualTo(org.slf4j.event.Level.ERROR);
                assertThat(properties.getLogging().getMinimumBreadcrumbLevel())
                    .isEqualTo(org.slf4j.event.Level.WARN);
                assertThat(properties.isKeepTransactionsOpenForAsyncResponses()).isTrue();
            });
    }
}
