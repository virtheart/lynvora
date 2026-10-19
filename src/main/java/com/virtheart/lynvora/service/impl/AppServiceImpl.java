package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhAppEntry;
import com.virtheart.lynvora.entity.VhAppVersion;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.vo.AppDownloadVO;
import com.virtheart.lynvora.entity.vo.AppEntryVO;
import com.virtheart.lynvora.entity.vo.AppVersionVO;
import com.virtheart.lynvora.entity.vo.FileVO;
import com.virtheart.lynvora.mapper.VhAppEntryMapper;
import com.virtheart.lynvora.mapper.VhAppVersionMapper;
import com.virtheart.lynvora.service.AppService;
import com.virtheart.lynvora.service.VhFileService;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 见 {@link AppService}。文件生命周期一律走 {@link VhFileService}（对象 + 台账一起管），
 * 本服务只存文件编号，不自己拼对象名。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppServiceImpl implements AppService {

    /** 单行设置表的固定 ID */
    private static final long ENTRY_ID = 1L;

    /** 对象名前缀：小程序码图片与 APK 分开放，桶里一眼能分开 */
    private static final String SCENE_QR = "miniprogram";
    private static final String SCENE_APK = "app-apk";

    /** 版本号形如 1.2 / 1.2.0；更花的写法（v1.2-beta）落地页展示可以，这里不收 */
    private static final Pattern VERSION_NAME = Pattern.compile("^\\d+\\.\\d+(\\.\\d+)?$");

    /** 小程序码与 APK 都是「给人扫/给人装」的大件，签名链接给 1 天：过期随页面重开自然续 */
    private static final int URL_EXPIRES_DAYS = 1;

    private final VhAppEntryMapper entryMapper;

    private final VhAppVersionMapper versionMapper;

    private final VhFileService vhFileService;

    @Override
    public AppEntryVO entry() {
        VhAppEntry entry = entryMapper.selectById(ENTRY_ID);
        String wechatQrUrl = null;
        String douyinQrUrl = null;
        if (entry != null) {
            wechatQrUrl = renderFileUrl(entry.getMiniprogramQrFileId());
            douyinQrUrl = renderFileUrl(entry.getDouyinQrFileId());
        }
        AppDownloadVO android = null;
        VhAppVersion current = currentVersion();
        if (current != null) {
            android = new AppDownloadVO(current.getVersionName(), current.getVersionCode(),
                current.getReleaseNotes(), current.getApkFileSize(),
                renderFileUrl(current.getApkFileId()));
        }
        return new AppEntryVO(wechatQrUrl, douyinQrUrl,
            entry == null ? null : entry.getIosStoreUrl(), android);
    }

    @Override
    public FileVO uploadMiniprogramQr(String platform, MultipartFile file) {
        // 白名单（VhFileService）只收图片；apk/pdf 这类在这里就该被挡掉，而不是等首页显示不出来
        FileVO uploaded = vhFileService.upload(file, SCENE_QR);
        VhAppEntry entry = ensureEntry();
        Long previous = qrFileId(entry, platform);
        setQrFileId(entry, platform, uploaded.id());
        entryMapper.updateById(entry);
        if (previous != null && !previous.equals(uploaded.id())) {
            vhFileService.remove(previous);
        }
        return uploaded;
    }

    @Override
    public void removeMiniprogramQr(String platform) {
        VhAppEntry entry = ensureEntry();
        Long fileId = qrFileId(entry, platform);
        if (fileId == null) {
            throw new BizException("还没有上传小程序码");
        }
        // 先摘引用：之后即使删对象失败，首页也立刻不再显示它；失败只留一个孤儿对象，可重试
        setQrFileId(entry, platform, null);
        entryMapper.updateById(entry);
        vhFileService.remove(fileId);
    }

    @Override
    public void updateEntry(String iosStoreUrl) {
        VhAppEntry entry = ensureEntry();
        String value = iosStoreUrl == null ? "" : iosStoreUrl.trim();
        entry.setIosStoreUrl(value.isEmpty() ? null : value);
        entryMapper.updateById(entry);
    }

    @Override
    public List<AppVersionVO> listVersions() {
        return versionMapper.selectList(Wrappers.<VhAppVersion>lambdaQuery()
                .orderByDesc(VhAppVersion::getVersionCode))
            .stream().map(AppVersionVO::of).toList();
    }

    @Override
    public Long uploadVersion(MultipartFile file, String versionName, Integer versionCode,
                              String releaseNotes, boolean enabled) {
        String name = versionName == null ? "" : versionName.trim();
        if (!VERSION_NAME.matcher(name).matches()) {
            throw new BizException("版本号格式应为 1.2.0 或 1.2");
        }
        if (versionCode == null || versionCode <= 0) {
            throw new BizException("内部版本号必须是正整数");
        }
        // 非 apk 会在这里被 VhFileService 的白名单挡掉，报错文案比下载时打不开更早
        FileVO uploaded = vhFileService.upload(file, SCENE_APK);
        VhAppVersion row = new VhAppVersion();
        row.setVersionName(name);
        row.setVersionCode(versionCode);
        row.setApkFileId(uploaded.id());
        row.setApkFileName(uploaded.original());
        row.setApkFileSize(uploaded.fileSize());
        row.setReleaseNotes(releaseNotes == null || releaseNotes.isBlank() ? null : releaseNotes.trim());
        row.setStatus(enabled ? 1 : 0);
        try {
            versionMapper.insert(row);
        } catch (DuplicateKeyException ex) {
            // 版本号被占（含已删除的历史行）：对象已经进桶，撤掉再报，别留孤儿
            vhFileService.remove(uploaded.id());
            throw new BizException(409, "内部版本号 " + versionCode + " 已存在，版本号不允许复用");
        }
        if (enabled) {
            disableOthers(row.getId());
        }
        return row.getId();
    }

    @Override
    public void setVersionEnabled(Long id, boolean enabled) {
        VhAppVersion row = versionMapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("版本不存在");
        }
        if (enabled) {
            row.setStatus(1);
            versionMapper.updateById(row);
            disableOthers(id);
        } else {
            row.setStatus(0);
            versionMapper.updateById(row);
        }
    }

    @Override
    public void removeVersion(Long id) {
        VhAppVersion row = versionMapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("版本不存在");
        }
        // 对象先删：删不掉就整笔失败（VhFileService 的约定），版本行还在，管理员可以重试；
        // 顺序反了才会出现「行没了、对象还在桶里」的孤儿
        vhFileService.remove(row.getApkFileId());
        versionMapper.deleteById(id);
    }

    /** 当前启用版：单启用模型下至多一行，按版本号倒序 + LIMIT 1 兜底 */
    private VhAppVersion currentVersion() {
        return versionMapper.selectOne(Wrappers.<VhAppVersion>lambdaQuery()
            .eq(VhAppVersion::getStatus, 1)
            .orderByDesc(VhAppVersion::getVersionCode)
            .last("LIMIT 1"));
    }

    /** 启用 id 之外的版本全部顶掉。单启用模型：落地页永远只有一个「当前版」 */
    private void disableOthers(Long id) {
        versionMapper.update(null, Wrappers.<VhAppVersion>lambdaUpdate()
            .eq(VhAppVersion::getStatus, 1)
            .ne(VhAppVersion::getId, id)
            .set(VhAppVersion::getStatus, 0));
    }

    private String renderFileUrl(Long fileId) {
        if (fileId == null) {
            return null;
        }
        // 文件被单独删过（台账没了）时按「没配」处理，不给死链
        VhFile file = vhFileService.getById(fileId);
        return file == null ? null : vhFileService.renderUrl(file.getObjectKey(), URL_EXPIRES_DAYS);
    }

    /** 单行设置表理论上迁移时就种好了；防御性补建，别让读路径被空表搞崩 */
    private VhAppEntry ensureEntry() {
        VhAppEntry entry = entryMapper.selectById(ENTRY_ID);
        if (entry == null) {
            entry = new VhAppEntry();
            entry.setId(ENTRY_ID);
            entryMapper.insert(entry);
        }
        return entry;
    }

    private Long qrFileId(VhAppEntry entry, String platform) {
        return switch (platform) {
            case PLATFORM_WECHAT -> entry.getMiniprogramQrFileId();
            case PLATFORM_DOUYIN -> entry.getDouyinQrFileId();
            default -> throw new BizException("未知小程序平台：" + platform);
        };
    }

    private void setQrFileId(VhAppEntry entry, String platform, Long fileId) {
        switch (platform) {
            case PLATFORM_WECHAT -> entry.setMiniprogramQrFileId(fileId);
            case PLATFORM_DOUYIN -> entry.setDouyinQrFileId(fileId);
            default -> throw new BizException("未知小程序平台：" + platform);
        }
    }
}
