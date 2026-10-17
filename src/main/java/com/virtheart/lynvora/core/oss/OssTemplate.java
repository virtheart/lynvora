package com.virtheart.lynvora.core.oss;

import com.virtheart.lynvora.core.config.OSSProperties;
import com.virtheart.lynvora.core.exception.BizException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.Bucket;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

/**
 * S3 协议的对象存储实现，照搬 vhsys {@code OssTemplate}。
 *
 * <p>阿里云 OSS、腾讯云 COS、华为云 OBS、MinIO、RustFS 都是 S3 的兼容实现，所以这里不按厂商分支，
 * 平台差异全部由 {@link OSSProperties} 的 endpoint/region/pathStyleAccess 承载。
 *
 * <p>与源模块的三处差异：hutool 的 {@code StrUtil} 换成 JDK 等价写法（不为三个字符串判断引整包）；
 * 删掉写死 {@code application/octet-stream} 的 3 参 {@code putObject}；凭据不全时不在启动期构建客户端
 * （SDK 会以 {@code NullPointerException: Access key ID cannot be blank.} 直接炸掉启动），
 * 改为调用时由 {@link #client()} 抛业务异常。
 */
@Slf4j
@RequiredArgsConstructor
public class OssTemplate implements InitializingBean, DisposableBean, FileTemplate {

    private static final String DEFAULT_REGION = "us-east-1";

    private static final String SLASH = "/";

    private final OSSProperties properties;

    private S3Client s3Client;

    private S3Presigner s3Presigner;

    @Override
    public void createBucket(String bucketName) {
        if (!bucketExists(bucketName)) {
            client().createBucket(CreateBucketRequest.builder().bucket(bucketName).build());
        }
    }

    @Override
    public List<FileBucket> getAllBuckets() {
        return client().listBuckets().buckets().stream()
                .map(bucket -> new FileBucket(bucket.name(), bucket.creationDate()))
                .toList();
    }

    @Override
    public void removeBucket(String bucketName) {
        client().deleteBucket(DeleteBucketRequest.builder().bucket(bucketName).build());
    }

    @Override
    public List<FileObjectSummary> getAllObjectsByPrefix(String bucketName, String prefix, boolean recursive) {
        ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder().bucket(bucketName).prefix(prefix);
        if (!recursive) {
            builder.delimiter(SLASH);
        }
        ListObjectsV2Response response = client().listObjectsV2(builder.build());
        return response.contents().stream().map(object -> toFileObjectSummary(bucketName, object)).toList();
    }

