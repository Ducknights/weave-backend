package com.weave.club.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.weave.club.model.enums.ClubRole;
import com.weave.club.model.enums.MemberStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@TableName("members")
@AllArgsConstructor
@NoArgsConstructor
public class Member {
    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer userId;
    private Integer clubId;
    private ClubRole role;
    private MemberStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    // 关联的社团信息（非数据库字段）
    @TableField(exist = false)
    private Club club;
}
