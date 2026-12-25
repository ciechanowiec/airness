package org.sample;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.security.GeneralSecurityException;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Cipher;

/**
 * One defect for each check the harness turns on beyond Error Prone's own default set.
 */
final class Planted implements Comparable<Planted> {

    static transient int shared;

    private final int rank;

    Planted(int rank) {
        this.rank = rank;
    }

    @Override
    public boolean equals(Object other) {
        return this.getClass() == other.getClass() && this.rank == ((Planted) other).rank;
    }

    @Override
    public int hashCode() {
        return this.rank;
    }

    @Override
    public int compareTo(Planted other) {
        return this.rank < other.rank ? -1 : 1;
    }

    long pause(long timeoutSeconds) {
        long timeoutMillis = timeoutSeconds;
        return timeoutMillis;
    }

    Cipher cipher() throws GeneralSecurityException {
        return Cipher.getInstance("AES");
    }

    Object read(InputStream stream) throws IOException, ClassNotFoundException {
        return new ObjectInputStream(stream).readObject();
    }

    int boxed(int value) {
        Integer held = value;
        return held + 1;
    }

    void print(Optional<String> name) {
        name.ifPresent(present -> System.out.println(name.get()));
    }

    boolean digits(String text) {
        Pattern pattern = Pattern.compile("[0-9]+");
        return pattern.matcher(text).matches();
    }

    @Target(ElementType.METHOD)
    @interface Column {
    }

    record Row(@Column String name) {

        @Override
        public String name() {
            return this.name.strip();
        }
    }
}
