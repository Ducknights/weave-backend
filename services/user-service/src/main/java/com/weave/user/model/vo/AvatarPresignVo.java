package com.weave.user.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 头像直传的上传信息。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AvatarPresignVo {

    /**
     * 最终对象 Key，确认后写入 user_info.avatar
     */
    private String objectName;

    /**
     * 预签名上传 URL（PUT）
     */
    private String uploadUrl;

    /**
     * 上传方法，固定为 PUT
     */
    private String method;

    /**
     * 上传时必须原样携带的请求头（Content-Type 已参与签名）
     */
    private Map<String, String> headers;

    /**
     * URL 有效期（秒）
     */
    private long expiresIn;
}