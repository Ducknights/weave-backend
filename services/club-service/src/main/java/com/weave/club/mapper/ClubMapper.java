package com.weave.club.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.weave.club.model.entity.Club;
import com.weave.club.model.vo.ClubCardVo;

import java.util.List;

@Mapper
public interface ClubMapper extends BaseMapper<Club> {

    @Select("SELECT " +
            "c.id, " +
            "c.name, " +
            "c.description, " +
            "COUNT(m.id) as memberCount " +
            "FROM clubs c " +
            "LEFT JOIN members m ON c.id = m.club_id " +
            "GROUP BY c.id")
    List<ClubCardVo> queryClubs();

    /**
     * 按 id 倒序的游标分页：cursor 为上一批最后一条的 id，首次查询传 null。
     */
    @Select("<script>" +
            "SELECT c.id, c.name, c.description, COUNT(m.id) as memberCount " +
            "FROM clubs c LEFT JOIN members m ON c.id = m.club_id " +
            "<where><if test='cursor != null'>c.id &lt; #{cursor}</if></where> " +
            "GROUP BY c.id ORDER BY c.id DESC LIMIT #{limit}" +
            "</script>")
    List<ClubCardVo> queryClubsByCursor(@Param("cursor") Integer cursor, @Param("limit") int limit);

    @Select("SELECT * FROM clubs WHERE id = #{clubId}")
    Club getClubById(Integer clubId);

    @Select("SELECT " +
            "c.id, " +
            "c.name, " +
            "c.description, " +
            "COUNT(m.id) as memberCount " +
            "FROM clubs c " +
            "LEFT JOIN members m ON c.id = m.club_id " +
            "WHERE c.id = #{clubId}")
    ClubCardVo getClubVoById(Integer clubId);
}