package com.weave.im.controller;

import com.weave.im.model.entity.Message;
import com.weave.im.model.enums.ImApiStatus;
import com.weave.im.exception.BusinessException;
import com.weave.im.model.vo.ConversationVo;
import com.weave.im.model.dto.MessageReadDTO;
import com.weave.im.model.dto.SendMessageDTO;
import com.weave.im.service.ConversationMemberService;
import com.weave.im.service.MessageService;
import com.weave.im.service.ConversationService;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.security.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/im")
public class ImController {

    private final ConversationService conversationService;
    private final ConversationMemberService conversationMemberService;
    private final MessageService messageService;

    /**
     * 发送消息（HTTP 上行）。
     * <p>
     * v2 起替代 socket 的 {@code message:send}：优点是把上行放回网关管辖，
     * 鉴权、限流、审计与其他接口一致；发送者取自 token，不接受客户端传入。
     */
    @PostMapping("/message")
    public ResponseEntity<ApiResult<Message>> sendMessage(@RequestBody SendMessageDTO dto) {
        Long userId = SecurityUtils.getCurrentUserId();
        if (dto == null || dto.getToId() == null || !StringUtils.hasText(dto.getContent())) {
            throw new BusinessException(ImApiStatus.INVALID_PARAM);
        }
        Message message = messageService.sendAndPush(userId, dto.getToId(), dto.getContent());
        return ResponseEntity.ok(ImApiStatus.SEND_MESSAGE_SUCCESS.response(message));
    }

    /**
     * 上报已读（HTTP 上行），替代 socket 的 {@code message:read}
     */
    @PostMapping("/read")
    public ResponseEntity<ApiResult<Void>> read(@RequestBody(required = false) MessageReadDTO dto) {
        Long userId = SecurityUtils.getCurrentUserId();
        conversationMemberService.markRead(userId,
                dto == null ? null : dto.getConversationId(),
                dto == null ? null : dto.getMessageId());
        return ResponseEntity.ok(ImApiStatus.READ_SUCCESS.response());
    }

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
}
