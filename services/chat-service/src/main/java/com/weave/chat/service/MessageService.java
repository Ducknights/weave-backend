package com.weave.chat.service;

import com.weave.chat.model.entity.Message;
import com.weave.model.model.dto.CursorPageDto;

import java.util.List;

public interface MessageService {

    Message saveMessage(Long fromId, Long toId, String content);

    CursorPageDto<Message,String> getMessages(Long userId, Long conversationId, Long cursorId, int limit);
}
