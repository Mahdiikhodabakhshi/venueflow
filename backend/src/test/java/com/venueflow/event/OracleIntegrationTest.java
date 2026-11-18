package com.venueflow.event;

import java.time.Duration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base for integration tests: one real Oracle Free container shared by all *IT classes.
 * The image tag matches infra/docker-compose.yml. The container's application user is a normal
 * (non-SYS) user, like in Compose. Schema creation is done by Liquibase on context startup.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "application.frontend-url=http://localhost:4200",
        "spring.datasource.password=venueflow-test-only"
})
@Import(MockOidcClientConfiguration.class)
public abstract class OracleIntegrationTest {

    public static final String TEST_ISSUER = "http://localhost:8180/realms/venueflow";

    @ServiceConnection
    static final OracleContainer ORACLE = new OracleContainer(
            DockerImageName.parse("gvenzl/oracle-free:23.9-slim-faststart"))
            .withUsername("venueflow")
            .withPassword("venueflow-test-only")
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        ORACLE.start(); // singleton; stopped by Testcontainers' Ryuk at JVM exit
    }
}
