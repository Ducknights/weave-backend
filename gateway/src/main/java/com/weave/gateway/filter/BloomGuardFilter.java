package com.weave.gateway.filter;

import com.weave.gateway.config.BloomGuardProperties;
import com.weave.gateway.exception.BusinessException;
import com.weave.gateway.model.GatewayStatus;
import com.weave.redis.bloom.BloomResource;
import com.weave.redis.bloom.BloomService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关层布隆守护：在请求进入下游服务之前，用布隆过滤器挡掉"一定不存在"的资源 ID。
 * <p>
 * <ul>
 *   <li>ID 合法性交给 {@link BloomResource#canonicalize}，静态段自动放行；</li>
 *   <li>{@code SHADOW} 模式下只记录不拦截，可以先观察再加开关；</li>
 *   <li>预热未完成（{@link BloomService#isReady} 为 false）时一律放行。</li>
 * </ul>
 */
@Slf4j
@Order(-2)
@Component
@RequiredArgsConstructor
public class BloomGuardFilter implements GlobalFilter {

    private final BloomService bloomService;
    private final BloomGuardProperties properties;

    private List<CompiledRule> rules = List.of();

    /**
     * 编译规则
     */
    @PostConstruct
    void compileRules() {
        PathPatternParser parser = new PathPatternParser();
        List<CompiledRule> compiled = new ArrayList<>();
        for (BloomGuardProperties.Rule rule : properties.getRules()) {
            if (rule.getResource() == null || rule.getPattern() == null || rule.getPattern().isBlank()) {
                log.warn("[Bloom] 忽略不完整的守护规则: resource={}, pattern={}",
                        rule.getResource(), rule.getPattern());
                continue;
            }
            try {
                compiled.add(new CompiledRule(rule.getResource(), parser.parse(rule.getPattern())));
            } catch (RuntimeException e) {
                // 单条规则写错了不该影响网关启动
                log.error("[Bloom] 守护规则编译失败，已忽略: pattern={}", rule.getPattern(), e);
            }
        }
        this.rules = List.copyOf(compiled);
        log.info("[Bloom] 网关守护: mode={}, rules={}", properties.getMode(), rules.size());
    }

    /**
     * 网关过滤器
     *
     * @param exchange  交换机
     * @param chain     链
     * @return          Mono<Void>
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 关闭或无规则时直接放行
        if (properties.getMode() == BloomGuardProperties.Mode.OFF || rules.isEmpty()) {
            return chain.filter(exchange);
        }

        // 获取路径
        PathContainer path = exchange.getRequest().getPath();
        // 遍历规则
        for (CompiledRule rule : rules) {
            // 匹配路径
            PathPattern.PathMatchInfo matchInfo = rule.pattern().matchAndExtract(path);
            if (matchInfo == null) {
                continue;
            }
            // 获取 ID
            String rawId = matchInfo.getUriVariables().get("id");
            // ID 不存在则放行
            if (rawId == null) {
                return chain.filter(exchange);
            }
            // Redisson 是阻塞客户端，统一挪到弹性线程池，避免占用 Netty 事件循环
            // 执行拦截判断
            return Mono.fromCallable(() -> shouldReject(rule, rawId))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(reject -> reject
                            ? reject(exchange, rule, rawId, chain)
                            : chain.filter(exchange));
        }
        return chain.filter(exchange);
    }

    /**
     * 是否拦截
     *
     * @param rule      规则
     * @param rawId     原始 ID
     * @return          是否拦截
     */
    private boolean shouldReject(CompiledRule rule, String rawId) {
        // 如果预热未完成则不拦截
        if (!bloomService.isReady(rule.resource())) {
            return false;
        }
        // 布隆过滤器判断 ID 不存在
        return !bloomService.mightExist(rule.resource(), rawId);
    }

    /**
     * 拦截
     *
     * @param exchange  交换机
     * @param rule      规则
     * @param rawId     原始 ID
     * @param chain     链
     * @return          Mono<Void>
     */
    private Mono<Void> reject(ServerWebExchange exchange,
                              CompiledRule rule,
                              String rawId,
                              GatewayFilterChain chain) {
        // SHADOW 模式下只记录不拦截
        if (properties.getMode() == BloomGuardProperties.Mode.SHADOW) {
            if (log.isDebugEnabled()) {
                log.debug("[Bloom][SHADOW] 命中不存在的资源（未拦截）: resource={}, id={}, path={}",
                        rule.resource(), rawId, exchange.getRequest().getPath());
            }
            return chain.filter(exchange);
        }
        log.info("[Bloom] 拦截不存在的资源: resource={}, id={}, path={}",
                rule.resource(), rawId, exchange.getRequest().getPath());
        // 拦截后，抛出业务异常
        return Mono.error(new BusinessException(GatewayStatus.RESOURCE_NOT_FOUND));
    }

    private record CompiledRule(BloomResource resource, PathPattern pattern) {
    }
}
