package com.virtheart.lynvora.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.sentry.Hint;
import io.sentry.IScopes;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Request;
import io.sentry.spring.boot4.SentryAutoConfiguration;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 上报过滤的三条契约：业务失败不上去、真异常要上去、凭据不进事件。
 *
 * <p>第一条尤其重要——这个项目的异常同时承担业务分支，不拦的话 Sentry 会被
 * 「确认已过期」这类正常响应灌满，真正的缺陷反而看不见。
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
    @DisplayName("业务失败（BizException）不上报")
    void dropsBizException() {
        SentryEvent event = new SentryEvent(
            new com.virtheart.lynvora.core.exception.BizException("确认已过期，请重新描述一次要修改的内容"));

        assertThat(SentryConfig.filter(event, new Hint())).isNull();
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
    @DisplayName("自动配置能起来：属性可绑定、Hub 与过滤器都注册上")
    void autoConfigurationBindsProperties() {
        // in-app-includes 在 SentryOptions 里只有 addInAppInclude 没有 setter，
        // 能不能绑上只能靠实际跑一次自动配置来验——绑不上的话应用启动就会失败
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SentryAutoConfiguration.class))
            .withUserConfiguration(SentryConfig.class)
            .withPropertyValues(
                "sentry.dsn=",
                "sentry.environment=test",
                "sentry.send-default-pii=true",
                "sentry.in-app-includes=com.virtheart.lynvora")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(IScopes.class);
                assertThat(context).hasSingleBean(SentryOptions.BeforeSendCallback.class);
                SentryOptions options = context.getBean(SentryOptions.class);
                assertThat(options.getEnvironment()).isEqualTo("test");
                assertThat(options.isSendDefaultPii()).isTrue();
                assertThat(options.getInAppIncludes()).contains("com.virtheart.lynvora");
            });
    }
}
