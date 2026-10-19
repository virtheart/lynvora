package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.AppEntryVO;
import com.virtheart.lynvora.entity.vo.AppVersionVO;
import com.virtheart.lynvora.entity.vo.FileVO;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/**
 * 扫码入口：小程序码图片与 App 版本的后台管理 + 前台读取。
 *
 * <p>iOS 不做版本管理——应用商店链接就是 {@code vh_app_entry.ios_store_url} 一个配置项；
 * 版本台账只服务安卓（{@code /app/version}）。
 */
public interface AppService {

    /** 微信小程序码 */
    String PLATFORM_WECHAT = "wechat";

    /** 抖音小程序码 */
    String PLATFORM_DOUYIN = "douyin";

    /**
     * 公开读：首页扫码模块与 /download 落地页共用。
     * 小程序码与 APK 都是现签链接，NULL 表示对应内容还没配。
     */
    AppEntryVO entry();

    /**
     * 上传（替换）小程序码：新图落库后再删旧图的对象，顺序反了会让首页拿到死链。
     *
     * @param platform {@link #PLATFORM_WECHAT} 或 {@link #PLATFORM_DOUYIN}
     * @return 新文件的出参，带一条可直接预览的签名链接
     */
    FileVO uploadMiniprogramQr(String platform, MultipartFile file);

    /** 删除小程序码：先摘引用再删对象，失败可重试 */
    void removeMiniprogramQr(String platform);

    /**
     * 更新 iOS 应用商店地址。空串 = 清空（落地页提示审核中）。
     */
    void updateEntry(String iosStoreUrl);

    /** 后台版本列表：含已下线，按内部版本号倒序 */
    List<AppVersionVO> listVersions();

    /**
     * 上传新版本。enabled=true 时顶掉当前启用版（单启用模型）。
     *
     * @return 新版本 ID
     */
    Long uploadVersion(MultipartFile file, String versionName, Integer versionCode,
                       String releaseNotes, boolean enabled);

    /** 启用/下线。启用会顶掉其它启用版；下线只是改状态，历史保留 */
    void setVersionEnabled(Long id, boolean enabled);

    /** 删除版本：文件对象与台账一起清。行先删对象后删，对象删不掉就整笔失败，不留孤儿 */
    void removeVersion(Long id);
}
