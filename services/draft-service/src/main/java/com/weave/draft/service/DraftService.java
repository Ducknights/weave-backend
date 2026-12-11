package com.weave.draft.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.weave.draft.model.dto.DraftDto;
import com.weave.draft.model.entity.Draft;
import com.weave.draft.model.vo.DraftVo;

import java.util.List;

public interface DraftService extends IService<Draft> {

    /** 保存草稿 */
    Long saveDraft(Long userId, DraftDto draftDto);

    /** 更新草稿 */
    void updateDraft(Long draftId, Long userId, DraftDto draftDto);

    /** 删除草稿 */
    void deleteDraft(Long draftId, Long userId);

    /** 提交审核（草稿 -> 审核中） */
    void submitForReview(Long draftId, Long userId);

    /** 审核通过（审核中 -> 审核通过），并发送发布消息给 post-service */
    void approve(Long draftId, Long reviewerId, String remark);

    /** 审核驳回（审核中 -> 审核驳回） */
    void reject(Long draftId, Long reviewerId, String remark);

    /** 处理发布结果回执：回写 publishedPostId 并归档草稿 */
    void handlePublishResult(Long draftId, Long postId);

    /** 获取草稿详情 */
    DraftVo getDraftDetail(Long userId);

    /** 拉取一条待审核的帖子（基于 Redisson 分布式锁抢占，避免多人重复审核） */
    DraftVo claimPendingDraft(Long reviewerId);
}
