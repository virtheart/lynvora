package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhResumeVersion;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface VhResumeVersionMapper extends MPJBaseMapper<VhResumeVersion> {

    /** 免费版版本数计数用锁定读，保证并发保存时看到彼此已提交的版本。 */
    @Select("SELECT id FROM vh_resume_version WHERE resume_id = #{resumeId} AND deleted = 0 FOR UPDATE")
    List<Long> lockIdsByResume(@Param("resumeId") Long resumeId);

    /** 注销清理专用：先于 vh_resume 删除，避免留下无主的简历内容。 */
    @Delete("DELETE FROM vh_resume_version WHERE resume_id IN "
        + "(SELECT id FROM vh_resume WHERE user_id = #{userId})")
    int hardDeleteByUser(@Param("userId") Long userId);
}
