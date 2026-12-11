package com.weave.comment.model.dto;

import com.weave.comment.model.vo.CommentVo;
import lombok.Builder;

import java.util.List;

/**
 * 分页查询评论结果
 */
@Builder
public record CommentPageVo(
        List<CommentVo> comments,
        String cursorId,
        Long total,
        boolean hasMore){
}
