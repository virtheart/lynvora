package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.vo.FileVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件台账与对象存储的唯一业务入口。
 *
 * <p>{@link #renderUrl(String)} 是全项目唯一知道"桶名 + 有效期"的地方，业务侧只调它，不再各自拼链接。
 */
public interface VhFileService extends MPJBaseService<VhFile> {

    /**
     * 上传并把这次上传记进 {@code vh_file}。
     *
     * @param file  上传的文件
     * @param scene 业务场景码，决定对象名前缀；为空时按 {@code common}
     * @return 含可直接渲染 url 的出参
     */
    FileVO upload(MultipartFile file, String scene);

    /**
     * 把服务端自己抓到的字节写进对象存储并记台账，返回对象名。
     * 给微信头像转存这类"没有 MultipartFile 的上传"用；前端上传一律走 {@link #upload(MultipartFile, String)}。
     *
     * @param content    文件字节；为空时返回 null，调用方按"没有这个文件"处理
     * @param scene      业务场景码，决定对象名前缀
     * @param extension  扩展名（须在白名单内，同时决定 MIME）
     * @param uploaderId 上传者用户 ID
     * @return 对象名
     */
    String uploadBytes(byte[] content, String scene, String extension, Long uploaderId);

    /**
     * 按编号取文件信息，同时换一条新的可渲染 url。
     */
    FileVO info(Long id);

    /**
     * 删除对象并逻辑删行；对象删不掉就整笔失败，不允许"记录没了但字节还在桶里"。
     */
    void remove(Long id);

    /**
     * 把对象名解析成浏览器可直接访问的带签名链接。
     *
     * <p>有效期由调用方按场景决定（头像这类一天足够，下载类可以更短），不在这里统一兜一个全局值：
     * 链接多活一天就多一天外泄窗口。
     *
     * @param objectKey   桶内完整对象名；空白时返回 null，不拼畸形链接
     * @param expiresDays 签名链接有效天数，1-7（存储模块的粒度是天，SigV4 上限 7 天）
     */
    String renderUrl(String objectKey, Integer expiresDays);
}
