package com.weave.club.model.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum MemberStatus {
    // 封禁
    BAN(0),
    // 正常
    NORMAL(1);

    private final Integer code;
}