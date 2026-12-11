package com.weave.recommend.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.weave.recommend.mapper.UserActionMapper;
import com.weave.recommend.service.ActionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.weave.recommend.model.dto.ActionDto;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActionServiceImpl implements ActionService {

    private final UserActionMapper userActionMapper;

    /**
     * 记录用户行为
     * <p>重复交互（同一用户对同一帖子的同类型行为）不再新增行，只刷新时间戳，
     * 避免唯一键冲突抛异常刷 ERROR 日志；异常向上抛出，由消费者 nack 进死信队列，不做静默丢弃。
     */
    @Override
    public void addRecord(ActionDto dto) {
        if (dto == null || dto.userId() == null || dto.postId() == null || dto.type() == null) {
            log.warn("忽略无效的用户行为消息: {}", dto);
            return;
        }
        userActionMapper.upsertAction(IdWorker.getId(), dto.userId(), dto.postId(),
                dto.type().getCode(), LocalDateTime.now());
    }

    /**
     * 删除用户行为（取消点赞/收藏）
     * <p>只删除对应类型，浏览记录保留；缺少类型时直接忽略，避免误删。
     */
    @Override
    public void deleteRecord(ActionDto dto) {
        if (dto == null || dto.userId() == null || dto.postId() == null || dto.type() == null) {
            log.warn("忽略无效的用户行为删除消息: {}", dto);
            return;
        }
        int deleted = userActionMapper.deleteByUserIdAndPostIdAndType(
                dto.userId(), dto.postId(), dto.type().getCode());
        log.debug("删除用户行为记录: userId={}, postId={}, type={}, deleted={}",
                dto.userId(), dto.postId(), dto.type(), deleted);
    }
}
