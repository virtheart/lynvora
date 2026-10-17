package com.virtheart.lynvora.core.oss;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.virtheart.lynvora.core.config.OSSProperties;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * 真机探针：跑通"写入 → 换签名链接 → 匿名取回字节 → 删除"整条链路。
 *
 * <p>它不是临时脚本，作用是防漂移：SDK 的 {@code WHEN_REQUIRED} 校验和与关闭 aws-chunked 这两条设定、
 * 签名 region 是否被 RustFS 接受、私有桶 + 预签名能不能真取到字节，任何一条被改动或被服务端升级打破，
 * 这里当场红。
 *
 * <p>默认跳过。要跑就把 {@code lynvora/.env} 里的凭据导进环境变量：
 * {@code export $(grep -v '^#' .env | xargs) && mvn test -Dtest=RustFsProbeTest}
 */
@EnabledIfEnvironmentVariable(named = "STORAGE_ACCESS_KEY", matches = ".+")
class RustFsProbeTest {

    private static final byte[] PAYLOAD = "lynvora-oss-probe".getBytes(StandardCharsets.UTF_8);

    @Test
    @DisplayName("私有桶 + 预签名链接可匿名取回，删除后对象不存在")
    void putPresignGetDelete() throws Exception {
        OSSProperties properties = new OSSProperties();
        properties.setEndpoint(System.getenv("STORAGE_ENDPOINT"));
        properties.setAccessKey(System.getenv("STORAGE_ACCESS_KEY"));
        properties.setSecretKey(System.getenv("STORAGE_SECRET_KEY"));
        properties.setBucketName(System.getenv("STORAGE_BUCKET"));
        properties.setRegion(System.getenv("STORAGE_REGION"));
        properties.setPathStyleAccess(true);
        Assumptions.assumeTrue(properties.configured(), "STORAGE_* 未配齐，跳过探针");

        OssTemplate template = new OssTemplate(properties);
        template.afterPropertiesSet();
        String bucket = properties.getBucketName();
        String objectKey = "probe/" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM")) + "/"
            + UUID.randomUUID().toString().replace("-", "") + ".txt";
        try {
            FileObjectInfo info = template.putObject(bucket, objectKey, new ByteArrayInputStream(PAYLOAD),
                PAYLOAD.length, "text/plain");
            assertThat(info.getContentLength()).isEqualTo(PAYLOAD.length);
            assertThat(info.getETag()).isNotBlank();

            String url = template.getObjectURL(bucket, objectKey, 1);
            // 签名参数是本地算出来的，取回这一步才真正证明服务端认这把 region 与签名
            assertThat(url).contains("X-Amz-Signature");

            HttpResponse<byte[]> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(PAYLOAD);

            assertThat(template.getObjectInfo(bucket, objectKey).getContentType()).isEqualTo("text/plain");

            template.removeObject(bucket, objectKey);
            assertThatThrownBy(() -> template.getObjectInfo(bucket, objectKey)).isInstanceOf(S3Exception.class);
        } finally {
            template.destroy();
        }
    }
}
