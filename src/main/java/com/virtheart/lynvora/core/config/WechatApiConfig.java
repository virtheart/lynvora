package com.virtheart.lynvora.core.config;

import com.virtheart.lynvora.core.wechat.WechatApi;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * 把 {@link WechatApi} 接成一个 bean。Boot 4 的 {@code spring.http.serviceclient} 只按组配超时一类的客户端参数，
 * 组本身仍要在这里声明。
 *
 * <p>基地址写死为微信开放平台的公开域名：它是接口方的事实，不是部署变量（真要换，
 * 比如走内网代理，改这一处常量即可）。
 */
@Configuration
public class WechatApiConfig {

    private static final String API_BASE_URL = "https://api.weixin.qq.com";

    @Bean
    public WechatApi wechatApi(RestClient.Builder builder) {
        RestClient restClient = builder
            .baseUrl(API_BASE_URL)
            .configureMessageConverters(converters -> converters.addCustomConverter(jsonReadingTextPlain()))
            .build();
        return HttpServiceProxyFactory
            .builderFor(RestClientAdapter.create(restClient))
            .build()
            .createClient(WechatApi.class);
    }

    /**
     * 微信这两个接口只在出错时回 application/json，成功时回的是 text/plain，
     * 默认的 JSON 转换器按响应类型挑转换器会直接抛 UnknownContentTypeException。
     */
    private static JacksonJsonHttpMessageConverter jsonReadingTextPlain() {
        JacksonJsonHttpMessageConverter converter = new JacksonJsonHttpMessageConverter();
        converter.setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN));
        return converter;
    }
}
