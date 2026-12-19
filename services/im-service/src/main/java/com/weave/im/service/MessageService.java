package com.weave.im.service;

import com.weave.im.model.entity.Message;
import com.weave.model.model.dto.CursorPageDto;

import java.util.List;

public interface MessageService {

    /**
     * 发送消息：落库 + 推送（v2 起由 HTTP 上行调用，替代原 socket 处理器）
     *
     * @return 已落库的消息（含服务端生成的 id 与时间）
     */
    Message sendAndPush(Long fromId, Long toId, String content);

    Message saveMessage(Long fromId, Long toId, String content);

    CursorPageDto<Message,String> getMessages(Long userId, Long conversationId, Long cursorId, int limit);
}
