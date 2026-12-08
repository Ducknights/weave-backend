package com.weave.post.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.weave.model.model.dto.DraftPublishMessageDto;
import com.weave.post.model.dto.PostDto;
import com.weave.post.model.entity.Post;

public interface PostCommandService extends IService<Post> {

    /**
     * 由草稿审核通过直接创建已发布帖子（进程内调用，与草稿状态变更同一事务）
     *
     * @return 新帖子 ID
     */
    Long publishFromDraft(DraftPublishMessageDto message);

    void updatePost(Long id, Long userId, PostDto postDto);

    void deletePost(Long id, Long userId);

    void hidePost(Long id, Long userId);

    void restorePost(Long id, Long userId);

    void addToHistory(Long id, Long userId);

    void like(Long userId, Long postId);

    void unLike(Long userId, Long postId);

    void collect(Long userId, Long postId);

    void unCollect(Long userId, Long postId);

    void updateStats(Long postId, String action);
}
