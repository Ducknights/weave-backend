package com.weave.comment.service.impl;

import com.weave.comment.feign.UserFeignClient;
import com.weave.comment.model.dto.CommentCommand;
import com.weave.comment.model.dto.CommentPageVo;
import com.weave.comment.model.entity.Comment;
import com.weave.comment.model.enums.CommentApiStatus;
import com.weave.comment.model.vo.CommentVo;
import com.weave.comment.repository.CommentRepository;
import com.weave.comment.service.CommentService;
import com.weave.model.constant.Role;
import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.model.util.AfterCommit;
import com.weave.rabbitmq.util.MQUtil;
import com.weave.redis.annotation.RedisCacheEvict;
import com.weave.redis.constant.CacheKey;
import com.weave.model.util.CacheKeyUtil;
import com.weave.redis.util.RedisUtil;
import lombok.extern.log4j.Log4j2;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.comment.exception.BusinessException;
import com.weave.comment.repository.CommentLikeRepository;
import org.bson.types.ObjectId;
import com.weave.comment.model.entity.CommentLike;
import com.weave.security.util.SecurityUtils;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 评论服务实现
 * 提供评论相关的业务逻辑实现
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private final CommentRepository commentRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final MongoTemplate mongoTemplate;
    private final UserFeignClient userFeignClient;
    private final RedisUtil redisUtil;
    private final RedissonClient redissonClient;
    private final TransactionTemplate transactionTemplate;
    private final MQUtil mqUtil;

    /**
     * 添加评论
     *
     * @param command 评论命令
     */
    @Override
    @Transactional
    @RedisCacheEvict(value = CacheKey.POST_COMMENTS_NEW, key = "#command.postId")
    public void addComment(CommentCommand command) {
        // 获取当前用户ID
        Long userId = SecurityUtils.getCurrentUserId();

        // 规范化 parentId：空字符串转为 null
        String parentId = command.parentId();
        if (parentId != null && parentId.isEmpty()) {
            parentId = null;
        }

        // 构建文档
        Comment comment = Comment.builder()
                .postId(command.postId())
                .parentId(parentId)
                .userId(userId)
                .content(command.content())
                .build();

        // 验证评论数据
        Comment.validate(comment);

        // 保存评论
        commentRepository.save(comment);

        Comment parentComment = null;
        if (parentId != null){
            // 验证父评论存在
            parentComment = validateComment(comment.getParentId());

            // 更新父评论的回复数
            commentRepository.incrementReplyCount(comment.getParentId());
        }

        publishCommentEvents(command.postId(), userId, comment, parentComment);
    }

    /**
     * 评论产生的事件：帖子评论数 + 回复通知。
     * <p>
     * 1）{@code post.action COMMENT} 此前在 comment-service 侧是<b>缺失</b>的，
     *    帖子评论数因此一直是 0，这里补上生产者（post-service 消费后顺带通知帖主）；
     * 2）回复通知给父评论作者，MongoDB 与 RabbitMQ 没有共享事务，
     *    所以统一放到事务提交后发，避免"评论回滚了但通知/计数已经发出去"。
     * <p>
     * 评论 ID 是 ObjectId，而通知表的 bizId 是 BIGINT，所以 REPLY 通知用 postId 做业务ID，
     * 具体回复的是哪条评论放在 payload 里（前端跳转用）。
     */
    private void publishCommentEvents(Long postId, Long userId, Comment comment, Comment parentComment) {
        String commentId = comment.getId() == null ? null : comment.getId().toHexString();
        AfterCommit.run(() -> {
            mqUtil.sendPostAction(PostActionMessageDto.builder()
                    .userId(userId)
                    .postId(postId)
                    .action(PostOperation.COMMENT)
                    .build());
            if (parentComment != null && parentComment.getUserId() != null) {
                mqUtil.sendNotification(NotificationMessageDto.builder()
                        .userId(parentComment.getUserId())
                        .actorId(userId)
                        .type("REPLY")
                        .bizType("POST")
                        .bizId(postId)
                        .payload("{\"postId\":" + postId + ",\"commentId\":\"" + commentId + "\"}")
                        .build());
            }
        });
    }

    /**
     * 删除评论
     *
     * @param commentId 评论ID
     * @param userId 用户ID
     */
    @Override
    public void deleteComment(String commentId, Long userId) {
        // 获取分布式锁，防止并发删除
        String lockKey = CacheKeyUtil.buildCacheKey(CacheKey.COMMENT_LOCK, commentId);
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            // 尝试获取锁，最多等待3秒，持有10秒
            locked = lock.tryLock(3, 10, TimeUnit.SECONDS);
            if (!locked) {
                log.warn("获取评论删除锁失败, commentId={}", commentId);
                throw new BusinessException(CommentApiStatus.DELETE_COMMENT_FAILED);
            }
            // 使用编程式事务，确保事务在锁内提交
            transactionTemplate.executeWithoutResult(status -> {
                // 验证评论存在
                Comment comment = validateComment(commentId);
                // 验证所有者或管理员
                boolean isAuthor = comment.getUserId().equals(userId);
                boolean isAdmin = SecurityUtils.hasRole(Role.OFFICER);
                if (!isAuthor && !isAdmin) {
                    throw new BusinessException(CommentApiStatus.NOT_COMMENT_AUTHOR_OR_ADMIN);
                }
                // 软删除评论
                boolean deleted = commentRepository.deleteCommentById(comment.getId());
                if (!deleted) {
                    // 防御性考虑：评论已被删除
                    throw new BusinessException(CommentApiStatus.COMMENT_NOT_FOUND);
                }
                // 如果是子评论，更新父评论的回复数
                if (comment.getParentId() != null && !comment.getParentId().isEmpty()) {
                    // 验证父评论存在
                    Comment parentComment = validateComment(comment.getParentId());
                    // 更新父评论的回复数
                    if (parentComment.getReplyCount() > 0) {
                        commentRepository.decrementReplyCount(parentComment);
                    }
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("获取评论删除锁被中断, commentId={}", commentId, e);
            throw new BusinessException(CommentApiStatus.DELETE_COMMENT_FAILED);
        } finally {
            // 释放锁
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 根据资源ID和热度分页获取评论
     *
     * @param postId 资源ID
     * @param cursorLikeCount 游标点赞数
     * @param cursorId 游标ID
     * @param limit 限制
     * @return 评论分页DTO
     */
    @Override
    public CommentPageVo getRootCommentsByPostByHot(Long postId, Integer cursorLikeCount, String cursorId, int limit) {
        // 构建查询条件
        Query query = new Query();

        // 过滤条件
        query.addCriteria(Criteria.where(Comment.Fields.postId).is(postId)
                .and(Comment.Fields.status).is(Comment.STATUS_VISIBLE)
                .and(Comment.Fields.parentId).in(null, "")); // 根评论

        // 过滤屏蔽和拉黑的用户评论
        Set<Long> filteredUserIds = getFilteredUserIds();
        if (!filteredUserIds.isEmpty()) {
            query.addCriteria(Criteria.where(Comment.Fields.userId).nin(filteredUserIds));
        }

        // 添加游标过滤条件（likeCount < cursorLikeCount, _id < cursorId）
        if (cursorLikeCount != null || cursorId != null) {
            if (cursorLikeCount == null || cursorId == null) {
                throw new BusinessException(CommentApiStatus.INVALID_PARAM);
            }
            Criteria cursorCriteria = new Criteria().orOperator(
                    Criteria.where(Comment.Fields.likeCount).lt(cursorLikeCount),
                    Criteria.where(Comment.Fields.likeCount).is(cursorLikeCount)
                            .and(Comment.Fields.id).lt(new ObjectId(cursorId))
            );
            query.addCriteria(cursorCriteria);
        }

        // 排序，先按likeCount降序，再按_id降序
        query.with(Sort.by(Sort.Direction.DESC, Comment.Fields.likeCount, Comment.Fields.id));

        // 限制数量（多查找 1 条用于判断是否有更多）
        query.limit(limit+1);

        // 执行查询
        List<Comment> comments = mongoTemplate.find(query, Comment.class);

        boolean hasMore = false;
        if (comments.size() > limit) {
            hasMore = true;
            // 移除多出来的那 1 条
            comments.remove(comments.size() - 1);
        }

        // 构建评论DTO
        return CommentPageVo.builder()
                .comments(convertToCommentVoList(comments))
                .cursorId(comments.isEmpty() ? null : comments.get(comments.size()-1).getId().toString())
                .hasMore(hasMore)
                .build();
    }

    /**
     * 根据评论ID和分页参数获取回复
     *
     * @param commentId 评论ID
     * @param page 页码
     * @param limit 限制
     * @return 回复分页DTO
     */
    @Override
    public CommentPageVo getReplies(String commentId, int page, int limit) {
        // 验证ObjectId格式
        if (!ObjectId.isValid(commentId)) throw new BusinessException(CommentApiStatus.INVALID_PARAM);
        // Controller使用1-based页码，转换为Spring Data的0-based
        int pageIndex = Math.max(0, page - 1);
        Pageable pageable = PageRequest.of(pageIndex, limit, Sort.by(Sort.Direction.ASC, Comment.Fields.createdTime));
        // 获取page对象
        Page<Comment> replyPage = commentRepository.findByParentId(commentId, Comment.STATUS_VISIBLE, pageable);
        log.info(replyPage);
        // 获取数据列表
        List<Comment> replyList = replyPage.getContent();
        log.info(replyList);
        // 构建回复DTO
        return CommentPageVo.builder()
                .comments(convertToCommentVoList(replyList))
                .total(replyPage.getTotalElements())
                .hasMore(replyPage.hasNext())
                .build();
    }

    /**
     * 点赞评论
     *
     * @param commentId 评论ID
     * @param userId 用户ID
     */
    @Override
    @Transactional
    public void likeComment(String commentId, Long userId) {
        // 验证评论存在
        Comment comment = validateComment(commentId);

        try {
            // 保存点赞记录
            CommentLike record = CommentLike.builder()
                    .commentId(comment.getId())
                    .userId(userId)
                    .createdTime(LocalDateTime.now())
                    .build();
            commentLikeRepository.save(record);
            // 更新评论点赞数
            commentRepository.incrementLikeCount(comment.getId());
        }catch (DuplicateKeyException e) {
            throw new BusinessException(CommentApiStatus.DUPLICATE_LIKE);
        }

    }

    /**
     * 取消点赞评论
     *
     * @param commentId 评论ID
     * @param userId 用户ID
     */
    @Override
    @Transactional
    public void unlikeComment(String commentId, Long userId) {
        // 验证评论存在
        validateComment(commentId);
        ObjectId commentObjectId = new ObjectId(commentId);
        // 检查是否已点赞
        if (!commentLikeRepository.existsByCommentIdAndUserId(commentObjectId, userId)) {
            throw new BusinessException(CommentApiStatus.NOT_LIKED);
        }
        // 删除点赞记录
        commentLikeRepository.deleteByCommentIdAndUserId(commentObjectId, userId);
        // 更新评论点赞数
        commentRepository.decrementLikeCount(commentObjectId);
    }

    /**
     * 验证评论存在
     *
     * @param commentId 评论ID
     */
    private Comment validateComment(String commentId) {
        // 验证ObjectId格式
        if (!ObjectId.isValid(commentId)) {
            throw new BusinessException(CommentApiStatus.INVALID_PARAM);
        }
        return commentRepository.findById(new ObjectId(commentId))
                    .filter(c -> c.getStatus() != Comment.STATUS_DELETED)
                    .orElseThrow(() -> new BusinessException(CommentApiStatus.COMMENT_NOT_FOUND));
    }

    /**
     * 获取需过滤的屏蔽+拉黑用户ID集合 —— Redis缓存优先，未命中则 Feign 兜底并缓存 5 分钟
     */
    private Set<Long> getFilteredUserIds() {
        Long currentUserId = SecurityUtils.getCurrentUserId();
        if (currentUserId == null){
            return Collections.emptySet();
        }
        String filterKey = CacheKeyUtil.buildCacheKey(CacheKey.COMMENT_FILTER_IDS, currentUserId);

        // 先查 Redis
        Set<String> cached = redisUtil.getMembersFromSet(filterKey);
        if (!cached.isEmpty()) {
            return cached.stream().map(Long::valueOf).collect(Collectors.toSet());
        }
        // 未命中，调 Feign 并缓存
        Set<Long> ids = userFeignClient.getMutedAndBlockedTargetIds();
        if (!ids.isEmpty()) {
            redisUtil.addToSet(filterKey, ids, Duration.ofMinutes(5));
        }
        return ids;
    }

    /**
     * 将评论列表转换为评论VO列表
     *
     * @param comments 评论列表
     * @return 评论VO列表
     */
    private List<CommentVo> convertToCommentVoList(List<Comment> comments) {
        if (comments.isEmpty()) {
            return List.of();
        }

        // 获取用户简要信息
        Set<Long> userIds = new HashSet<>();
        comments.forEach(comment -> userIds.add(comment.getUserId()));
        Map<Long, UserBriefDto> userBriefMap = userFeignClient.getUserBriefInfosByIds(userIds);

        // 获取当前用户点赞的评论ID集合
        Long currentUserId = SecurityUtils.getCurrentUserId();
        Set<ObjectId> likedCommentIds = commentLikeRepository
                .findByCommentIdInAndUserId(
                        comments.stream().map(Comment::getId).toList(),
                        currentUserId)
                .stream()
                .map(CommentLike::getCommentId)
                .collect(java.util.stream.Collectors.toSet());

        return comments.stream().map(comment -> {
            UserBriefDto userInfo = userBriefMap.getOrDefault(comment.getUserId(), UserBriefDto.buildEmpty(comment.getUserId()));
            return CommentVo.builder()
                    .id(String.valueOf(comment.getId()))
                    .content(comment.getContent())
                    .userId(comment.getUserId())
                    .userName(userInfo.getName())
                    .userAvatar(userInfo.getAvatar())
                    .postId(comment.getPostId())
                    .parentId(comment.getParentId())
                    .createTime(comment.getCreatedTime())
                    .replyCount(comment.getReplyCount())
                    .likeCount(comment.getLikeCount())
                    .isLike(likedCommentIds.contains(comment.getId()))
                    .build();
        }).toList();
    }
}
