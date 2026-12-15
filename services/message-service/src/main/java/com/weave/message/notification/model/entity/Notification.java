package com.weave.message.notification.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.weave.message.notification.model.enums.NotificationType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 通知（互动通知 + 系统通知）。
 * <p>
 * 与私信完全独立：不共享表、不共享未读口径。私信的未读在 {@code im_conversation_member.unread_count}，
 * 通知的未读在这里的 {@code is_read} 上；聊天与通知是两个入口时，就各算一个红点、各点各清，
 * 只有合并成单个"消息"入口时才把两者相加。
 * <p>
 * 唯一键 {@code uk_dedup(user_id, type, biz_type, biz_id)} 承担两个职责：
 * 1) MQ 至少一次投递时的幂等；2) 点赞/收藏这类"同一目标多次互动"的聚合，靠 actor_count 累加。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("notification")
public class Notification {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收者 */
    private Long userId;

    /** 通知类型 */
    private NotificationType type;

    /** 目标业务类型：POST/COMMENT/USER/DRAFT/CLUB/SYSTEM */
    private String bizType;

    /** 目标业务ID，SYSTEM 类可为空 */
    private Long bizId;

    /** 触发者；系统通知为空 */
    private Long actorId;

    /** 聚合数量（赞/收藏/评论等同一目标的次数） */
    private Integer actorCount;

    /** 标题快照，可为空 */
    private String title;

    /** 生产者给定的文案（如审核备注）；为空时由渲染器按类型生成 */
    private String content;

    /** 跳转用 JSON 串 */
    private String payload;

    /** 0 未读 / 1 已读 */
    private Integer isRead;

    private LocalDateTime readTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}