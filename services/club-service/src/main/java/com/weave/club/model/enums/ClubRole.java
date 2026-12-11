package com.weave.club.model.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ClubRole {
    // 社长
    PRESIDENT(0),
    // 部长
    SECRETARY(1),
    // 干员
    OFFICER(2),
    // 普通成员
    MEMBER(3);

    private final int code;
}