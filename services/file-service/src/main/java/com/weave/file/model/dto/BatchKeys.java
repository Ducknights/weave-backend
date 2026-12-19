package com.weave.file.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量申请文件读 URL 的请求体（前端 → file-service）。
 */
public record BatchKeys(
        @NotEmpty(message = "keys 不能为空")
        @Size(max = 100, message = "单次最多申请 100 个 URL")
        List<@NotBlank(message = "key 不能为空") String> keys) {
}
