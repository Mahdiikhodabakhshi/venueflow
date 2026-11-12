package com.venueflow.event;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base for integration tests: one real Oracle Free container shared by all *IT classes.
 * The image tag matches infra/docker-compose.yml. The container's application user is a normal
 * (non-SYS) user, like in Compose. Schema creation is done by Liquibase on context startup.
 */
@SpringBootTest
abstract class OracleIntegrationTest {

    @ServiceConnection
    static final OracleContainer ORACLE = new OracleContainer(
            DockerImageName.parse("gvenzl/oracle-free:23.9-slim-faststart"))
            .withUsername("venueflow")
            .withPassword("venueflow-test-only");

    static {
        ORACLE.start(); // singleton; stopped by Testcontainers' Ryuk at JVM exit
    }
}
