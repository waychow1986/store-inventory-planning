package com.storeplanning.invplan.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** 时间口径（计划 3.1、5.4）：SQL 中不得使用数据库时间函数，所有“当前时间”由应用按 UTC 传入。 */
class NoDatabaseTimeFunctionsTest {
    private static final Pattern FORBIDDEN = Pattern.compile("(?i)(?<![.\\w])(NOW\\s*\\(|CURRENT_TIMESTAMP|SYSDATE\\s*\\(|UTC_TIMESTAMP\\s*\\(|CURDATE\\s*\\(|CURRENT_DATE)");

    @Test
    void mainSourcesAndMigrationsDoNotUseDatabaseClock() throws IOException {
        List<Path> roots = List.of(Path.of("src/main/java"), Path.of("src/main/resources/db/migration"));
        StringBuilder offenders = new StringBuilder();
        for (Path root : roots) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path f : files.filter(Files::isRegularFile).toList()) {
                    String text = Files.readString(f);
                    if (FORBIDDEN.matcher(text).find()) {
                        offenders.append(f).append('\n');
                    }
                }
            }
        }
        assertThat(offenders.toString()).isEmpty();
    }
}
