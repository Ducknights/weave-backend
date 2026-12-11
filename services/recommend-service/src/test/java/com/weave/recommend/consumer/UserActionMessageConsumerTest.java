package com.weave.recommend.consumer;

import com.rabbitmq.client.Channel;
import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.recommend.model.dto.ActionDto;
import com.weave.recommend.model.enums.ActionEnum;
import com.weave.recommend.service.ActionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/**
 * 行为消息消费：手动 ACK 与取消点赞按类型删除
 */
@ExtendWith(MockitoExtension.class)
class UserActionMessageConsumerTest {

    @Mock
    private ActionService actionService;

    @Mock
    private Channel channel;

    private UserActionMessageConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new UserActionMessageConsumer(actionService);
    }

    @Test
    @DisplayName("点赞消息写入 LIKE 行为并 ACK")
    void likeShouldAddAndAck() throws Exception {
        consumer.handlePostAction(message(PostOperation.LIKE), channel, 1L);

        ArgumentCaptor<ActionDto> captor = ArgumentCaptor.forClass(ActionDto.class);
        verify(actionService).addRecord(captor.capture());
        assertEquals(ActionEnum.LIKE, captor.getValue().type());
        verify(channel).basicAck(1L, false);
    }

    @Test
    @DisplayName("取消点赞只删除 LIKE 类型并 ACK")
    void unlikeShouldDeleteOnlyLikeAndAck() throws Exception {
        consumer.handlePostAction(message(PostOperation.UNLIKE), channel, 2L);

        ArgumentCaptor<ActionDto> captor = ArgumentCaptor.forClass(ActionDto.class);
        verify(actionService).deleteRecord(captor.capture());
        assertEquals(ActionEnum.LIKE, captor.getValue().type());
        verify(actionService, never()).addRecord(any());
        verify(channel).basicAck(2L, false);
    }

    @Test
    @DisplayName("取消收藏只删除 COLLECT 类型")
    void uncollectShouldDeleteCollect() throws Exception {
        consumer.handlePostAction(message(PostOperation.UNCOLLECT), channel, 3L);

        ArgumentCaptor<ActionDto> captor = ArgumentCaptor.forClass(ActionDto.class);
        verify(actionService).deleteRecord(captor.capture());
        assertEquals(ActionEnum.COLLECT, captor.getValue().type());
        verify(channel).basicAck(3L, false);
    }

    @Test
    @DisplayName("未知操作类型直接 ACK 丢弃，不调用业务")
    void unknownActionShouldAckWithoutProcessing() throws Exception {
        consumer.handlePostAction(message("unknown"), channel, 4L);

        verifyNoInteractions(actionService);
        verify(channel).basicAck(4L, false);
    }

    @Test
    @DisplayName("处理失败时 NACK 且不重回队列，交给死信队列")
    void failureShouldNack() throws Exception {
        doThrow(new RuntimeException("db down")).when(actionService).addRecord(any());

        consumer.handlePostAction(message(PostOperation.VIEW), channel, 5L);

        verify(channel).basicNack(5L, false, false);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }

    private PostActionMessageDto message(String action) {
        return PostActionMessageDto.builder()
                .userId(1L)
                .postId(2L)
                .action(action)
                .build();
    }
}
