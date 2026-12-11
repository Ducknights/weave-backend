package com.weave.draft.model.vo;

import com.weave.draft.model.enums.DraftStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 草稿详情 VO
 */
@Data
@Builder
public class DraftVo {
    // 草稿ID
    private Long draftId;
    // 用户ID
    private Long userId;
    // 社区ID
    private Long clubId;
    // 标题
    private String title;
    // 内容
    private String content;
    // 状态
    private DraftStatus status;
    // 审核备注
    private String reviewRemark;
    // 发布的帖子ID
    private Long publishedPostId;
    // 资源列表
    private List<String> resources;
    // 创建时间
    private LocalDateTime createdTime;
    // 更新时间
    private LocalDateTime updatedTime;
}
