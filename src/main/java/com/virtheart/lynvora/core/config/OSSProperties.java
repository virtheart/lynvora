package com.virtheart.lynvora.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 对象存储配置，对应 {@code lynvora.storage.*}。
 *
 * <p>AK/SK 只从环境变量进来，不给默认值：缺凭据时由 {@link #configured()} 挡在调用方，
 * 而不是拿 null 去签一个必然失败的请求。
 */
@Data
@Component
@ConfigurationProperties(prefix = "lynvora.storage")
public class OSSProperties {

    /** 访问域名，可以带 scheme；换存储服务只改这一项与 .env */
    private String endpoint;

    private String accessKey;

    private String secretKey;

    private String bucketName;

    /** V4 签名用的区域短名（cn-hangzhou），不含域名 */
    private String region;

    /**
     * true=path-style（{@code endpoint/bucket/key}），false=virtual-hosted-style（{@code bucket.endpoint/key}）。
     *
     * <p>RustFS 前面没有泛解析，必须是 true；换阿里云 OSS 那类支持虚机主机的存储才置 false。
     */
    private boolean pathStyleAccess = true;

    /**
     * 跳过 MD5 检查：S3 兼容服务对自动校验和的支持参差，置 true 时 SDK 只在协议要求时算校验和。
     *
     * <p>它是"S3 兼容服务的事实"而不是按部署变化的量，所以不给环境变量。
     */
    private boolean skipMd5Check = true;

    /**
     * aws-chunked 分块传输编码，S3 兼容服务普遍不支持，关闭。同上不进配置。
     */
    private boolean chunkedEncodingEnabled = false;

    /** 凭据是否齐到可以发起对象读写 */
    public boolean configured() {
        return notBlank(endpoint) && notBlank(accessKey) && notBlank(secretKey) && notBlank(bucketName);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
