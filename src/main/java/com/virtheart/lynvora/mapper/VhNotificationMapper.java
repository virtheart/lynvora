package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhNotification;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface VhNotificationMapper extends MPJBaseMapper<VhNotification> {

    /**
     *

    /**
     物理删除（绕过全局逻辑删除）。注销清理专用：用户要求注销即抹掉。
     *
     * @return 删除行数
     */
    @org.apache.ibatis.annotations.Delete("DELETE FROM vh_notification WHERE user_id = #{userId}")
    int hardDeleteByUser(@org.apache.ibatis.annotations.Param("userId") Long userId);
}
