package com.weave.message.common.security;

import com.corundumstudio.socketio.HandshakeData;
import com.weave.model.constant.Header;
import com.weave.model.model.dto.UserDetailDto;
import com.weave.model.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * Socket.IO 握手鉴权。
 * <p>
 * <b>无状态</b>：只校验 JWT 的签名与有效期，不查 Redis。
 * 这与网关 {@code JwtFilter} 用的是同一套规则 —— 登录后用户信息全部放在 token 里，
 * Redis 已经不再缓存 {@code user:authorities}，所以这里也不能再去查它。
 * <p>
 * token 支持两种传法，浏览器和原生客户端都能用：
 * <ol>
 *   <li>握手 URL 查询参数：{@code /socket.io/?token=xxx}</li>
 *   <li>请求头：{@code Authorization: Bearer xxx}</li>
 * </ol>
 * <p>
 * 注意：校验只发生在<b>握手时</b>。连接建立后 token 过期，连接不会自动断开
 * （见 docs/message-service.md 的"已知取舍"）。要强制断开需要额外的定时清扫。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class SocketAuthenticator {

    private static final String TOKEN_PARAM = "token";

    private final JwtUtil jwtUtil;

    /**
     * 校验握手请求，返回解析出的用户信息
     *
     * @return 鉴权失败返回 {@code null}，不要把异常抛给 Netty 的握手线程
     */
    public UserDetailDto authenticate(HandshakeData data) {
        String token = resolveToken(data);
        if (token == null || token.isBlank()) {
            log.debug("Socket 握手缺少 token");
            return null;
        }
        try {
            // parseSignedClaims 会同时校验签名与过期时间，过期直接抛异常
            UserDetailDto user = jwtUtil.getUserDetailFromJWT(token);
            if (user == null || user.getUserId() == null) {
                log.debug("Socket 握手 token 中缺少用户ID");
                return null;
            }
            return user;
        } catch (Exception e) {
            // 不记录 token 本身，避免日志泄漏凭证
            log.debug("Socket 握手鉴权失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 取 token：优先查询参数（前端现有方式），其次 Authorization 头
     */
    private String resolveToken(HandshakeData data) {
        String token = data.getSingleUrlParam(TOKEN_PARAM);
        if (token != null && !token.isBlank()) {
            return token;
        }
        String authorization = data.getHttpHeaders().get(Header.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(Header.BEARER)) {
            return authorization.substring(Header.BEARER.length()).trim();
        }
        return null;
    }
}