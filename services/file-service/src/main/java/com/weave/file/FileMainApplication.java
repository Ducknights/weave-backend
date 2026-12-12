package com.weave.file;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 文件服务启动类。
 * <p>
 * 定位：**全站文件的唯一控制面**，不碰文件字节、不持有数据库。
 * <ul>
 *   <li>写路径：签发单次 PUT / 分片上传 URL，对象 Key 与允许类型/大小在这里唯一决定；</li>
 *   <li>读路径：把对象 Key 换成浏览器可访问的临时 GET URL（{@code /api/file/url(s)}），
 *       取代原来分散在内容服务、用户服务里的本地签名；</li>
 *   <li>presign 配额（按用户按小时计数）。</li>
 * </ul>
 * <b>可用性权衡（必须知道）</b>：读路径收归到这里之后，本服务不可用会导致
 * **全站图片/视频都取不到 URL**（包括已发布内容），而不再只是「申请上传 URL 失败」。
 * 因此它要按读路径的可用性标准部署：至少两副本 + 读 URL 走 Redis 缓存，
 * 网关也要为它单独配超时/降级。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class FileMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(FileMainApplication.class, args);
    }
}
