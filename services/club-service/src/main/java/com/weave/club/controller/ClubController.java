package com.weave.club.controller;

import jakarta.annotation.Nonnull;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.ClubBriefDto;
import com.weave.club.model.entity.Club;
import com.weave.club.model.vo.ClubCardPageVo;
import com.weave.club.model.vo.ClubCardVo;
import com.weave.club.model.enums.ClubApiStatus;
import com.weave.club.service.ClubService;
import com.weave.security.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/club")
@RequiredArgsConstructor
public class ClubController {

    private final ClubService clubService;

    /**
     * 创建俱乐部
     *
     * @param club 俱乐部信息
     * @return 创建成功的俱乐部信息
     */
    @PostMapping()
    public ResponseEntity<ApiResult<Void>> createClub(@Nonnull @RequestBody Club club) {
        clubService.createClub(club);
        return ResponseEntity.status(ClubApiStatus.POST_SUCCESS.getCode())
                .body(ClubApiStatus.POST_SUCCESS.response());
    }

    /**
     * 删除俱乐部
     *
     * @param clubId 俱乐部ID
     * @return 删除成功
     */
    @DeleteMapping("/{clubId}")
    public ResponseEntity<ApiResult<Void>> deleteClub(@Nonnull @PathVariable Integer clubId) {
        clubService.deleteClub(clubId);
        return ResponseEntity.status(ClubApiStatus.DELETE_SUCCESS.getCode())
                .body(ClubApiStatus.DELETE_SUCCESS.response());
    }

    /**
     * 更新俱乐部信息
     *
     * @param club 俱乐部信息
     * @return 更新成功的俱乐部信息
     */
    @PutMapping()
    public ResponseEntity<ApiResult<Club>> updateClub(@Nonnull @RequestBody Club club) {
        final Club newClub = clubService.updateClub(club);
        return ResponseEntity.status(ClubApiStatus.PUT_SUCCESS.getCode())
                .body(ClubApiStatus.PUT_SUCCESS.response(newClub));
    }

    /**
     * 批量查询
     */
    @PostMapping("/batch")
    public Map<Long, ClubBriefDto> batchJoinClub(@RequestBody @Nonnull List<Integer> clubIds) {
        return clubService.batchClubsById(clubIds);
    }

    /**
     * 游标分页查询俱乐部
     *
     * @param cursor 上一次查询返回的最后一条记录的ID，首次查询不传
     * @param size   每页数量，默认10
     * @return 俱乐部列表及下一页游标
     */
    @GetMapping("/clubs")
    public ResponseEntity<ApiResult<ClubCardPageVo>> getClubs(
            @RequestParam(required = false) Integer cursor,
            @RequestParam(defaultValue = "10") Integer size) {
        final ClubCardPageVo page = clubService.queryClubs(cursor, size);
        return ResponseEntity.ok()
                .body(ClubApiStatus.GET_SUCCESS.response(page));
    }

    /**
     * 根据ID查询俱乐部
     *
     * @param clubId 俱乐部ID
     * @return 俱乐部信息
     */
    @GetMapping("{clubId}")
    public ResponseEntity<ApiResult<ClubCardVo>> getClubById(@PathVariable Integer clubId) {
        final ClubCardVo club = clubService.getClubById(clubId);
        return ResponseEntity.status(ClubApiStatus.GET_SUCCESS.getCode())
                .body(ClubApiStatus.GET_SUCCESS.response(club));
    }

    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok().body("服务运行正常");
    }
}