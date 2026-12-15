package com.weave.message;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 域边界约束：{@code im} 与 {@code notification} 互不依赖，只共享 {@code push} / {@code common} / {@code config}。
 * <p>
 * 没有引入 ArchUnit：这里只需要一条规则，用源码扫描实现，零额外依赖。
 * 规则失效通常意味着有人"顺手"在私信域里写了通知的业务逻辑，正是要拦住的那种腐化。
 */
class DomainBoundaryTest {

    private static final Path SOURCE = Path.of("src", "main", "java", "com", "weave", "message");

    @Test
    @DisplayName("私信域不依赖通知域")
    void imDoesNotDependOnNotification() throws IOException {
        assertNoReference("im", "com.weave.message.notification");
    }

    @Test
    @DisplayName("通知域不依赖私信域")
    void notificationDoesNotDependOnIm() throws IOException {
        assertNoReference("notification", "com.weave.message.im");
    }

    @Test
    @DisplayName("push 是共享能力，不能反向依赖任何业务域")
    void pushDoesNotDependOnDomains() throws IOException {
        assertNoReference("push", "com.weave.message.im");
        assertNoReference("push", "com.weave.message.notification");
    }

    private void assertNoReference(String owner, String forbidden) throws IOException {
        Path dir = SOURCE.resolve(owner);
        assertTrue(Files.isDirectory(dir), "源码目录不存在: " + dir.toAbsolutePath());
        try (Stream<Path> files = Files.walk(dir)) {
            List<String> offenders = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> read(path).contains(forbidden))
                    .map(path -> SOURCE.relativize(path).toString().replace('\\', '/'))
                    .toList();
            assertTrue(offenders.isEmpty(),
                    owner + " 域不允许引用 " + forbidden + "，但发现: " + offenders);
        }
    }

    private String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}