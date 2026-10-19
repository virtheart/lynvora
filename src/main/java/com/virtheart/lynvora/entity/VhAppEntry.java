package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 扫码入口设置：全表只有一行（id 恒为 1）。
 *
 * <p>放两个后台可改的发布参数：微信/抖音小程序码的图片引用与 iOS 应用商店地址。
 * 安卓不走这里——APK 版本在 {@link VhAppVersion}，一行一个版本。
 *
 * <p>没有逻辑删除列：这行是设置不是业务数据，不存在"删掉再建"。
 */
@Data
@TableName("vh_app_entry")
public class VhAppEntry implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 微信小程序码的 vh_file 编号；NULL = 还没上传，首页对应位置显示占位 */
    private Long miniprogramQrFileId;

    /** 抖音小程序码的 vh_file 编号；NULL = 还没上传，首页对应位置显示占位 */
    private Long douyinQrFileId;

    /** iOS App Store 链接；NULL = 未配置，落地页提示暂未上架 */
    private String iosStoreUrl;

    private Date createTime;

    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
