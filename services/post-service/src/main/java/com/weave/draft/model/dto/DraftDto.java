package com.weave.draft.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 草稿请求 DTO
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class DraftDto {
    private Long clubId;
    @NotBlank(message = "草稿标题不能为空")
    private String title;
    private String content;
    private List<String> resPath;
}
