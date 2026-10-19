package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 安卓 App 版本：一行一个已上传的 APK。
 *
 * <p>APK 字节在对象存储，行里存 {@code apkFileId}（vh_file 编号）与上传那一刻的元数据快照
 * （文件名、大小）——列表展示不必 join 文件表，且这两个事实此后不会再变。
 *
 * <p>{@code versionCode} 是构建号，与应用市场一样不允许复用，唯一索引兜底
 * （逻辑删除的历史行同样占位，删过的版本号不能再上传）。
 *
 * <p>状态是单启用模型：{@code status=1} 同时至多一行，启用新版本自动顶掉旧版，
 * 下载落地页拿到的永远是「当前版」。
 */
@Data
@TableName("vh_app_version")
public class VhAppVersion implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 版本号，如 1.2.0 */
    private String versionName;

    /** 内部版本号，越大越新；全局唯一，不复用 */
    private Integer versionCode;

    /** APK 的 vh_file 编号；删除版本连带删对象与台账 */
    private Long apkFileId;

    /** 上传时的文件名，仅用于展示 */
    private String apkFileName;

    /** APK 大小（字节） */
    private Long apkFileSize;

    /** 更新说明 */
    private String releaseNotes;

    /** 状态：1启用 0下线；同时至多一个启用 */
    private Integer status;

    @TableLogic
    private Integer deleted;

    private Date createTime;

    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
