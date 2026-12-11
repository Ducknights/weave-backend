package com.weave.user.model.eunms;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

/**
 * 动作枚举类，表示用户可能执行的动作，如点赞、收藏等。
 */

@Getter
public enum ActionType {
    LIKE(1,"点赞"),
    COLLECT(2,"收藏"),
    VIEW(3,"浏览");

    @EnumValue
    private final int code;
    @JsonValue
    private final String desc;

    ActionType(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
