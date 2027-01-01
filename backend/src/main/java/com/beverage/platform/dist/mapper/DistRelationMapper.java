package com.beverage.platform.dist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.dist.entity.DistRelation;

@Mapper
public interface DistRelationMapper extends BaseMapper<DistRelation> {

    @Select("SELECT * FROM biz_dist_relation WHERE user_id = #{userId} LIMIT 1")
    DistRelation selectByUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM biz_dist_relation WHERE user_id = #{userId} LIMIT 1 FOR UPDATE")
    DistRelation selectByUserIdForUpdate(@Param("userId") Long userId);

    @Select("SELECT * FROM biz_dist_relation WHERE id = #{id} LIMIT 1")
    DistRelation selectByRelationId(@Param("id") Long id);

    @Select("SELECT * FROM biz_dist_relation WHERE id = #{id} LIMIT 1 FOR UPDATE")
    DistRelation selectByRelationIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM biz_dist_relation WHERE parent_id = #{parentId} ORDER BY depth ASC, id ASC")
    List<DistRelation> selectChildren(@Param("parentId") Long parentId);

    /** 当前读锁定子树节点ID（Node + 所有后代），避免外层 REPEATABLE_READ 事务读取旧快照。 */
    @Select("""
            SELECT id FROM biz_dist_relation
             WHERE id = #{movedId} OR ancestor_path LIKE CONCAT(#{oldFullPath}, '%')
             ORDER BY id ASC FOR UPDATE
            """)
    List<Long> selectSubtreeIdsForUpdate(@Param("movedId") Long movedId, @Param("oldFullPath") String oldFullPath);
}
