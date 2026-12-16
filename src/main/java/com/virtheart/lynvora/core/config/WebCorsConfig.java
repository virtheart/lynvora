package com.virtheart.lynvora.core.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * 跨域配置：前端不做服务端代理，浏览器直接打这些接口，所以后端必须放行跨域请求。
 *
 * <p>用 {@link CorsFilter} 而不是 {@code WebMvcConfigurer#addCorsMappings}：后者要靠 Spring MVC 处理预检，
 * 而 Sa-Token 的拦截器在 {@code /**} 上，浏览器发出的 {@code OPTIONS} 预检不带 Authorization 头，
 * 会在到达 CORS 逻辑之前就被判 401。过滤器在 MVC 之前就把预检答完，不进入拦截器这条链。
 *
 * <p>不放开凭证（cookie）：token 走 Authorization 请求头，{@code allowCredentials} 保持 false，
 * 也就没必要去逐个回显来源。
 */
@Configuration
public class WebCorsConfig {

    /**
     * 允许的来源，逗号分隔。生产要换成实际对外域名，别留通配：
     * 接口本身带 token 鉴权，来源配成 {@code *} 等于把"谁能来调用"这件事交给运气。
     */
    @Value("${lynvora.cors.allowed-origins:http://localhost:3000,http://127.0.0.1:3000}")
    private List<String> allowedOrigins;

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        allowedOrigins.forEach(config::addAllowedOrigin);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.addAllowedHeader("Authorization");
        config.addAllowedHeader("Content-Type");
        // Sentry 浏览器 SDK 会在跨域请求上带链路头，不放行则预检失败、接口整条打不通
        config.addAllowedHeader("sentry-trace");
        config.addAllowedHeader("baggage");
        config.addAllowedHeader("traceparent");
        // 让浏览器也能读到 traceId：出问题时把 Network 里的 X-Request-Id 报过来，
        // 服务端按它 grep 一条日志就能定位，不用按时间戳猜
        config.addExposedHeader("X-Request-Id");
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }
}
