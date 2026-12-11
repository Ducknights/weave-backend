package com.weave.comment.repository;

import com.mongodb.client.result.UpdateResult;
import com.weave.comment.model.entity.Comment;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

@Log4j2
@Repository
@RequiredArgsConstructor
public class CommentRepositoryCustomImpl implements CommentRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    /**
     * 增加回复数
     */
    @Override
    public void incrementReplyCount(String parentId) {
        Query query = new Query(Criteria.where(Comment.Fields.id).is(new ObjectId(parentId)));
        Update update = new Update().inc(Comment.Fields.replyCount, 1);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Comment.class);
        log.debug("incrementReplyCount parentId={}, modified={}", parentId, result.getModifiedCount());
    }

    /**
     * 减少回复数
     */
    @Override
    public void decrementReplyCount(Comment parentComment) {
        Query query = new Query(Criteria.where(Comment.Fields.id).is(parentComment.getId()));
        Update update = new Update().inc(Comment.Fields.replyCount, -1);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Comment.class);
        log.debug("decrementReplyCount id={}, modified={}", parentComment.getId(), result.getModifiedCount());
    }

    /**
     * 增加点赞数
     */
    @Override
    public void incrementLikeCount(ObjectId commentObjectId) {
        Query query = new Query(Criteria.where(Comment.Fields.id).is(commentObjectId));
        Update update = new Update().inc(Comment.Fields.likeCount, 1);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Comment.class);
        log.debug("incrementLikeCount id={}, modified={}", commentObjectId, result.getModifiedCount());
    }

    /**
     * 减少点赞数
     */
    @Override
    public void decrementLikeCount(ObjectId commentObjectId) {
        Query query = new Query(Criteria.where(Comment.Fields.id).is(commentObjectId));
        Update update = new Update().inc(Comment.Fields.likeCount, -1);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Comment.class);
        log.debug("decrementLikeCount id={}, modified={}", commentObjectId, result.getModifiedCount());
    }

    /**
     * 删除评论
     */
    @Override
    public boolean deleteCommentById(ObjectId commentObjectId) {
        Query query = new Query(Criteria.where(Comment.Fields.id).is(commentObjectId));
        Update update = new Update().set(Comment.Fields.status, Comment.STATUS_DELETED);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Comment.class);
        log.debug("deleteCommentById id={}, modified={}", commentObjectId, result.getModifiedCount());
        return result.getModifiedCount() > 0;
    }
}