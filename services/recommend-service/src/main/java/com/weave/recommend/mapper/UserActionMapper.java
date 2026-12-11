package com.weave.recommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.recommend.model.dto.PostCoOccurrenceDto;
import com.weave.recommend.model.dto.PostTotalWeightDto;
import com.weave.recommend.model.dto.PostWeightDto;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.weave.recommend.model.entity.UserAction;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface UserActionMapper extends BaseMapper<UserAction> {

    /**
     * 获取用户最近的交互帖子及加权权重（SQL聚合）
     * @param userId 用户ID
     * @param limit 返回数量限制
     * @return List of PostWeightDto
     */
    @Select("""
            SELECT post_id AS postId, SUM(
                CASE type
                    WHEN 1 THEN 3  -- LIKE
                    WHEN 2 THEN 5  -- COLLECT
                    WHEN 3 THEN 1  -- VIEW
                END
            ) AS weightSum
            FROM user_action
            WHERE user_id = #{userId}
              AND type IN (1, 2, 3)
            GROUP BY post_id
            ORDER BY weightSum DESC
            LIMIT #{limit}
            """)
    List<PostWeightDto> selectRecentUserInteractions(@Param("userId") Long userId, @Param("limit") int limit);

    /**
     * 获取热门帖子ID列表（按权重计算热度，SQL聚合）
     * <p>since 为空时表示不限时间窗口（全量历史兜底）；
     * 排序追加 post_id 作为第二关键字，保证同分时顺序稳定，避免翻页重复/漏项。
     * @param since 起始时间，可为 null
     * @param limit 返回数量限制
     * @return 热门帖子ID列表
     */
    @Select("""
            <script>
            SELECT post_id AS postId, SUM(
                CASE type
                    WHEN 1 THEN 3
                    WHEN 2 THEN 5
                    WHEN 3 THEN 1
                END
            ) AS weightSum
            FROM user_action
            WHERE type IN (1, 2, 3)
            <if test="since != null">
                AND created_time &gt;= #{since}
            </if>
            GROUP BY post_id
            ORDER BY weightSum DESC, post_id DESC
            LIMIT #{limit}
            </script>
            """)
    List<PostWeightDto> selectHotPosts(@Param("since") LocalDateTime since, @Param("limit") int limit);

    /**
     * 计算帖子共现对（SQL自连接，直接在数据库完成配对和权重计算）
     * 返回：postA, postB, 共现权重
     * 注意：只返回 postA < postB 的配对避免重复
     */
    @Select("""
            SELECT
                a.post_id AS postA,
                b.post_id AS postB,
                LEAST(
                    CASE a.type WHEN 1 THEN 3 WHEN 2 THEN 5 WHEN 3 THEN 1 END,
                    CASE b.type WHEN 1 THEN 3 WHEN 2 THEN 5 WHEN 3 THEN 1 END
                ) AS coWeight
            FROM user_action a
            INNER JOIN user_action b
                ON a.user_id = b.user_id
                AND a.post_id < b.post_id
            WHERE a.created_time >= #{since}
              AND b.created_time >= #{since}
              AND a.type IN (1, 2, 3)
              AND b.type IN (1, 2, 3)
            """)
    List<PostCoOccurrenceDto> selectPostCoOccurrencePairs(@Param("since") LocalDateTime since);

    /**
     * 统计每篇帖子的总权重（用于相似度计算的分母）
     */
    @Select("""
            SELECT post_id AS postId, SUM(
                CASE type
                    WHEN 1 THEN 3  -- LIKE
                    WHEN 2 THEN 5  -- COLLECT
                    WHEN 3 THEN 1  -- VIEW
                END
            ) AS totalWeight
            FROM user_action
            WHERE created_time >= #{since}
              AND type IN (1, 2, 3)
            GROUP BY post_id
            """)
    List<PostTotalWeightDto> selectPostTotalWeights(@Param("since") LocalDateTime since);

    /**
     * 写入用户行为记录
     * <p>唯一键 (user_id, post_id, type) 已存在时只刷新 created_time：
     * 既避免重复浏览/重复点赞插入抛 DuplicateKeyException，也让 created_time 变成"最近一次交互时间"，
     * 供后续时间衰减使用。
     * @return 影响行数
     */
    @Insert("""
            INSERT INTO user_action (id, user_id, post_id, type, created_time)
            VALUES (#{id}, #{userId}, #{postId}, #{type}, #{createdTime})
            ON DUPLICATE KEY UPDATE created_time = VALUES(created_time)
            """)
    int upsertAction(@Param("id") Long id,
                     @Param("userId") Long userId,
                     @Param("postId") Long postId,
                     @Param("type") int type,
                     @Param("createdTime") LocalDateTime createdTime);

    /**
     * 删除指定类型的用户行为记录
     * <p>取消点赞/收藏只删除对应类型，不能按 user+post 全删（否则会连带删掉浏览记录，热度只增不减）
     * @return 影响行数
     */
    @Delete("DELETE FROM user_action WHERE user_id = #{userId} AND post_id = #{postId} AND type = #{type}")
    int deleteByUserIdAndPostIdAndType(@Param("userId") Long userId,
                                       @Param("postId") Long postId,
                                       @Param("type") int type);
}
