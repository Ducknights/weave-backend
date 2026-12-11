package com.weave.model.model.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CursorPageDto<T, C> {
    private List<T> items;
    @JsonSerialize(using = ToStringSerializer.class)
    private C nextCursorId;
    private boolean hasNext;
}
