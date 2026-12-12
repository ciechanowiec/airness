package eu.ciechanowiec.airness.spring.sweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.SneakyThrows;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * The statements a page request runs reach the response as one count, whichever JDBC call ran them.
 */
class StatementCountTest {

    private static final String HTML = "text/html,application/xhtml+xml,*/*;q=0.8";
    private static final String BODY = "<html>rows</html>";

    private final GenericApplicationContext context;

    StatementCountTest() {
        JdbcDataSource database = new JdbcDataSource();
        database.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        this.context = new GenericApplicationContext();
        this.context.registerBean("database", DataSource.class, () -> database);
        StatementCount.install(this.context.getBeanFactory());
        this.context.refresh();
    }

    @AfterEach
    void closeTheContext() {
        this.context.close();
    }

    private DataSource database() {
        return this.context.getBean(DataSource.class);
    }

    private StatementCount count() {
        return this.context.getBean(StatementCount.class);
    }

    private static MockHttpServletRequest page() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders");
        request.addHeader("Accept", HTML);
        return request;
    }

    @SneakyThrows
    private MockHttpServletResponse served(HttpServletRequest request, FilterChain chain) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        this.count().doFilter(request, response, chain);
        return response;
    }

    // Runs one statement through each call that executes one, and answers the page.
    private FilterChain everyCall() {
        return (_, response) -> {
            try (
                Connection connection = this.database().getConnection();
                Statement plain = connection.createStatement();
                PreparedStatement prepared = connection.prepareStatement("SELECT ?");
                CallableStatement called = connection.prepareCall("CALL 1")
            ) {
                plain.execute("CREATE TABLE IF NOT EXISTS item (id INT)");
                plain.executeUpdate("INSERT INTO item VALUES (1)");
                plain.executeQuery("SELECT id FROM item").close();
                plain.addBatch("INSERT INTO item VALUES (2)");
                plain.addBatch("INSERT INTO item VALUES (3)");
                plain.executeBatch();
                prepared.setInt(1, 1);
                prepared.executeQuery().close();
                called.execute();
            } catch (SQLException exception) {
                throw new IllegalStateException(exception);
            }
            response.getWriter().write(BODY);
            response.flushBuffer();
        };
    }

    @Test
    @SneakyThrows
    void countsEveryCallThatExecutesAStatementOfAPage() {
        MockHttpServletResponse response = this.served(page(), this.everyCall());
        assertEquals("6", response.getHeader(StatementCount.HEADER), "a batch counts once");
        assertEquals(BODY, response.getContentAsString(StandardCharsets.UTF_8), "the held body is sent");
    }

    @SneakyThrows
    private void assertUncounted(MockHttpServletRequest request) {
        MockHttpServletResponse response = this.served(request, this.everyCall());
        assertNull(response.getHeader(StatementCount.HEADER), request.getMethod() + " " + request.getHeader("Accept"));
        assertEquals(BODY, response.getContentAsString(StandardCharsets.UTF_8), "the answer passes through");
    }

    @Test
    void leavesAnAnswerThatIsNoPageAlone() {
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/orders");
        post.addHeader("Accept", HTML);
        this.assertUncounted(post);
        MockHttpServletRequest data = new MockHttpServletRequest("GET", "/orders");
        data.addHeader("Accept", "application/json");
        this.assertUncounted(data);
        this.assertUncounted(new MockHttpServletRequest("GET", "/orders"));
    }

    @Test
    @SneakyThrows
    void releasesThePageAnAsynchronousHandlerCompletes() {
        MockHttpServletRequest request = page();
        request.setAsyncSupported(true);
        MockHttpServletResponse response = this.served(
            request, (started, answer) -> {
                started.startAsync();
                answer.getWriter().write(BODY);
            }
        );
        assertEquals("", response.getContentAsString(StandardCharsets.UTF_8), "the body waits for completion");
        Objects.requireNonNull(request.getAsyncContext()).complete();
        assertEquals(BODY, response.getContentAsString(StandardCharsets.UTF_8));
        assertNull(response.getHeader(StatementCount.HEADER), "the answer was already handed over");
    }

    @Test
    @SneakyThrows
    void keepsReleasingThePageAHandlerStartsAgain() {
        MockHttpServletRequest request = page();
        request.setAsyncSupported(true);
        MockHttpServletResponse response = this.served(
            request, (started, answer) -> {
                started.startAsync();
                answer.getWriter().write(BODY);
            }
        );
        request.startAsync();
        assertHeldThroughTimeoutAndError(request, response);
        Objects.requireNonNull(request.getAsyncContext()).complete();
        assertEquals(BODY, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @SneakyThrows
    private static void assertHeldThroughTimeoutAndError(
        MockHttpServletRequest request, MockHttpServletResponse response
    ) {
        MockAsyncContext again = assertInstanceOf(MockAsyncContext.class, request.getAsyncContext());
        assertEquals(1, again.getListeners().size(), "the release registered itself again");
        AsyncListener release = again.getListeners().getFirst();
        AsyncEvent event = new AsyncEvent(again);
        release.onTimeout(event);
        release.onError(event);
        assertEquals(
            "", response.getContentAsString(StandardCharsets.UTF_8), "neither a timeout nor an error sends it"
        );
    }

    @Test
    @SneakyThrows
    void countsNothingOutsideAPage() {
        try (
            Connection connection = this.database().getConnection();
            Statement statement = connection.createStatement()
        ) {
            statement.execute("SELECT 1");
        }
        MockHttpServletResponse response = this.served(page(), (_, answer) -> answer.getWriter().write(BODY));
        assertEquals("0", response.getHeader(StatementCount.HEADER), "a statement no page ran is no page's");
    }

    @Test
    @SneakyThrows
    void stopsCountingWhenThePageFails() {
        IllegalStateException failure = new IllegalStateException("handler failed");
        MockHttpServletRequest request = page();
        MockHttpServletResponse failed = new MockHttpServletResponse();
        StatementCount count = this.count();
        FilterChain failing = (_, _) -> {
            throw failure;
        };
        assertSame(failure, assertThrows(IllegalStateException.class, () -> count.doFilter(request, failed, failing)));
        try (
            Connection connection = this.database().getConnection();
            Statement statement = connection.createStatement()
        ) {
            statement.execute("SELECT 1");
        }
        MockHttpServletResponse next = this.served(page(), (_, answer) -> answer.getWriter().write(BODY));
        assertEquals("0", next.getHeader(StatementCount.HEADER), "the failed page left no count behind");
    }

    @Test
    @SneakyThrows
    void reachesThePoolAndTheDriverBehindTheWrappedObjects() {
        DataSource database = this.database();
        assertTrue(database.isWrapperFor(JdbcDataSource.class));
        assertEquals(JdbcDataSource.class, database.unwrap(JdbcDataSource.class).getClass());
        JdbcDataSource driver = database.unwrap(JdbcDataSource.class);
        CountedJdbc jdbc = new CountedJdbc(this.count());
        Object first = jdbc.postProcessAfterInitialization(driver, "first");
        assertEquals(first, jdbc.postProcessAfterInitialization(driver, "second"), "two wrappers of one object");
        assertNotEquals(first, driver, "a wrapper and the object it wraps");
        assertNotEquals("driver", first, "a wrapper and an object of another kind");
        assertEquals(driver.hashCode(), first.hashCode(), "a wrapper hashes as the object it wraps");
        try (
            Connection connection = database.getConnection();
            Statement statement = connection.createStatement()
        ) {
            assertNotEquals(first, connection, "wrappers of two objects");
            assertFalse(connection.isClosed());
            assertThrows(SQLException.class, () -> statement.execute("NOT SQL"), "the driver's own refusal arrives");
        }
    }

    @Test
    void wrapsEveryOtherFilter() {
        assertEquals(Ordered.HIGHEST_PRECEDENCE, this.count().getOrder());
        assertEquals("plain", new CountedJdbc(this.count()).postProcessAfterInitialization("plain", "text"));
    }
}
