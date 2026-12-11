package com.weave.user.model.dto;

import com.weave.user.model.eunms.RelationType;

public record RelationDto(
        Long userId,
        Long targetId,
        RelationType type) {
}
