package com.weave.club.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.time.LocalDateTime;

@Data
@Builder
@TableName("clubs")
@AllArgsConstructor
@NoArgsConstructor
public class Club {
    @TableId(type = IdType.AUTO)
    private Integer id;
    @NotNull
    private String name;
    // 社团logo
    private String logo;
    // 社团横幅
    private String banner;
    @NotNull
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public void validate() {

    }
}