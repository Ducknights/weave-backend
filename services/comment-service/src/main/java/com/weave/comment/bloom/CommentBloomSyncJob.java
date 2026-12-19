package com.weave.comment.bloom;

import com.weave.comment.model.entity.Comment;
import com.weave.redis.bloom.BloomProperties;
import com.weave.redis.bloom.BloomResource;
import com.weave.redis.bloom.BloomService;
import com.weave.redis.bloom.BloomSyncJob;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/**
 * 评论布隆过滤器的预热与对账。
 * <p>
 * 评论 ID 是 ObjectId，前 4 字节就是创建时间戳：按 {@code _id} 定位时间窗口既精确、
 * 又天然走 {@code _id} 索引，不用碰 {@code createdTime} 的时区转换。
 */
@Component
public class CommentBloomSyncJob extends BloomSyncJob {

    private final MongoTemplate mongoTemplate;

    public CommentBloomSyncJob(BloomService bloomService, BloomProperties properties, MongoTemplate mongoTemplate) {
        super(bloomService, properties);
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    protected BloomResource resource() {
        return BloomResource.COMMENT;
    }

    @Override
    protected List<Object> fetchPage(Object cursor, int limit) {
        Query query = baseQuery(limit);
        if (cursor != null) {
            query.addCriteria(Criteria.where("_id").gt(new ObjectId(cursor.toString())));
        }
        return toIds(mongoTemplate.find(query, Comment.class));
    }

    @Override
    protected List<Object> fetchSince(Instant since, Object cursor, int limit) {
        Query query = baseQuery(limit);
        // 首页用"since 对应的 ObjectId"作下界，之后改用上一页的最后一个 _id
        ObjectId floor = cursor != null
                ? new ObjectId(cursor.toString())
                : new ObjectId(Date.from(since));
        query.addCriteria(Criteria.where("_id").gt(floor));
        return toIds(mongoTemplate.find(query, Comment.class));
    }

    private Query baseQuery(int limit) {
        Query query = new Query().with(Sort.by(Sort.Direction.ASC, "_id")).limit(limit);
        // 只要 _id，不把整条评论文档拉回来
        query.fields().include("_id");
        return query;
    }

    private static List<Object> toIds(List<Comment> comments) {
        return comments.stream()
                .map(Comment::getId)
                .filter(Objects::nonNull)
                .map(ObjectId::toHexString)
                .map(id -> (Object) id)
                .toList();
    }
}
