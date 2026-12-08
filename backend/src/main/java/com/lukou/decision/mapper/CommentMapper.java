package com.lukou.decision.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lukou.decision.dto.CountRow;
import com.lukou.decision.entity.Comment;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface CommentMapper extends BaseMapper<Comment> {

    @Select("<script>" +
            "SELECT post_id AS postId, COUNT(*) AS cnt FROM dv_comment " +
            "WHERE deleted = 0 AND status = 1 AND post_id IN " +
            "<foreach collection='postIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY post_id" +
            "</script>")
    List<CountRow> countByPostIds(@Param("postIds") List<Long> postIds);

    /**
     * 建议分页：在该帖场景上有经历档案的建议者置顶（T-15），其次过来人优先，最后按时间倒序。
     *
     * <p>首屏与翻页共用这一条 SQL，保证排序口径一致、翻页不重复不遗漏。
     * 用 EXISTS 而非 JOIN，避免同一用户多条经历档案把建议行撑成多行。
     * {@code scene} 传空串时 {@code FIND_IN_SET} 恒为 0，等价于不加权。</p>
     */
    @Select("SELECT c.* FROM dv_comment c " +
            "WHERE c.post_id = #{postId} AND c.status = 1 AND c.deleted = 0 " +
            "ORDER BY (EXISTS(SELECT 1 FROM dv_experience e " +
            "  WHERE e.user_id = c.user_id AND e.deleted = 0 " +
            "  AND FIND_IN_SET(e.scene, #{scene}))) DESC, " +
            "c.author_type ASC, c.created_at DESC " +
            "LIMIT #{offset}, #{size}")
    List<Comment> pageByPostWithExperience(@Param("postId") Long postId,
                                           @Param("scene") String scene,
                                           @Param("offset") int offset,
                                           @Param("size") int size);
}
