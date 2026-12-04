package com.example.starter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

@DatabaseTest
class ApplicationTest {

    private final PostgreSQLContainer database;

    ApplicationTest(PostgreSQLContainer database) {
        this.database = database;
    }

    @Test
    void startsTheApplicationFromTheCommandLine() {
        // Every setting the application refuses to start without is passed, which is what a deployment
        // does: the database it reads, the identity provider it signs people in through, where it
        // stores files and has their pictures rendered, and where its email comes from and goes.
        List<String> given = List.of(
            "--server.port=0",
            "--spring.datasource.url=%s".formatted(this.database.getJdbcUrl()),
            "--spring.datasource.username=%s".formatted(this.database.getUsername()),
            "--spring.datasource.password=%s".formatted(this.database.getPassword())
        );
        Stream<Map<String, String>> settings = Stream.of(
            Containers.mediaSettings(), Containers.providerSettings(), Containers.mailSettings()
        );
        String[] arguments = settings.flatMap(group -> group.entrySet().stream())
            .map(setting -> "--%s=%s".formatted(setting.getKey(), setting.getValue()))
            .collect(Collectors.toCollection(() -> new ArrayList<>(given)))
            .toArray(String[]::new);
        assertDoesNotThrow(() -> Application.main(arguments));
    }
}
