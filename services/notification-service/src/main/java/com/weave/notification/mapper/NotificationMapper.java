package com.weave.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.notification.model.dto.UnreadTypeCount;
import com.weave.notification.model.entity.Notification;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {

    /**
     * 幂等 + 聚合写入。
     * <p>
     * 命中唯一键 {@code uk_dedup(user_id, type, biz_type, biz_id)} 时不新增行，而是：
     * 计数 +1、刷新触发者、重新置为未读。这样"一个热帖被点 1000 次赞"只会有一行，
     * 同时 MQ 重复投递也不会产生重复通知。
     * <p>
     * 返回值：1 表示新增，2 表示更新（MySQL 语义），0 表示无变化。
     */
    @Insert("""
            INSERT INTO notification
                (user_id, type, biz_type, biz_id, actor_id, actor_count, title, content, payload, is_read, create_time, update_time)
            VALUES
                (#{userId}, #{type}, #{bizType}, #{bizId}, #{actorId}, #{actorCount}, #{title}, #{content}, #{payload}, #{isRead}, NOW(), NOW())
            ON DUPLICATE KEY UPDATE
                actor_count = actor_count + 1,
                actor_id    = VALUES(actor_id),
                title       = VALUES(title),
                content     = VALUES(content),
                payload     = VALUES(payload),
                is_read     = 0,
                read_time   = NULL,
                update_time = NOW()
            """)
    void upsert(Notification notification);

    /**
     * 按类型统计未读数，供未读接口和红点使用。
     * 走 idx_user_read(user_id, is_read, id)，只扫该用户的未读行。
     */
    @Select("""
            SELECT type AS type, COUNT(*) AS cnt
            FROM notification
            WHERE user_id = #{userId} AND is_read = 0
            GROUP BY type
            """)
    List<UnreadTypeCount> countUnreadByType(@Param("userId") Long userId);
}
