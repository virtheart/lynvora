package com.virtheart.lynvora.core.oss;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 对象元数据（来自 HEAD 或上传响应）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileObjectInfo {

    private String bucketName;

    private String objectName;

    private String contentType;

    private Long contentLength;

    private String eTag;

    private Instant lastModified;
}
