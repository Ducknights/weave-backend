package com.weave.club.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import com.weave.club.model.entity.Member;

import java.util.List;

@Mapper
public interface MemberMapper extends BaseMapper<Member> {

    @Select("DELETE FROM members WHERE id = #{memberId}")
    void deleteMember(Integer memberId);

    @Update({
            "",
            "UPDATE members",
            "<set>",
            "<if test='userId != null'>user_id = #{userId},</if>",
            "<if test='clubId != null'>club_id = #{clubId},</if>",
            "<if test='role != null'>role = #{role},</if>",
            "<if test='status != null'>status = #{status},</if>",
            "</set>",
            "WHERE id = #{id}",
            "</script>"
    })
    Member updateMember(Member member);

    @Select("SELECT * FROM members")
    List<Member> queryMembers();

    @Select("SELECT * FROM members WHERE id = #{memberId}")
    Member getMemberById(Integer memberId);

    /**
     * 按 id 倒序的游标分页：cursor 为上一批最后一条的 id，首次查询传 null。
     */
    @Select("<script>SELECT * FROM members WHERE club_id = #{clubId} " +
            "<if test='cursor != null'>AND id &lt; #{cursor} </if>" +
            "ORDER BY id DESC LIMIT #{limit}</script>")
    List<Member> getMembersByClubId(@Param("clubId") Integer clubId,
                                    @Param("cursor") Integer cursor,
                                    @Param("limit") int limit);

    @Select("SELECT * FROM members WHERE user_id = #{userId}")
    List<Member> getMembersByUserId(Integer userId);
}