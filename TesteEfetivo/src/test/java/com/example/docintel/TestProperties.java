package com.example.docintel;

import com.example.docintel.shared.AppProperties;
import java.nio.file.Path;
import java.time.Duration;

public final class TestProperties {
    private TestProperties() {}
    public static AppProperties at(Path root) {
        return new AppProperties(root, 10, 20 * 1024 * 1024, 10, 50000, 1600, 200,
                6, 0.25, 0.65, 16000, 4000, 2000, 20, Duration.ofMinutes(60), 10,
                new AppProperties.Ai("http://127.0.0.1:9", "synthetic-test-key", "test-chat", "test-embedding", "", "", Duration.ofSeconds(2), null, null, 1000));
    }
}