    @Override
    public String getObjectURL(String bucketName, String objectName, Integer expires) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder().bucket(bucketName).key(objectName).build();
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofDays(expires))
                .getObjectRequest(getObjectRequest)
                .build();
        PresignedGetObjectRequest presigned = presigner().presignGetObject(presignRequest);
        return presigned.url().toString();
    }

    @Override
    public FileObject getObject(String bucketName, String objectName) {
        GetObjectRequest request = GetObjectRequest.builder().bucket(bucketName).key(objectName).build();
        ResponseInputStream<GetObjectResponse> stream =
                client().getObject(request, ResponseTransformer.toInputStream());
        GetObjectResponse response = stream.response();
        return new FileObject(bucketName, objectName, response.contentType(), response.contentLength(), stream);
    }

    @Override
    public FileObject getObject(String bucketName, String dir, String objectName) {
        return getObject(bucketName, joinKey(dir, objectName));
    }

    @Override
    public void putObject(String bucketName, String objectName, InputStream stream, String contentType)
            throws Exception {
        putObject(bucketName, objectName, stream, stream.available(), contentType);
    }

    @Override
    public void putObject(String bucketName, String dir, String objectName, InputStream stream, String contentType)
            throws Exception {
        putObject(bucketName, joinKey(dir, objectName), stream, contentType);
    }

    /**
     * {@code size} 只是形参：长度取自落盘后的真实文件大小。
     *
     * <p>先写临时文件再上传，是为了绕开 {@code InputStream.available()} 不等于流长度这个坑；
     * 代价是每次上传落一次盘，10MB 以内可接受。
     */
    @Override
    public FileObjectInfo putObject(String bucketName, String objectName, InputStream stream, long size,
                                    String contentType) throws Exception {
        PutObjectRequest.Builder request = PutObjectRequest.builder().bucket(bucketName).key(objectName);
        if (isNotBlank(contentType)) {
            request.contentType(contentType);
        }
        Path tempFile = Files.createTempFile("lynvora-oss-", ".tmp");
        try {
            Files.copy(stream, tempFile, StandardCopyOption.REPLACE_EXISTING);
            long contentLength = Files.size(tempFile);
            request.contentLength(contentLength);
            PutObjectResponse response = client().putObject(request.build(), RequestBody.fromFile(tempFile));
            return new FileObjectInfo(bucketName, objectName, contentType, contentLength, response.eTag(), null);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Override
    public FileObjectInfo getObjectInfo(String bucketName, String objectName) {
        HeadObjectResponse response =
                client().headObject(HeadObjectRequest.builder().bucket(bucketName).key(objectName).build());
        return new FileObjectInfo(bucketName, objectName, response.contentType(), response.contentLength(),
                response.eTag(), response.lastModified());
    }

    @Override
    public void removeObject(String bucketName, String objectName) throws Exception {
        client().deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(objectName).build());
    }

    @Override
    public void afterPropertiesSet() {
        if (!properties.configured()) {
            log.warn("对象存储凭据未配置（lynvora.storage.*），文件相关接口将返回未配置，其余功能不受影响");
            return;
        }
        Region region = Region.of(isBlank(properties.getRegion()) ? DEFAULT_REGION : properties.getRegion());
        AwsCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.getAccessKey(), properties.getSecretKey()));
        S3Configuration serviceConfiguration = S3Configuration.builder()
                .pathStyleAccessEnabled(properties.isPathStyleAccess())
                .chunkedEncodingEnabled(properties.isChunkedEncodingEnabled())
                .build();
        // S3 兼容服务对自动校验和与 aws-chunked 的支持参差，只在协议要求时计算，缺这一步 RustFS 会拒签
        RequestChecksumCalculation requestChecksum = properties.isSkipMd5Check()
                ? RequestChecksumCalculation.WHEN_REQUIRED
                : RequestChecksumCalculation.WHEN_SUPPORTED;
        ResponseChecksumValidation responseChecksum = properties.isSkipMd5Check()
                ? ResponseChecksumValidation.WHEN_REQUIRED
                : ResponseChecksumValidation.WHEN_SUPPORTED;
        S3ClientBuilder clientBuilder = S3Client.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(serviceConfiguration)
                .requestChecksumCalculation(requestChecksum)
                .responseChecksumValidation(responseChecksum);
        S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(serviceConfiguration);
        if (isNotBlank(properties.getEndpoint())) {
            URI endpoint = URI.create(properties.getEndpoint());
            clientBuilder.endpointOverride(endpoint);
            presignerBuilder.endpointOverride(endpoint);
        }
        this.s3Client = clientBuilder.build();
        this.s3Presigner = presignerBuilder.build();
    }

    @Override
    public void destroy() {
        if (s3Presigner != null) {
            s3Presigner.close();
        }
        if (s3Client != null) {
            s3Client.close();
        }
    }

    private S3Client client() {
        if (s3Client == null) {
            throw new BizException(503, "对象存储未配置");
        }
        return s3Client;
    }

    private S3Presigner presigner() {
        if (s3Presigner == null) {
            throw new BizException(503, "对象存储未配置");
        }
        return s3Presigner;
    }

    private boolean bucketExists(String bucketName) {
        try {
            client().headBucket(HeadBucketRequest.builder().bucket(bucketName).build());
            return true;
        } catch (NoSuchBucketException ex) {
            return false;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return false;
            }
            throw ex;
        }
    }

    private FileObjectSummary toFileObjectSummary(String bucketName, S3Object object) {
        return new FileObjectSummary(bucketName, object.key(), object.size(), object.lastModified());
    }

    private static String joinKey(String dir, String objectName) {
        return isBlank(dir) ? objectName : dir + SLASH + objectName;
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isBlank(String value) {
        return !isNotBlank(value);
    }
}
