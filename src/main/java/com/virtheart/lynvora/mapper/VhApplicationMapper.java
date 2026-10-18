package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhApplication;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface VhApplicationMapper extends MPJBaseMapper<VhApplication> {

    /**
     *

    /**
     物理删除（绕过全局逻辑删除）。注销清理专用：用户要求注销即抹掉。
     *
     * @return 删除行数
     */
    @org.apache.ibatis.annotations.Delete("DELETE FROM vh_application WHERE user_id = #{userId}")
    int hardDeleteByUser(@org.apache.ibatis.annotations.Param("userId") Long userId);
}
