package com.weave.message.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import com.weave.message.im.model.entity.Message;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {

    @Select("(SELECT * FROM message WHERE conversation_id = #{conversationId} AND from_user_id = #{userId} " +
            "AND id < #{cursorId} ORDER BY id DESC LIMIT #{limit}) " +
            "UNION ALL " +
            "(SELECT * FROM message WHERE conversation_id = #{conversationId} AND to_user_id = #{userId} " +
            "AND id < #{cursorId} ORDER BY id DESC LIMIT #{limit}) " +
            "ORDER BY id DESC LIMIT #{limit}")
    List<Message> selectLastN(Long userId, Long conversationId, Long cursorId, int limit);
}