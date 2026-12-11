package com.weave.recommend.service.impl;

import com.weave.recommend.mapper.UserActionMapper;
import com.weave.recommend.model.dto.ActionDto;
import com.weave.recommend.model.enums.ActionEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 用户行为写入/删除的单元测试
 */
@ExtendWith(MockitoExtension.class)
class ActionServiceImplTest {

    @Mock
    private UserActionMapper userActionMapper;

    @InjectMocks
    private ActionServiceImpl actionService;

    @Test
    @DisplayName("新增行为走 upsert，类型按枚举 code 落库")
    void addRecordUsesUpsert() {
        actionService.addRecord(ActionDto.builder()
                .userId(1L).postId(2L).type(ActionEnum.LIKE).build());

        verify(userActionMapper).upsertAction(anyLong(), eq(1L), eq(2L),
                eq(ActionEnum.LIKE.getCode()), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("取消点赞只删除 LIKE，不会按 user+post 全删")
    void deleteRecordDeletesOnlyGivenType() {
        actionService.deleteRecord(ActionDto.builder()
                .userId(1L).postId(2L).type(ActionEnum.LIKE).build());

        verify(userActionMapper).deleteByUserIdAndPostIdAndType(1L, 2L, ActionEnum.LIKE.getCode());
        verify(userActionMapper, never())
                .deleteByUserIdAndPostIdAndType(1L, 2L, ActionEnum.VIEW.getCode());
    }

    @Test
    @DisplayName("缺少类型的行为直接忽略")
    void ignoreMissingType() {
        actionService.deleteRecord(ActionDto.builder()
                .userId(1L).postId(2L).type(null).build());

        verifyNoInteractions(userActionMapper);
    }
}
