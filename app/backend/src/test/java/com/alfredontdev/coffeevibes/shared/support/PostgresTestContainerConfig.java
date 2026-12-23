package com.alfredontdev.coffeevibes.shared.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfig {

    /** Prisma owns the schema; tests run against the very same migration files. Maven runs from app/backend. */
    private static final Path PRISMA_MIGRATIONS =
            Path.of("..", "legacy-backend-express", "prisma", "migrations");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine");
        for (Path sql : prismaMigrations()) {
            String name = sql.getParent().getFileName() + ".sql";
            container.withCopyFileToContainer(
                    MountableFile.forHostPath(sql), "/docker-entrypoint-initdb.d/" + name);
        }
        return container;
    }

    private static List<Path> prismaMigrations() {
        try (Stream<Path> dirs = Files.list(PRISMA_MIGRATIONS)) {
            List<Path> scripts = dirs.filter(Files::isDirectory)
                    .sorted()
                    .map(d -> d.resolve("migration.sql"))
                    .filter(Files::exists)
                    .toList();
            if (scripts.isEmpty()) {
                throw new IllegalStateException("No Prisma migrations found in " + PRISMA_MIGRATIONS.toAbsolutePath());
            }
            return scripts;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read Prisma migrations in " + PRISMA_MIGRATIONS.toAbsolutePath(), e);
        }
    }
}
