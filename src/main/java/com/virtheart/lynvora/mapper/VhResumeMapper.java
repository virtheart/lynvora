package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhResume;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface VhResumeMapper extends MPJBaseMapper<VhResume> {

    /** 锁住简历行再取版本号，避免并发保存版本拿到同一个号。 */
    @Select("SELECT * FROM vh_resume WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    VhResume lockById(@Param("id") Long id);

    /** 模板使用中简历数，按模板一次分组查完。 */
    @Select("""
        <script>
        SELECT template_id AS templateId, COUNT(*) AS cnt
        FROM vh_resume
        WHERE deleted = 0 AND template_id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        GROUP BY template_id
        </script>
        """)
    List<Map<String, Object>> countByTemplateIds(@Param("ids") List<Long> ids);

    /**
     * 额度计数用锁定读：普通 SELECT 在 REPEATABLE READ 下可能仍读事务开始时的快照，
     * 并发创建会同时看到「还没到上限」；这里锁住本人的全部简历行，计数与插入在同一把锁下完成。
     */
    @Select("SELECT id FROM vh_resume WHERE user_id = #{userId} AND deleted = 0 FOR UPDATE")
    List<Long> lockIdsByUser(@Param("userId") Long userId);

    /** 注销清理专用：简历是 PII，注销即物理删除，不走全局逻辑删除。 */
    @Delete("DELETE FROM vh_resume WHERE user_id = #{userId}")
    int hardDeleteByUser(@Param("userId") Long userId);
}
