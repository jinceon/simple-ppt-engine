package io.gitee.jinceon.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 测试产物统一输出到 target/test-output，避免污染 src/test/resources */
public final class TestFiles {
    private TestFiles() {}

    public static String output(String fileName) {
        Path dir = Paths.get("target", "test-output");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return dir.resolve(fileName).toString();
    }
}
