package com.virtheart.lynvora.core.oss;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 列表结果里的单个对象摘要。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileObjectSummary {

    private String bucketName;

    private String key;

    private Long size;

    private Instant lastModified;
}
