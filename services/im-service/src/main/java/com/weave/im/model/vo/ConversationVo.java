package com.weave.im.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class ConversationVo {
    // 会话id
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    // 用户id
    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;
    // 对方用户id
    @JsonSerialize(using = ToStringSerializer.class)
    private Long otherUserId;
    // 对方用户昵称
    private String otherUserNickname;
    // 对方用户头像
    private String otherUserAvatar;
    // 最后一条消息
    private String lastMessage;
    // 最后一条消息时间
    private LocalDateTime lastMessageTime;
    // 未读消息数
    private Integer unreadMessageCount;
    // 是否在线
    private Boolean online;
}
