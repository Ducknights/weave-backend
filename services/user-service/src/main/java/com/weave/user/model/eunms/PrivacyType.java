package com.weave.user.model.eunms;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum PrivacyType {
    PUBLIC(0, "公开"),
    FRIENDS(1, "好友可见"),
    PRIVATE(2, "仅自己可见");

    @EnumValue
    private final Integer code;
    @JsonValue
    private final String desc;

    PrivacyType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
