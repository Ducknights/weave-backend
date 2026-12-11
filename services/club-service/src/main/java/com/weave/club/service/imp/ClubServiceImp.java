package com.weave.club.service.imp;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.weave.club.exception.BusinessException;
import com.weave.club.model.enums.ClubApiStatus;
import lombok.RequiredArgsConstructor;
import com.weave.model.model.dto.ClubBriefDto;
import com.weave.club.model.entity.Club;
import com.weave.club.model.entity.Member;
import com.weave.club.model.enums.ClubRole;
import com.weave.club.model.enums.MemberStatus;
import com.weave.club.model.vo.ClubCardPageVo;
import com.weave.club.model.vo.ClubCardVo;
import com.weave.club.mapper.ClubMapper;
import com.weave.club.service.ClubService;
import com.weave.club.service.MemberService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClubServiceImp extends ServiceImpl<ClubMapper, Club> implements ClubService {

    private final ClubMapper clubMapper;
    private final MemberService memberService;

    @Override
    public void createClub(Club club) {
        club.validate();

        save(club);
    }

    @Override
    public void deleteClub(Integer clubId) {
        clubMapper.deleteById(clubId);
    }

    @Override
    public Club updateClub(Club club) {
        int result = clubMapper.updateById(club);
        if (result > 0){
            return clubMapper.selectById(club.getId());
        }else {
            throw new BusinessException(ClubApiStatus.PUT_FAIL);
        }
    }

    /** 单页默认/最大条数，避免前端传超大 size 拖垮查询 */
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    @Override
    public ClubCardPageVo queryClubs(Integer cursor, Integer size) {
        int limit = (size == null || size <= 0) ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        // 多取一条用来判断还有没有下一页
        List<ClubCardVo> rows = clubMapper.queryClubsByCursor(cursor, limit + 1);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, limit));
        }
        Integer nextCursor = hasMore && !rows.isEmpty() ? rows.get(rows.size() - 1).getId() : null;
        return ClubCardPageVo.builder().items(rows).cursor(nextCursor).hasMore(hasMore).build();
    }

    @Override
    public ClubCardVo getClubById(Integer clubId) {
        return clubMapper.getClubVoById(clubId);
    }

    @Override
    @Transactional
    public void joinClub(Integer clubId, Long userId) {
        // 构建成员对象
        Member member = Member.builder()
                .userId(userId.intValue())
                .clubId(clubId)
                .role(ClubRole.MEMBER)
                .status(MemberStatus.NORMAL)
                .build();
        // 创建成员记录
        memberService.createMember(member);
    }

    @Override
    public Map<Long, ClubBriefDto> batchClubsById(List<Integer> clubIds) {
        List<Club> clubs = listByIds(clubIds);
        return clubs.stream()
                .collect(Collectors.toMap(
                        club -> club.getId().longValue(),
                        club -> ClubBriefDto.builder()
                                .id(club.getId().longValue())
                                .name(club.getName())
                                .description(club.getDescription())
                                .build()
                ));
    }
}
