package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessEqualityReadsFinalFieldsTest {

    private static final String CHECK = AirnessEqualityReadsFinalFields.class.getSimpleName();

    @Test
    void reportsEachMutableFieldEqualityHashingAndOrderingReadInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Objects;

            class Account implements Comparable<Account> {
                private String name;
                private int balance;
                private final String id;

                Account(String name, int balance, String id) {
                    this.name = name;
                    this.balance = balance;
                    this.id = id;
                }

                void rename(String renamed) {
                    this.name = renamed;
                    this.balance++;
                }

                @Override
                public boolean equals(Object other) {
                    return other instanceof Account account && this.id.equals(account.id)
                        && Objects.equals(this.name, account.name) /* reported */
                        && balance == account.balance; /* reported */
                }

                @Override
                public int hashCode() {
                    return Objects.hash(id, name); /* reported */
                }

                @Override
                public int compareTo(Account other) {
                    return Integer.compare(other.balance, this.balance); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesFinalStaticAndForeignFields(@TempDir Path directory) {
        String source = """
            package example;

            class Settled {
                private static int created;
                private final String id;
                private final Holder holder;

                Settled(String id, Holder holder) {
                    this.id = id;
                    this.holder = holder;
                    created++;
                }

                @Override
                public boolean equals(Object other) {
                    return other instanceof Settled settled && this.id.equals(settled.id)
                        && this.holder.count == settled.holder.count && created >= 0;
                }

                @Override
                public int hashCode() {
                    return this.id.hashCode();
                }

                static final class Holder {
                    int count;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesACachedHashAndAMethodTheRuleDoesNotRead(@TempDir Path directory) {
        String source = """
            package example;

            class Cached implements Comparable<Cached> {
                private final String id;
                private int hash;
                private String note;

                Cached(String id) {
                    this.id = id;
                    this.note = "";
                }

                void annotate(String annotated) {
                    this.note = annotated;
                }

                @Override
                public int hashCode() {
                    int cached = this.hash;
                    if (cached == 0) {
                        cached = this.id.hashCode();
                        this.hash = cached;
                    }
                    return cached;
                }

                public boolean equals(Cached other) {
                    return this.note.equals(other.note);
                }

                @Override
                @lombok.Generated
                public int compareTo(Cached other) {
                    return this.note.compareTo(other.note);
                }

                @Override
                public String toString() {
                    return this.note;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesAPersistentEntityAndARecord(@TempDir Path directory) {
        String entity = """
            package example;

            import jakarta.persistence.Entity;
            import jakarta.persistence.Id;

            @Entity
            class Order {
                @Id
                private long id;

                @Override
                public boolean equals(Object other) {
                    return other instanceof Order order && this.id == order.id;
                }

                @Override
                public int hashCode() {
                    return Long.hashCode(this.id);
                }
            }
            """;
        String value = """
            package example;

            record Point(int x, int y) {
                @Override
                public boolean equals(Object other) {
                    return other instanceof Point point && this.x == point.x && this.y == point.y;
                }

                @Override
                public int hashCode() {
                    return 31 * this.x + this.y;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, entity, value));
    }
}
