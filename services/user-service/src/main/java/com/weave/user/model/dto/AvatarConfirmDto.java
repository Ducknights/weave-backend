package com.weave.user.model.dto;

import lombok.Data;

/**
 * 头像直传完成确认的请求体。
 */
@Data
public class AvatarConfirmDto {

    /**
     * 申请 URL 时服务端返回的对象 Key
     */
    private String objectName;
}