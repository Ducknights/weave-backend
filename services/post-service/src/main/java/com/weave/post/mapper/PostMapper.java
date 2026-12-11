package com.weave.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;
import com.weave.post.model.entity.Post;

@Mapper
public interface PostMapper extends BaseMapper<Post> {

    @Update("UPDATE post SET view_count = view_count + 1 WHERE post_id = #{id}")
    void increaseViewCount(Long id);

    @Update("UPDATE post SET like_count = GREATEST(0, like_count + #{delta}) WHERE post_id = #{id}")
    void updateLikeCount(Long id, int delta);

    @Update("UPDATE post SET collect_count = GREATEST(0, collect_count + #{delta}) WHERE post_id = #{id}")
    void updateCollectCount(Long id, int delta);

    @Update("UPDATE post SET comment_count = GREATEST(0, comment_count + #{delta}) WHERE post_id = #{id}")
    void updateCommentCount(Long id, int delta);
}