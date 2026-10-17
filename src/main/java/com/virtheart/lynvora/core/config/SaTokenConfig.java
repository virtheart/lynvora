package com.virtheart.lynvora.core.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Sa-Token 拦截配置：默认<b>全部路径要求登录</b>。
 *
 * <p>分工：业务接口要不要匿名，由控制器自己用 {@code @SaIgnore} 就近声明（改接口的人一眼看到）；
 * 这里的排除清单只留给<b>加不了注解的路径</b>——springdoc 的文档端点、Spring 的 /error、健康探针。
 *
 * <p>用 {@code /**} 兜住所有路径而不是逐个业务前缀，是为了 fail closed：以后新增控制器忘了加
 * {@code @SaIgnore}，结果是"要登录才能访问"，而不是"裸奔"。
 *
 * <p>请求携带 token 的头名取自 application.yaml 的 {@code sa-token.token-name}，值原样传，没有 Bearer 前缀。
 */
@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    /**
     * 排除清单。抽成常量只为可断言：注册形状的测试直接读它，别去解析源码字符串。
     */
    static final List<String> EXCLUDED_PATHS = List.of(
            "/v3/api-docs",
            "/v3/api-docs.yaml",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/actuator/health",
            "/error");

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/**")
                .excludePathPatterns(EXCLUDED_PATHS.toArray(String[]::new));
    }
}
