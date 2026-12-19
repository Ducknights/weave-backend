package com.weave.model.model.dto;

import com.weave.model.constant.NotificationType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通知创建消息（跨服务 MQ 载荷）。
 * <p>
 * 生产者只负责描述"发生了什么"，文案渲染与落库都在 notification-service 完成：
 * 这样新增一种通知类型不需要改生产者，也不会让每个服务各自拼一套文案。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationMessageDto {

    /** 接收者用户ID */
    private Long toUserId;

    /** 通知类型 */
    private NotificationType type;

    /** 目标业务类型：POST/COMMENT/USER/DRAFT/CLUB/SYSTEM */
    private String bizType;

    /** 目标业务ID；POST为文章ID、COMMENT为评论ID、USER为用户ID、DRAFT为草稿ID、CLUB为社团ID、SYSTEM为空（为空时不做去重聚合） */
    private Long bizId;

    /** 触发者用户ID；系统通知为空 */
    private Long actorId;

    /** 标题，可为空 */
    private String title;

    /** 生产者已确定的完整文案（如"审核驳回：内容不符合规范"）；为空时由消费端按类型渲染 */
    private String content;

    /** 前端跳转所需的结构化数据，JSON 字符串 */
    private String payload;
}
