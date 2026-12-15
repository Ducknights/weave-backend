package com.weave.message.im.controller;

import com.weave.message.im.model.entity.Message;
import com.weave.message.im.model.enums.ImApiStatus;
import com.weave.message.im.model.vo.ConversationVo;
import com.weave.message.im.service.MessageService;
import com.weave.message.im.service.ConversationService;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.security.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/im")
public class ImController {

    private final ConversationService conversationService;
    private final MessageService messageService;

    /**
     * 获取会话列表
     */
    @GetMapping("/conversations")
    public ResponseEntity<ApiResult<List<ConversationVo>>> getConversations() {
        Long userId = SecurityUtils.getCurrentUserId();
        List<ConversationVo> conversations = conversationService.getConversations(userId);
        return ResponseEntity.ok(ImApiStatus.GET_CONVERSATIONS_SUCCESS.response(conversations));
    }

    /**
     * 获取消息列表（分页查询，用于加载历史消息）
     */
    @GetMapping("/conversation/{conversationId}/messages")
    public ResponseEntity<ApiResult<CursorPageDto<Message, String>>> getMessages(@PathVariable Long conversationId,
                                                                @RequestParam(required = false) Long cursorId,
                                                                @RequestParam(defaultValue = "20") int limit) {
        Long userId = SecurityUtils.getCurrentUserId();
        CursorPageDto<Message, String> dto = messageService.getMessages(userId,conversationId,cursorId,limit);
        return ResponseEntity.ok(ImApiStatus.GET_MESSAGES_SUCCESS.response(dto));
    }

    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok().body("服务运行正常");
    }
}
