package com.weave.message.common.security;

import com.corundumstudio.socketio.HandshakeData;
import com.weave.model.constant.Header;
import com.weave.model.model.dto.UserDetailDto;
import com.weave.model.util.JwtUtil;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 握手鉴权是纯逻辑（签 token → 造握手数据 → 断言结果），不需要中间件。
 * 这里同时锁住了"无状态"这个前提：整个过程不碰 Redis。
 */
class SocketAuthenticatorTest {

    private static final String SECRET = "WeaveTestCaseSecretKeyForSocketHandshake2026";
    private static final long USER_ID = 42L;

    private JwtUtil jwtUtil;
    private SocketAuthenticator authenticator;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secretString", SECRET);
        jwtUtil.init();
        authenticator = new SocketAuthenticator(jwtUtil);
    }

    private String validToken() {
        return jwtUtil.generateJwtToken(USER_ID,
                Map.of("userId", USER_ID,
                        "roles", List.of("USER"),
                        "authorities", List.of("post:read")),
                60_000);
    }

    private HandshakeData handshake(String queryToken, String authorization) {
        HttpHeaders headers = new DefaultHttpHeaders();
        if (authorization != null) {
            headers.set(Header.AUTHORIZATION, authorization);
        }
        Map<String, List<String>> params = queryToken == null
                ? Map.of()
                : Map.of("token", List.of(queryToken));
        return new HandshakeData(headers, params, new InetSocketAddress("127.0.0.1", 12345), "/socket.io/", false);
    }

    @Test
    @DisplayName("查询参数带 token：鉴权通过并解析出用户")
    void authenticatesWithQueryParamToken() {
        UserDetailDto user = authenticator.authenticate(handshake(validToken(), null));
        assertNotNull(user);
        assertEquals(USER_ID, user.getUserId());
    }

    @Test
    @DisplayName("Authorization 头带 Bearer token：原生客户端也能连")
    void authenticatesWithAuthorizationHeader() {
        UserDetailDto user = authenticator.authenticate(handshake(null, Header.BEARER + validToken()));
        assertNotNull(user);
        assertEquals(USER_ID, user.getUserId());
    }

    @Test
    @DisplayName("没有 token：拒绝")
    void rejectsWithoutToken() {
        assertNull(authenticator.authenticate(handshake(null, null)));
    }

    @Test
    @DisplayName("乱码 token：拒绝，且不抛异常")
    void rejectsGarbageToken() {
        assertNull(authenticator.authenticate(handshake("not-a-jwt", null)));
    }

    @Test
    @DisplayName("过期的 token：拒绝（只靠签名校验不够，必须校验 exp）")
    void rejectsExpiredToken() {
        String expired = jwtUtil.generateJwtToken(USER_ID,
                Map.of("userId", USER_ID, "roles", List.of("USER"), "authorities", List.of()),
                -60_000);
        assertNull(authenticator.authenticate(handshake(expired, null)));
    }

    @Test
    @DisplayName("签名对不上（换密钥签发）：拒绝")
    void rejectsTokenSignedByAnotherSecret() {
        JwtUtil other = new JwtUtil();
        ReflectionTestUtils.setField(other, "secretString", "AnotherSecretKeyThatIsLongEnoughForHs256!!");
        other.init();
        String forged = other.generateJwtToken(USER_ID,
                Map.of("userId", USER_ID, "roles", List.of("USER"), "authorities", List.of()),
                60_000);
        assertNull(authenticator.authenticate(handshake(forged, null)));
    }

    @Test
    @DisplayName("token 里没有 userId：拒绝，不能拿 null 当用户")
    void rejectsTokenWithoutUserId() {
        String noUserId = jwtUtil.generateJwtToken(USER_ID, Map.of(), 60_000);
        assertNull(authenticator.authenticate(handshake(noUserId, null)));
    }
}