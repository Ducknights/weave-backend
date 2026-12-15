package com.weave.chat.controller;

import com.weave.chat.model.entity.Message;
import com.weave.chat.model.enums.ChatApiStatus;
import com.weave.chat.model.vo.ConversationVo;
import com.weave.chat.service.MessageService;
import com.weave.chat.service.ConversationService;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.security.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatController {

    private final ConversationService conversationService;
    private final MessageService messageService;

    /**
     * 获取会话列表
     */
    @GetMapping("/conversations")
    public ResponseEntity<ApiResult<List<ConversationVo>>> getConversations() {
        Long userId = SecurityUtils.getCurrentUserId();
        List<ConversationVo> conversations = conversationService.getConversations(userId);
        return ResponseEntity.ok(ChatApiStatus.GET_CONVERSATIONS_SUCCESS.response(conversations));
    }

    /**
     * 获取消息列表（分页查询，用于加载历史消息）
     */
    @GetMapping("/conversation/{conversationId}/messages")
    public ResponseEntity<ApiResult<CursorPageDto<Message, String>>> getMessages(@PathVariable Long conversationId,
                                                                @RequestParam Long cursorId,
                                                                @RequestParam(defaultValue = "20") int limit) {
        Long userId = SecurityUtils.getCurrentUserId();
        CursorPageDto<Message, String> dto = messageService.getMessages(userId,conversationId,cursorId,limit);
        return ResponseEntity.ok(ChatApiStatus.GET_MESSAGES_SUCCESS.response(dto));
    }

    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok().body("服务运行正常");
    }
}
