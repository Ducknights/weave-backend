package com.weave.draft.consumer;

import com.weave.draft.service.DraftService;
import com.weave.model.model.dto.DraftPublishResultDto;
import com.weave.rabbitmq.constant.MQueue;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 草稿发布结果回执消费者
 * post-service 发布成功后回发，draft-service 消费后回写 publishedPostId 并归档草稿。
 */
@Component
@Log4j2
public class DraftPublishResultConsumer {

    private final DraftService draftService;

    public DraftPublishResultConsumer(DraftService draftService) {
        this.draftService = draftService;
    }

    @RabbitListener(queues = MQueue.DRAFT_PUBLISH_RESULT_QUEUE)
    public void handleResult(DraftPublishResultDto message) {
        try {
            log.info("收到草稿发布回执: draftId={}, postId={}, success={}",
                    message.getDraftId(), message.getPostId(), message.isSuccess());
            if (message.isSuccess()) {
                draftService.handlePublishResult(message.getDraftId(), message.getPostId());
            }
        } catch (Exception e) {
            log.error("处理草稿发布回执失败: draftId={}", message.getDraftId(), e);
        }
    }
}
