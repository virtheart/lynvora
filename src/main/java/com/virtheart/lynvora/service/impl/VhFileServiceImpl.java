package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.config.OSSProperties;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.oss.FileTemplate;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.vo.FileVO;
import com.virtheart.lynvora.mapper.VhFileMapper;
import com.virtheart.lynvora.service.VhFileService;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 上传编排：校验入参 → 生成对象名 → 交给 {@link FileTemplate} → 记台账 → 出可渲染 url。
 *
 * <p>对象名一律服务端生成（{@code scene/yyyyMM/随机名.ext}），客户端给的文件名只落库不参与寻址：
 * 既挡掉了目录穿越，也让公开形态下的对象名不可猜序号。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VhFileServiceImpl extends MPJBaseServiceImpl<VhFileMapper, VhFile> implements VhFileService {

    /**
     * 场景码首字符必须是字母或数字，所以 {@code _} 开头的保留名与 {@code ../} 这类穿越串都进不来。
     */
    private static final Pattern SCENE = Pattern.compile("^[a-z0-9][a-z0-9-]{0,31}$");

    private static final String DEFAULT_SCENE = "common";

    /**
     * 签名链接有效天数上限。存储模块的 {@code getObjectURL} 粒度是天，SigV4 长期凭据上限是 7 天。
     */
    private static final int MAX_URL_EXPIRES_DAYS = 7;

    /**
     * 文件接口自己的默认有效期：台账查看与上传回执用这个值，业务侧自己按需另给（头像传 1 天）。
     */
    private static final int DEFAULT_URL_EXPIRES_DAYS = 1;

    /**
     * 白名单同时是 MIME 的唯一来源。故意不收 svg：同域直链的 svg 是现成的 XSS 载体。
     * apk 是给「App 版本管理」开的门：APK 走对象存储 + 现签下载，不经浏览器渲染。
     */
    private static final Map<String, String> ALLOWED_EXTENSIONS = Map.ofEntries(
        Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("png", "image/png"),
        Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"), Map.entry("heic", "image/heic"),
        Map.entry("pdf", "application/pdf"), Map.entry("doc", "application/msword"),
        Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        Map.entry("xls", "application/vnd.ms-excel"),
        Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        Map.entry("ppt", "application/vnd.ms-powerpoint"),
        Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
        Map.entry("txt", "text/plain"), Map.entry("zip", "application/zip"),
        Map.entry("apk", "application/vnd.android.package-archive"));

    /**
     * 场景级策略：图片类场景在通用白名单之上再收紧类型与大小，
     * 避免“传上来能存，但简历/模板根本渲染不了”的文件占空间。
     */
    private static final Map<String, ScenePolicy> SCENE_POLICIES = Map.of(
        "avatar", new ScenePolicy(Set.of("jpg", "jpeg", "png", "webp"), 2L * 1024 * 1024),
        "resume_photo", new ScenePolicy(Set.of("jpg", "jpeg", "png", "webp"), 2L * 1024 * 1024),
        "resume_template_cover", new ScenePolicy(Set.of("jpg", "jpeg", "png", "webp"), 5L * 1024 * 1024));

    private static final String POLICY_EXTENSION_HINT = "jpg / jpeg / png / webp";

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private static final int ORIGINAL_MAX_LENGTH = 255;

    private final FileTemplate fileTemplate;

    private final OSSProperties ossProperties;

    @Override
    public FileVO upload(MultipartFile file, String scene) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择文件");
        }
        String actualScene = (scene == null || scene.isBlank()) ? DEFAULT_SCENE : scene;
        if (!SCENE.matcher(actualScene).matches()) {
            throw new BizException("场景码只能用小写字母、数字和短横线");
        }
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String extension = extensionOf(original);
        if (extension.isEmpty()) {
            throw new BizException("文件缺少扩展名");
        }
        String contentType = ALLOWED_EXTENSIONS.get(extension);
        if (contentType == null) {
            throw new BizException("不支持的文件类型：" + extension);
        }
        ScenePolicy policy = SCENE_POLICIES.get(actualScene);
        if (policy != null) {
            if (!policy.extensions().contains(extension)) {
                throw new BizException("该场景只支持 " + POLICY_EXTENSION_HINT);
            }
            if (file.getSize() > policy.maxBytes()) {
                throw new BizException("图片不能超过 " + (policy.maxBytes() / 1024 / 1024) + "MB");
            }
        }

        String objectKey = actualScene + "/" + LocalDate.now().format(MONTH) + "/" + randomName()
            + (extension.isEmpty() ? "" : "." + extension);
        try {
            fileTemplate.putObject(ossProperties.getBucketName(), objectKey, file.getInputStream(), file.getSize(),
                contentType);
        } catch (Exception ex) {
            log.error("对象存储写入失败, objectKey={}", objectKey, ex);
            throw new BizException(502, "文件上传失败，请稍后重试");
        }

        VhFile row = new VhFile();
        row.setObjectKey(objectKey);
        row.setOriginal(truncate(original));
        row.setType(contentType);
        row.setFileSize(file.getSize());
        row.setScene(actualScene);
        row.setUploaderId(StpUtil.getLoginIdAsLong());
        try {
            if (!save(row)) {
                throw new BizException(500, "文件记录写入失败");
            }
        } catch (RuntimeException ex) {
            // 对象已经进桶、账没记上，留着就是孤儿；尽力回收，回收失败只记日志不掩盖原始异常
            try {
                fileTemplate.removeObject(ossProperties.getBucketName(), objectKey);
            } catch (Exception cleanup) {
                log.warn("台账写入失败后的对象清理也没成功, objectKey={}", objectKey, cleanup);
            }
            throw ex;
        }
        return toVO(row);
    }

    @Override
    public String uploadBytes(byte[] content, String scene, String extension, Long uploaderId) {
        if (content == null || content.length == 0) {
            return null;
        }
        String actualScene = (scene == null || scene.isBlank()) ? DEFAULT_SCENE : scene;
        if (!SCENE.matcher(actualScene).matches()) {
            throw new BizException("场景码只能用小写字母、数字和短横线");
        }
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        String contentType = ALLOWED_EXTENSIONS.get(ext);
        if (contentType == null) {
            throw new BizException("不支持的文件类型：" + ext);
        }

        String objectKey = actualScene + "/" + LocalDate.now().format(MONTH) + "/" + randomName() + "." + ext;
        try {
            fileTemplate.putObject(ossProperties.getBucketName(), objectKey, new ByteArrayInputStream(content),
                content.length, contentType);
        } catch (Exception ex) {
            log.error("对象存储写入失败, objectKey={}", objectKey, ex);
            throw new BizException(502, "文件上传失败，请稍后重试");
        }

        VhFile row = new VhFile();
        row.setObjectKey(objectKey);
        // 转存来的字节没有原始文件名，original 仅供展示与下载，用一个可读的占位
        row.setOriginal("file." + ext);
        row.setType(contentType);
        row.setFileSize((long) content.length);
        row.setScene(actualScene);
        row.setUploaderId(uploaderId);
        try {
            if (!save(row)) {
                throw new BizException(500, "文件记录写入失败");
            }
        } catch (RuntimeException ex) {
            // 对象已经进桶、账没记上，留着就是孤儿；尽力回收，回收失败只记日志不掩盖原始异常
            try {
                fileTemplate.removeObject(ossProperties.getBucketName(), objectKey);
            } catch (Exception cleanup) {
                log.warn("台账写入失败后的对象清理也没成功, objectKey={}", objectKey, cleanup);
            }
            throw ex;
        }
        return objectKey;
    }

    @Override
    public FileVO info(Long id) {
        VhFile row = getById(id);
        if (row == null) {
            throw BizException.notFound("文件不存在");
        }
        return toVO(row);
    }

    @Override
    public void remove(Long id) {
        VhFile row = getById(id);
        if (row == null) {
            throw BizException.notFound("文件不存在");
        }
        try {
            fileTemplate.removeObject(ossProperties.getBucketName(), row.getObjectKey());
        } catch (Exception ex) {
            log.error("对象删除失败, objectKey={}", row.getObjectKey(), ex);
            throw new BizException(502, "文件删除失败，请稍后重试");
        }
        removeById(id);
    }

    @Override
    public String renderUrl(String objectKey, Integer expiresDays) {
        if (objectKey == null || objectKey.isBlank()) {
            return null;
        }
        if (expiresDays == null || expiresDays < 1 || expiresDays > MAX_URL_EXPIRES_DAYS) {
            throw new BizException("链接有效期只能是 1 到 " + MAX_URL_EXPIRES_DAYS + " 天");
        }
        return fileTemplate.getObjectURL(ossProperties.getBucketName(), objectKey, expiresDays);
    }

    private FileVO toVO(VhFile row) {
        return new FileVO(row.getId(), row.getScene(), row.getOriginal(), row.getType(), row.getFileSize(),
            renderUrl(row.getObjectKey(), DEFAULT_URL_EXPIRES_DAYS));
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String randomName() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String truncate(String value) {
        return value.length() <= ORIGINAL_MAX_LENGTH ? value : value.substring(0, ORIGINAL_MAX_LENGTH);
    }

    private record ScenePolicy(Set<String> extensions, long maxBytes) {
    }
}
