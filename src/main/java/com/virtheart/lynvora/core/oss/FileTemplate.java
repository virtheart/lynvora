package com.virtheart.lynvora.core.oss;

import java.io.InputStream;
import java.util.List;
import org.springframework.beans.factory.InitializingBean;

/**
 * 对象存储操作模板，照搬 vhsys 的 {@code FileTemplate}。
 *
 * <p>方法面按 S3 协议给全（含桶管理），即使一期没有调用方也保持与源模块一致，便于日后逐行对照。
 */
public interface FileTemplate extends InitializingBean {

    /**
     * 创建桶；桶已存在时不重复创建。
     */
    void createBucket(String bucketName);

    /**
     * 列出当前凭据能看到的全部桶。
     */
    List<FileBucket> getAllBuckets();

    /**
     * 删除桶。
     */
    void removeBucket(String bucketName);

    /**
     * 上传对象到桶根。
     *
     * <p>大小取自 {@code stream.available()}，不可靠；已知大小时一律走 5 参重载。
     */
    void putObject(String bucketName, String objectName, InputStream stream, String contentType) throws Exception;

    /**
     * 上传对象到 {@code dir/objectName}。
     */
    void putObject(String bucketName, String dir, String objectName, InputStream stream, String contentType)
            throws Exception;

    /**
     * 上传对象，返回落库用的元数据（含 eTag 与真实长度）。
     */
    FileObjectInfo putObject(String bucketName, String objectName, InputStream stream, long size, String contentType)
            throws Exception;

    /**
     * 读取对象内容。调用方负责关闭返回流。
     */
    FileObject getObject(String bucketName, String objectName);

    /**
     * 读取 {@code dir/objectName} 的对象内容。
     */
    FileObject getObject(String bucketName, String dir, String objectName);

    /**
     * 读取对象元数据（HEAD，不拉内容）。
     */
    FileObjectInfo getObjectInfo(String bucketName, String objectName);

    /**
     * 删除对象。
     */
    void removeObject(String bucketName, String objectName) throws Exception;

    /**
     * 按前缀列对象；{@code recursive=false} 时用 {@code /} 做分隔符只列一层。
     */
    List<FileObjectSummary> getAllObjectsByPrefix(String bucketName, String prefix, boolean recursive);

    /**
     * 生成带签名的临时下载链接。
     *
     * <p>有效期单位是天（源模块的 {@code Duration.ofDays}），上限 7 天，桶私有也可访问。
     */
    String getObjectURL(String bucketName, String objectName, Integer expires);

    @Override
    default void afterPropertiesSet() throws Exception {
    }
}
