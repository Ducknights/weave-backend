package com.weave.message.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.message.im.model.entity.Message;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {

    /**
     * 拉取会话内与指定用户相关的最近 N 条消息（自己发的 + 发给自己的），按 id 倒序游标分页。
     * <p>
     * 表名带 {@code im_} 前缀：私信域与通知域在同一个库里靠前缀区分。
     */
    @Select("(SELECT * FROM im_message WHERE conversation_id = #{conversationId} AND from_user_id = #{userId} "
            + "AND id < #{cursorId} ORDER BY id DESC LIMIT #{limit}) "
            + "UNION ALL "
            + "(SELECT * FROM im_message WHERE conversation_id = #{conversationId} AND to_user_id = #{userId} "
            + "AND id < #{cursorId} ORDER BY id DESC LIMIT #{limit}) "
            + "ORDER BY id DESC LIMIT #{limit}")
    List<Message> selectLastN(@Param("userId") Long userId,
                              @Param("conversationId") Long conversationId,
                              @Param("cursorId") Long cursorId,
                              @Param("limit") int limit);
}