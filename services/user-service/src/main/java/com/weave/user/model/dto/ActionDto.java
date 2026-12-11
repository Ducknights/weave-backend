package com.weave.user.model.dto;

import lombok.Builder;
import com.weave.user.model.eunms.ActionType;

@Builder
public record ActionDto(
        Long userId,
        Long targetId,
        ActionType type) {
}
