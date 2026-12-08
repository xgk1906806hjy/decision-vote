package com.lukou.decision.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lukou.decision.entity.CommentLike;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface CommentLikeMapper extends BaseMapper<CommentLike> {

    @Update("UPDATE dv_comment SET like_count = like_count + 1 WHERE id = #{id}")
    int incrementLike(@Param("id") Long id);

    @Update("UPDATE dv_comment SET like_count = GREATEST(like_count - 1, 0) WHERE id = #{id}")
    int decrementLike(@Param("id") Long id);
}
