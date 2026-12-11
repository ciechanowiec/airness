package eu.ciechanowiec.airness.spring.sweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.Filter;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot runs the statement count for every application, and it counts only where the sweep turned it on.
 */
class SweepStatementsTest {

    private static ConfigurableApplicationContext started(Map<String, Object> properties) {
        SpringApplication application = new SpringApplication(Stored.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setRegisterShutdownHook(false);
        application.setDefaultProperties(properties);
        return application.run();
    }

    @Test
    void countsTheStatementsOfAnApplicationTheSweepVisits() {
        try (ConfigurableApplicationContext context = started(Map.of(SweepStatements.SETTING, "true"))) {
            assertTrue(Proxy.isProxyClass(context.getBean(DataSource.class).getClass()), "the data source counts");
            assertEquals(1, context.getBeansOfType(Filter.class).size(), "the count reaches the response");
        }
    }

    @Test
    void leavesEveryOtherApplicationAsItStarted() {
        try (ConfigurableApplicationContext context = started(Map.of())) {
            assertFalse(Proxy.isProxyClass(context.getBean(DataSource.class).getClass()), "the data source is its own");
            assertEquals(Map.of(), context.getBeansOfType(Filter.class), "no filter answers for the sweep");
        }
    }

    @Test
    void leavesAnApplicationThatTurnedTheCountOffAlone() {
        try (ConfigurableApplicationContext context = started(Map.of(SweepStatements.SETTING, "false"))) {
            assertFalse(Proxy.isProxyClass(context.getBean(DataSource.class).getClass()));
        }
    }

    /**
     * An application holding one data source, a real database in memory.
     */
    @Configuration(proxyBeanMethods = false)
    private static final class Stored {

        @Bean
        DataSource database() {
            JdbcDataSource database = new JdbcDataSource();
            database.setURL("jdbc:h2:mem:" + UUID.randomUUID());
            return database;
        }
    }
}
