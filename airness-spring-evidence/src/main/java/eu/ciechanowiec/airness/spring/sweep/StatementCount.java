package eu.ciechanowiec.airness.spring.sweep;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.SneakyThrows;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * The SQL statements one page request runs, told to the browser sweep in the {@value #HEADER} response header.
 *
 * <p>It wraps every other filter, so the statements of the session store, of the security chain and of a view
 * that reads lazily while it renders all count. Only a page counts: a {@code GET} that accepts HTML, as a browser
 * navigating to an address asks. Its body is held until the handler finished, because a view flushes what it
 * wrote and a header written after that would never be sent. An answer the handler finishes asynchronously is
 * released when it completes, without the header. The statements are counted on the thread that serves the
 * request, so work the request hands to another thread is not counted.
 */
final class StatementCount implements Filter, Ordered {

    /**
     * The response header that carries the count.
     */
    static final String HEADER = "Airness-Statements";

    private static final String BEAN = "airnessSweepStatementCount";

    private final ScopedValue<AtomicInteger> current;

    private StatementCount() {
        this.current = ScopedValue.newInstance();
    }

    /**
     * Counts the statements of every data source the given beans create, and registers the filter that reports them.
     *
     * @param beans the bean factory of the application, before it is refreshed
     */
    static void install(ConfigurableListableBeanFactory beans) {
        StatementCount count = new StatementCount();
        beans.addBeanPostProcessor(new CountedJdbc(count));
        beans.registerSingleton(BEAN, count);
    }

    /**
     * Counts one statement against the request the calling thread serves, if it serves one.
     */
    void counted() {
        if (this.current.isBound()) {
            this.current.get().incrementAndGet();
        }
    }

    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE;
    }

    @Override
    public void doFilter(
        ServletRequest request, ServletResponse response, FilterChain chain
    ) throws IOException, ServletException {
        if (
            request instanceof HttpServletRequest page && response instanceof HttpServletResponse answer && isPage(page)
        ) {
            this.counting(page, answer, chain);
        } else {
            chain.doFilter(request, response);
        }
    }

    private void counting(
        HttpServletRequest page, HttpServletResponse answer, FilterChain chain
    ) throws IOException, ServletException {
        AtomicInteger statements = new AtomicInteger();
        ContentCachingResponseWrapper held = new ContentCachingResponseWrapper(answer);
        ScopedValue.where(this.current, statements).run(() -> passedOn(chain, page, held));
        if (page.isAsyncStarted()) {
            page.getAsyncContext().addListener(new Release(held));
        } else {
            held.setHeader(HEADER, String.valueOf(statements.get()));
            held.copyBodyToResponse();
        }
    }

    // The chain's own exceptions leave the scope as the chain threw them.
    @SneakyThrows
    private static void passedOn(FilterChain chain, ServletRequest request, ServletResponse response) {
        chain.doFilter(request, response);
    }

    private static boolean isPage(HttpServletRequest request) {
        String accepted = Optional.ofNullable(request.getHeader(HttpHeaders.ACCEPT)).orElse("");
        return HttpMethod.GET.matches(request.getMethod()) && accepted.contains(MediaType.TEXT_HTML_VALUE);
    }

    /**
     * Sends the held body of an answer the handler finished asynchronously, once it completes.
     *
     * @param held the answer whose body is held
     */
    private record Release(ContentCachingResponseWrapper held) implements AsyncListener {

        @Override
        public void onComplete(AsyncEvent event) throws IOException {
            this.held.copyBodyToResponse();
        }

        @Override
        public void onTimeout(AsyncEvent event) {
            // The container answers a timed-out request itself, and completes it afterwards.
        }

        @Override
        public void onError(AsyncEvent event) {
            // The container answers a failed request itself, and completes it afterwards.
        }

        // Starting the request asynchronously again clears its listeners, so this one registers itself anew.
        @Override
        public void onStartAsync(AsyncEvent event) {
            event.getAsyncContext().addListener(this);
        }
    }
}
