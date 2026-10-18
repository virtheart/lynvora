package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;
import lombok.ToString;

/**
 * LLM 模型配置。调度与计价的核心：调度按 priority 升序取启用模型，
 * 计价按「元/百万 tokens」存单价，Credits 换算统一为 1 元 = 100 Credits。
 *
 * <p>api_key 直接存模型行上：一期一把钥匙对应一个模型，省掉 credential 间接层；
 * 出参一律经 VO 脱敏，实体不直接进 controller。
 */
@Data
@TableName("vh_llm_model")
public class VhLlmModel implements Serializable {

    /** ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 供应商：deepseek 等 */
    private String provider;

    /** 调用时的模型 ID，如 deepseek-flash */
    private String modelCode;

    /** 界面展示名 */
    private String displayName;

    /** OpenAI 兼容 BASE URL，如 https://api.deepseek.com */
    private String baseUrl;

    /** API Key：只在后台管理与调用层流转，用户端永不下发 */
    @ToString.Exclude
    private String apiKey;

    /** 优先级，数字小优先 */
    private Integer priority;

    /** 最大并发 */
    private Integer maxConcurrency;

    /** 状态：1启用 0停用 */
    private Integer status;

    /** 思考模式：1跟随模型默认 0关闭 */
    private Integer enableThinking;

    /** 输入价格 元/百万tokens（供应商成本价） */
    private BigDecimal inputPrice;

    /** 输出价格 元/百万tokens（供应商成本价） */
    private BigDecimal outputPrice;

    /** 售出价：输入 Credits/百万tokens；NULL 或 0 = 未单独定价，按成本价透传 */
    private BigDecimal creditInput;

    /** 售出价：输出 Credits/百万tokens；NULL 或 0 = 未单独定价，按成本价透传 */
    private BigDecimal creditOutput;

    /** 备注 */
    private String remark;

    /** 逻辑删除 */
    @TableLogic
    private Integer deleted;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
