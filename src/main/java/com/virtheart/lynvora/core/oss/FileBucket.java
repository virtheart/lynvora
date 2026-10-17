package com.virtheart.lynvora.core.oss;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 桶信息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileBucket {

    private String name;

    private Instant creationDate;

    public FileBucket(String name) {
        this.name = name;
    }
}
