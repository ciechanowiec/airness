package eu.ciechanowiec.airness.spring.sweep;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import lombok.SneakyThrows;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Hands every data source of the application out wrapped, so each statement run through it is counted.
 *
 * <p>A connection the data source opens and a statement that connection prepares are wrapped in turn, and every
 * call whose name begins with {@code execute} counts once, a batch included. Every call, {@code unwrap} among them,
 * reaches the object it wraps, so a framework that asks for the pool or the driver behind it still finds them.
 */
final class CountedJdbc implements BeanPostProcessor {

    private static final String EXECUTE = "execute";
    private static final String EQUALS = "equals";
    private static final String HASH_CODE = "hashCode";

    private final StatementCount count;

    /**
     * Counts against the given count.
     *
     * @param count the count of the request each statement belongs to
     */
    CountedJdbc(StatementCount count) {
        this.count = count;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof DataSource ? this.wrapped(DataSource.class, bean) : bean;
    }

    private Object wrapped(Class<?> type, Object target) {
        return Proxy.newProxyInstance(
            CountedJdbc.class.getClassLoader(), new Class<?>[] {type}, new Counted(target, this, this.count)
        );
    }

    /**
     * One wrapped data source, connection or statement.
     *
     * @param target what it wraps
     * @param jdbc   what wraps what it hands out
     * @param count  the count of the request each statement belongs to
     */
    private record Counted(Object target, CountedJdbc jdbc, StatementCount count) implements InvocationHandler {

        // The JDBC interfaces declare no other equals or hashCode, so the name alone tells the two apart.
        @Override
        public @Nullable Object invoke(Object proxy, Method method, @Nullable Object @Nullable [] arguments) {
            return switch (method.getName()) {
                case EQUALS -> this.wrapsTheSame(Objects.requireNonNull(arguments)[0]);
                case HASH_CODE -> this.target.hashCode();
                default -> this.forwarded(method, arguments);
            };
        }

        // The cause a call threw leaves the wrapper as the object it wraps threw it.
        @SneakyThrows
        private @Nullable Object forwarded(Method method, @Nullable Object @Nullable... arguments) {
            if (this.target instanceof Statement && method.getName().startsWith(EXECUTE)) {
                this.count.counted();
            }
            try {
                return this.next(method, method.invoke(this.target, arguments));
            } catch (InvocationTargetException exception) {
                throw Objects.requireNonNullElse(exception.getCause(), exception);
            }
        }

        // A connection a data source opens, or a statement a connection prepares, typed as the method declares it.
        private @Nullable Object next(Method method, @Nullable Object result) {
            Class<?> type = method.getReturnType();
            boolean opened = this.target instanceof DataSource && type == Connection.class;
            boolean prepared = this.target instanceof Connection && Statement.class.isAssignableFrom(type);
            return Optional.ofNullable(result)
                .filter(_ -> opened || prepared)
                .map(handed -> this.jdbc.wrapped(type, handed))
                .orElse(result);
        }

        // Two wrappers are equal when they wrap the same object, whatever the object it wraps says of a wrapper.
        private boolean wrapsTheSame(@Nullable Object other) {
            return Optional.ofNullable(other)
                .filter(candidate -> Proxy.isProxyClass(candidate.getClass()))
                .map(Proxy::getInvocationHandler)
                .filter(this::equals)
                .isPresent();
        }
    }
}
