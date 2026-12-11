package com.weave.user.model.dto;

import lombok.Data;

/**
 * 申请头像直传 URL 的请求体。
 * <p>
 * 对象 Key 由服务端生成，客户端只能声明类型与大小；{@code size} 仅用于预检。
 */
@Data
public class AvatarPresignDto {

    /**
     * 头像 MIME 类型，例如 image/jpeg
     */
    private String contentType;

    /**
     * 文件大小（字节）
     */
    private Long size;
}