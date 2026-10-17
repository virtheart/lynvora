package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 文件表：每一次上传留一行账
 */
@TableName(value = "vh_file")
@Data
public class VhFile implements Serializable {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 桶内完整对象名，不含域名与桶名
     */
    private String objectKey;

    /**
     * 上传时的原始文件名，仅供展示与下载
     */
    private String original;

    /**
     * MIME，按扩展名判定，不信客户端声明
     */
    private String type;

    /**
     * 字节数
     */
    private Long fileSize;

    /**
     * 业务场景码，决定 key 前缀
     */
    private String scene;

    /**
     * 上传者用户ID
     */
    private Long uploaderId;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除：0正常 1已删除
     */
    private Integer deleted;

    @TableField(exist = false)
    private static final long serialVersionUID = 1L;
}
