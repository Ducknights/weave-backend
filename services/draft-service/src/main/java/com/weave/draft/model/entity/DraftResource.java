package com.weave.draft.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@TableName("draft_resource")
public class DraftResource {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long draftId;
    private String resourcePath;
    /**
     * 文件大小（字节）
     */
    private Long fileSize;
    /**
     * 文件 MIME 类型
     */
    private String contentType;
}
