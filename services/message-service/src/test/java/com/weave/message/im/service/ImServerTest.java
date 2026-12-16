package com.weave.message.im.service;

import com.weave.message.im.service.impl.ConversationServiceImpl;
import com.weave.message.im.service.impl.MessageServiceImpl;
// ImSocketHandler 从 service 包移到了 handler 包，这里补 import
import com.weave.message.im.handler.ImSocketHandler;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.redis.util.RedisUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.message.im.model.entity.Message;
import com.weave.message.im.model.vo.ConversationVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.util.List;

@Log4j2
@SpringBootTest
class ImServerTest {

    @MockBean
    private ImSocketHandler ImSocketHandler;
    @MockBean // 把容器中的RedisUtil替换成假的
    private RedisUtil redisUtil;
    @Autowired
    private MessageService messageService;
    @Autowired
    private ConversationService conversationService;

    // 发送消息
    @Test
    void saveMessage() {
        Message message = messageService.saveMessage(1L, 2L, "1");
        log.info("保存的消息: {}", message);
    }

    @Test
    @DisplayName("获取消息列表")
    void getMessages() {
        CursorPageDto<Message, String> messages = messageService.getMessages(1L, 9L, null, 20);
        log.info("获取的消息列表: {}", messages);
    }

    // 获取会话Vo
    @Test
    void getConversationVo() {
        List<ConversationVo> conversationVo = conversationService.getConversations(1L);
        log.info("获取的会话Vo: {}", conversationVo);
    }
}
