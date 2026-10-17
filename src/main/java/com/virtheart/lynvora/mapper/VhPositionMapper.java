package com.virtheart.lynvora.mapper;

import com.github.yulichang.base.MPJBaseMapper;
import com.virtheart.lynvora.entity.VhPosition;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface VhPositionMapper extends MPJBaseMapper<VhPosition> {

    /**
     * 按当页公司批量数在招岗位，一次查询解决列表页的「在招 N 个」。
     *
     * <p>写成 SQL 而不是 QueryWrapper：聚合列的别名经驱动回来大小写不稳定，
     * 显式给列起名，比在 Map 里猜键名可靠。
     *
     * @return 每行 {@code companyId} + {@code cnt}
     */
    @Select({
        "<script>",
        "SELECT company_id AS companyId, COUNT(*) AS cnt",
        "FROM vh_position",
        "WHERE deleted = 0 AND status = 1 AND company_id IN",
        "<foreach item='id' collection='ids' open='(' separator=',' close=')'>#{id}</foreach>",
        "GROUP BY company_id",
        "</script>"
    })
    List<Map<String, Object>> countOpenByCompanyIds(@Param("ids") Collection<Long> ids);
}
