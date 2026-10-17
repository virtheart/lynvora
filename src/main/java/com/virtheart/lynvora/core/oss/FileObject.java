package com.virtheart.lynvora.core.oss;

import java.io.InputStream;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;

/**
 * 对象读取结果，把 SDK 的响应流包在模块内，AWS 类型不外泄。调用方负责关闭。
 */
@Getter
@RequiredArgsConstructor
public class FileObject implements AutoCloseable {

    private final String bucketName;

    private final String objectName;

    private final String contentType;

    private final Long contentLength;

    private final InputStream objectContent;

    @Override
    @SneakyThrows
    public void close() {
        if (objectContent != null) {
            objectContent.close();
        }
    }
}
