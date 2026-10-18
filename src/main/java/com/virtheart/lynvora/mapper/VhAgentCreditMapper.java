package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhAgentCredit;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface VhAgentCreditMapper extends MPJBaseMapper<VhAgentCredit> {

    /**
     * 物理删除（绕过全局逻辑删除）。注销清理专用：用户要求注销即抹掉。
     *
     * @return 删除行数
     */
    @Delete("DELETE FROM vh_agent_credit WHERE user_id = #{userId}")
    int hardDeleteByUser(@Param("userId") Long userId);
}
