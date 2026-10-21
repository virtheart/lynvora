package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface VhUserMapper extends MPJBaseMapper<VhUser> {

    /** 锁用户行做额度计数，避免并发创建突破简历数上限。 */
    @Select("SELECT id FROM vh_user WHERE id = #{id} FOR UPDATE")
    Long lockById(@Param("id") Long id);

    /**
     *

    /**
     物理删除（绕过全局逻辑删除）。注销清理专用：用户要求注销即抹掉。
     *
     * @return 删除行数
     */
    @org.apache.ibatis.annotations.Delete("DELETE FROM vh_user WHERE id = #{id}")
    int hardDeleteById(@org.apache.ibatis.annotations.Param("id") Long id);
}
