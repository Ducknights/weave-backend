package com.weave.club.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ClubCardPageVo {
    private List<ClubCardVo> items;
    private Integer cursor;
    private boolean hasMore;
}
