package eu.ciechanowiec.airness.spring.sweep;

import java.util.Objects;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringApplicationRunListener;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Counts the SQL statements each page of the application runs while the browser sweep visits it, so a page that
 * asks the database once more for every row it shows fails the sweep rather than passing on a few demonstration
 * rows.
 *
 * <p>Spring Boot constructs this listener from {@code spring.factories} for every application run: in a test JVM,
 * which has this artifact at test scope, and in the copy of the packaged application the browser sweep launches,
 * which the e2e gate gives this artifact. Only the sweep sets {@value #SETTING}, so everywhere else the listener
 * does nothing and loads no class of the servlet stack or of JDBC, and the archive that ships never holds it.
 */
public final class SweepStatements implements SpringApplicationRunListener {

    /**
     * The setting the browser sweep turns the count on with, as the environment variable
     * {@code AIRNESS_SWEEP_STATEMENTS}.
     */
    static final String SETTING = "airness.sweep.statements";

    /**
     * Creates the listener for one Spring application run.
     *
     * @param application the application being run
     * @param arguments   its command-line arguments
     */
    public SweepStatements(SpringApplication application, String... arguments) {
        Objects.requireNonNull(application, "Spring Boot supplied no application");
        Objects.requireNonNull(arguments, "Spring Boot supplied no application arguments");
    }

    @Override
    public void contextPrepared(ConfigurableApplicationContext context) {
        if (context.getEnvironment().getProperty(SETTING, Boolean.class, Boolean.FALSE)) {
            StatementCount.install(context.getBeanFactory());
        }
    }
}
