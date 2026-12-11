package com.weave.user.service;

import com.weave.user.model.dto.AvatarPresignDto;
import com.weave.user.model.vo.AvatarPresignVo;

/**
 * 头像直传服务。
 * <p>
 * 流程：presign 生成对象 Key 并签发 PUT URL → 浏览器直传 MinIO →
 * confirm 校验归属/大小/类型后写入 {@code user_info.avatar}。
 */
public interface AvatarUploadService {

    /**
     * 申请头像上传 URL。
     */
    AvatarPresignVo presign(Long userId, AvatarPresignDto dto);

    /**
     * 确认头像已上传，校验通过后更新用户头像。
     *
     * @return 最终对象 Key（即写入 {@code user_info.avatar} 的值）
     */
    String confirm(Long userId, String objectName);
}