package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 个人信息：基本字段用列，教育/经历/技能按 JSON 段存。
 *
 * <p>不做成三张子表，是因为这些段只按「整段读、整段写」使用（对话里补全、推荐时读取），
 * 没有按单条经历查询的需求；拆表只会让读写多几次 join。
 *
 * <p>业务列都标了 {@code updateStrategy = ALWAYS}：MyBatis-Plus 默认跳过 null 字段，
 * 用户想清空某一项（比如删掉手机号）就永远写不进去。这里所有更新都以「先查出整行、再改指定字段」
 * 的方式进行，所以把 null 一并写回是安全的——不会误清没动过的列。
 */
@Data
@TableName("vh_user_profile")
public class VhUserProfile implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String realName;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String phone;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String email;

    /** 微信号，用户主动填写，用于 HR 联系 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String wechatId;

    /** QQ 号，用户主动填写，用于 HR 联系 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String qq;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String cityCode;

    /** 求职身份：在校生 / 应届生 / 在职 / 待业 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String jobStatus;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer graduationYear;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String targetRole;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String targetCity;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String expectedSalary;

    /** JSON 数组：[{school,major,degree,startYear,endYear}] */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String educations;

    /** JSON 数组：[{company,title,type,startDate,endDate,description}] */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String experiences;

    /** JSON 数组：[{name,level}] */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String skills;

    /** JSON 数组：[{name,date,detail}] */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String awards;

    /** JSON 数组：[{name,date,detail}] */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String certificates;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String summary;

    private Date createTime;

    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
