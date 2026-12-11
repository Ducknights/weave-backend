package com.weave.comment.repository;

import com.weave.comment.model.entity.Comment;
import org.bson.types.ObjectId;

public interface CommentRepositoryCustom {

    void incrementReplyCount(String parentId);

    void decrementReplyCount(Comment parentComment);

    void incrementLikeCount(ObjectId commentObjectId);

    void decrementLikeCount(ObjectId commentObjectId);

    boolean deleteCommentById(ObjectId commentObjectId);
}