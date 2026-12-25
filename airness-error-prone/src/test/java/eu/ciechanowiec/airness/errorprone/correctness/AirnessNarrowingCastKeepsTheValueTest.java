package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessNarrowingCastKeepsTheValueTest {

    private static final String CHECK = AirnessNarrowingCastKeepsTheValue.class.getSimpleName();

    @Test
    void reportsALongOrFloatingValueCastToANarrowerIntegralTypeInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.time.Duration;
            import java.util.List;

            class Narrowing {
                void narrow(long count, double ratio, float share, List<String> names, Duration timeout) {
                    int index = (int) count; /* reported */
                    short small = (short) count; /* reported */
                    byte octet = (byte) count; /* reported */
                    char letter = (char) count; /* reported */
                    int percent = (int) (ratio * 100); /* reported */
                    long whole = (long) ratio; /* reported */
                    int part = (int) share; /* reported */
                    int total = (int) names.stream().count(); /* reported */
                    int millis = (int) timeout.toMillis(); /* reported */
                    int huge = (int) 10_000_000_000L; /* reported */
                    int half = (int) 2.5; /* reported */
                    int boxed = (int) (long) Long.valueOf(count); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesACastThatKeepsTheValueOrSaysWhatItDrops(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Narrowing {
                void narrow(long count, double ratio, float share, int code, List<String> names) {
                    int exact = Math.toIntExact(names.stream().count());
                    int constant = (int) 5L;
                    int whole = (int) 2.0;
                    char last = (char) 65_535L;
                    long rounded = (long) Math.round(ratio);
                    int roundedFloat = (int) Math.round(share);
                    int narrowRound = (int) Math.round(ratio);
                    int floor = (int) Math.floor(ratio);
                    int ceil = (int) StrictMath.ceil(ratio);
                    int rint = (int) Math.rint(ratio);
                    short small = (short) code;
                    byte octet = (byte) 0xFF;
                    char letter = (char) code;
                    float single = (float) ratio;
                    double widened = (double) count;
                    long longer = (long) code;
                    Object boxed = (Object) count;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesTheCastOfA32BitChecksumToIntAndReportsAnyOther(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.zip.Adler32;
            import java.util.zip.CRC32;
            import java.util.zip.CRC32C;
            import java.util.zip.CheckedInputStream;
            import java.util.zip.Checksum;

            class Sums {
                void sum(CRC32 crc, CRC32C other, Adler32 adler, Checksum any, CheckedInputStream stream, long value) {
                    int first = (int) crc.getValue();
                    int second = (int) (adler.getValue());
                    int third = (int) other.getValue();
                    int wide = (int) any.getValue(); /* reported */
                    int streamed = (int) stream.getChecksum().getValue(); /* reported */
                    int fourth = Integer.parseUnsignedInt(Long.toString(value));
                    short low = (short) crc.getValue(); /* reported */
                    int held = (int) value; /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }
}
