package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Date;
import lombok.Data;

/**
 * 投递事件。
 *
 * <p>当前阶段不单独存：它就是「最后一条已发生事件」的阶段。这样补记一条旧事件、
 * 或提前排一条未来的面试，都不用去同步一个额外的状态列。
 */
@TableName(value = "vh_application_event")
@Data
public class VhApplicationEvent implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long applicationId;

    /** applied / assessment / interview / intent / offer / closed */
    private String stage;

    /** 子步骤，如 一面、谈薪 */
    private String step;

    /** 发生日期；填未来日期即排期 */
    private LocalDate happenedOn;

    private String note;

    private Date createTime;

    private Integer deleted;
}
