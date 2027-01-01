package com.beverage.platform.order.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.ReturnItem;

@Mapper
public interface ReturnItemMapper extends BaseMapper<ReturnItem> {

    @Select("SELECT * FROM biz_return_item WHERE return_id = #{returnId} ORDER BY id ASC")
    List<ReturnItem> selectByReturnId(@Param("returnId") Long returnId);

    @Delete("DELETE FROM biz_return_item WHERE return_id = #{returnId}")
    int deleteByReturnId(@Param("returnId") Long returnId);

    @Update("""
            UPDATE biz_return_item
               SET dispose_type = #{disposeType}
             WHERE id = #{id} AND return_id = #{returnId} AND dispose_type IS NULL
            """)
    int markDispose(@Param("id") Long id, @Param("returnId") Long returnId,
                    @Param("disposeType") String disposeType);
}
