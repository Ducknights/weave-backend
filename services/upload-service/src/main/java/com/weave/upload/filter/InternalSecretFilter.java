package com.weave.upload.filter;

import com.weave.model.constant.Header;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 内部接口的共享密钥校验。
 * <p>
 * {@code /internal/**} 不经过网关（网关只路由 /api/**），但它能签发上传 URL，
 * 所以额外用 {@code weave.internal.secret} 做一层保护：只有持有同一密钥的服务能调用。
 * 未配置密钥时放行并打印警告，避免本地演示因为漏配环境变量直接不可用。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@Component
public class InternalSecretFilter extends OncePerRequestFilter {

    private static final String INTERNAL_PREFIX = "/internal/";

    private final byte[] expectedSecret;

    public InternalSecretFilter(@Value("${weave.internal.secret:}") String internalSecret) {
        this.expectedSecret = StringUtils.hasText(internalSecret)
                ? internalSecret.getBytes(StandardCharsets.UTF_8) : null;
        if (this.expectedSecret == null) {
            log.warn("weave.internal.secret 未配置，/internal/** 将不校验调用方身份（仅建议本地开发使用）");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(INTERNAL_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (expectedSecret == null) {
            chain.doFilter(request, response);
            return;
        }
        String provided = request.getHeader(Header.X_INTERNAL_SECRET);
        if (provided != null
                && MessageDigest.isEqual(expectedSecret, provided.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("拒绝内部调用：{} {} 缺少或握错内部密钥", request.getMethod(), request.getRequestURI());
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("""
                {"code":403,"msg":"内部调用校验失败","data":null}""");
    }
}
