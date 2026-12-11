package com.weave.user.controller;

import com.weave.user.model.dto.AvatarConfirmDto;
import com.weave.user.model.dto.AvatarPresignDto;
import com.weave.user.model.vo.AvatarPresignVo;
import com.weave.user.model.vo.UserInfoVo;
import com.weave.user.service.AvatarUploadService;
import com.weave.user.service.FileUrlService;
import com.weave.user.service.UserInfoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.model.model.dto.AuthUserDto;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.model.model.ApiResult;
import com.weave.user.model.dto.UpdateUserInfoDto;
import com.weave.user.model.entity.UserInfo;
import com.weave.user.model.eunms.UserApiStatus;
import com.weave.security.util.SecurityUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Log4j2
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserInfoController {

    private final FileUrlService fileUrlService;
    private final UserInfoService userInfoService;
    private final AvatarUploadService avatarUploadService;

    /**
     * 处理用户注册请求的接口方法
     *
     * @param user 包含用户注册信息的AuthUserDto对象，通过请求体传递
     * @return UserInfo 返回创建成功的用户信息对象
     */
    @PostMapping("/info")
    public UserInfo createUser(@RequestBody AuthUserDto user) {
        return userInfoService.createUser(user);
    }

    /**
     * 根据ID获取用户信息的接口方法
     *
     * @param id 用户ID，通过路径变量传递
     * @return UserInfo 返回用户信息对象
     */
    @GetMapping("/{id}/info")
    public UserBriefDto getUserById(@PathVariable Long id) {
        log.info("收到请求{}",id);
        return userInfoService.getUserBriefDtoById(id);
    }

    /**
     * 根据ID获取用户详细信息的接口方法
     *
     * @param id 用户ID，通过路径变量传递
     * @return UserInfoDto 返回用户详细信息对象
     */
    @GetMapping("/{id}/detail")
    public ResponseEntity<ApiResult<UserInfoVo>> getUserDetailById(@PathVariable Long id) {
        UserInfoVo vo = userInfoService.getUserInfoDtoById(id);
        return ResponseEntity.ok().body(UserApiStatus.SUCCESS.response(vo));
    }

    /**
     * 根据用户ID批量获取用户信息
     *
     * @param ids 用户ID集合
     * @return 返回一个Map，键为用户ID，值为对应的用户信息对象
     */
    @PostMapping("/info/batch")
    public Map<Long, UserBriefDto> getUserInfosByIds(@RequestBody Set<Long> ids) {
        return userInfoService.getUserInfosByIds(ids);
    }

    /**
     * 更新用户信息
     */
    @PutMapping("/info")
    public UpdateUserInfoDto updateUser(@RequestBody UpdateUserInfoDto user) {
        Long userId = SecurityUtils.getCurrentUserId();
        user.setId(userId);
        return userInfoService.updateUser(user);
    }

    /**
     * 申请头像直传 URL
     * <p>
     * 前端拿到 URL 后直接 PUT 到 MinIO，字节不经过网关和本服务；
     * 上传完成后调用 {@code /avatar/confirm} 写入用户头像。
     *
     * @param dto 头像描述（文件名、MIME 类型、大小）
     * @return 对象 Key、上传 URL 及必须携带的请求头
     */
    @PostMapping("/avatar/presign")
    public ResponseEntity<ApiResult<AvatarPresignVo>> presignAvatar(@RequestBody AvatarPresignDto dto) {
        Long userId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(UserApiStatus.SUCCESS.response(avatarUploadService.presign(userId, dto)));
    }

    /**
     * 确认头像已上传，校验通过后更新用户头像
     *
     * @param dto 申请 URL 时返回的对象 Key
     * @return 最终头像路径
     */
    @PostMapping("/avatar/confirm")
    public ResponseEntity<ApiResult<String>> confirmAvatar(@RequestBody AvatarConfirmDto dto) {
        Long userId = SecurityUtils.getCurrentUserId();
        String path = avatarUploadService.confirm(userId, dto == null ? null : dto.getObjectName());
        return ResponseEntity.ok(UserApiStatus.UPDATE_SUCCESS.response(path));
    }

    /**
     * 获取文件预签名URL
     * @param path 文件路径
     * @param expiry 有效期（秒），默认3600秒
     * @return 预签名URL
     */
    @GetMapping("/avatar")
    public ResponseEntity<ApiResult<String>> getFileUrl(
            @RequestParam String path,
            @RequestParam(defaultValue = "3600") int expiry) {

        String url = fileUrlService.getFileUrl(path, expiry);
        return ResponseEntity.ok(UserApiStatus.GET_SUCCESS.response(url));
    }

    /**
     * 获取文件预签名URL
     * @param paths 文件路径列表
     * @return 预签名URL列表
     */
    @PostMapping("/avatar/batch")
    public ResponseEntity<ApiResult<Map<String, String>>> getFileUrls(@RequestBody List<String> paths) {
        Map<String, String> urls = fileUrlService.getFileUrls(paths, 3600);
        return ResponseEntity.ok(UserApiStatus.GET_SUCCESS.response(urls));
    }

    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok().body("服务运行正常");
    }
}
