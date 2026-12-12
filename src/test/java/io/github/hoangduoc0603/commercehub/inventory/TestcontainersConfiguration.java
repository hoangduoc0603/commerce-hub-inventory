package io.github.hoangduoc0603.commercehub.inventory;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

// Chép mẫu order, bỏ Kafka: PostgreSQL + PgBouncer transaction như pg-main trên lab. Runtime đi qua PgBouncer bằng
// inventory_app; Flyway nối thẳng postgres bằng inventory_migrator.
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    static final String POSTGRES_IMAGE = "postgres:18.7";
    static final String PGBOUNCER_IMAGE =
            "ghcr.io/cloudnative-pg/pgbouncer:1.25.2-202609221033-trixie@sha256:b15c428057d1ffbc19fb70496911a5f1a47066dcc1315bf794f4e85ade29e2e5";
    static final int PGBOUNCER_PORT = 6432;

    @Bean
    Network network() {
        return Network.newNetwork();
    }

    @Bean
    PostgreSQLContainer postgres(Network network) {
        return new PostgreSQLContainer(POSTGRES_IMAGE)
                .withNetwork(network)
                .withNetworkAliases("postgres")
                .withDatabaseName("inventory")
                .withInitScript("testcontainers/inventory-roles.sql");
    }

    @Bean
    GenericContainer<?> pgbouncer(Network network, PostgreSQLContainer postgres) {
        return new GenericContainer<>(PGBOUNCER_IMAGE)
                .withNetwork(network)
                .dependsOn(postgres)
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("testcontainers/pgbouncer.ini", 0644),
                        "/etc/pgbouncer/pgbouncer.ini")
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("testcontainers/userlist.txt", 0644),
                        "/etc/pgbouncer/userlist.txt")
                .withExposedPorts(PGBOUNCER_PORT);
    }

    @Bean
    DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres, GenericContainer<?> pgbouncer) {
        return registry -> {
            registry.add("spring.datasource.url", () -> "jdbc:postgresql://%s:%d/inventory"
                    .formatted(pgbouncer.getHost(), pgbouncer.getMappedPort(PGBOUNCER_PORT)));
            registry.add("spring.datasource.username", () -> "inventory_app");
            registry.add("spring.datasource.password", () -> "inventory_app_test");
            registry.add("spring.flyway.url", postgres::getJdbcUrl);
            registry.add("spring.flyway.user", () -> "inventory_migrator");
            registry.add("spring.flyway.password", () -> "inventory_migrator_test");
        };
    }

    // Cửa sổ nhìn vào DB cho test: superuser "test" nối thẳng postgres, bỏ qua RLS. Để ĐỌC kết quả và để cố ý làm hỏng
    // dữ liệu (test BR-29); mọi lần ghi của app vẫn đi qua inventory_app + PgBouncer + RLS.
    @Bean
    InventoryDb inventoryDb(PostgreSQLContainer postgres) {
        return new InventoryDb(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
}
