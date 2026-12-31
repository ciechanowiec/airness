package eu.ciechanowiec.airness.governance.report;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Element;

/**
 * The day an entry of a suppression document ends on, which its {@code until} attribute states, or else its group's.
 *
 * <p>Any entry may state one. An entry for a system package of a container image must, and the day is never far off: it
 * excuses a vulnerability that has a fix the image's base is late to ship, so it buys time to change the base rather
 * than settling the matter.
 */
@UtilityClass
final class SuppressionEnd {

    private static final String UNTIL = "until";
    private static final int DATE_LENGTH = 10;
    // How many days ahead an entry for a system package may end.
    private static final int LONGEST = 90;

    /**
     * The day an entry ends on.
     *
     * @param entry the entry
     * @return the day, empty for an entry without an end
     * @throws DateTimeParseException when the attribute holds no calendar date
     */
    static Optional<LocalDate> of(Element entry) {
        return written(entry).map(LocalDate::parse);
    }

    /**
     * What is wrong with the end of an entry.
     *
     * @param entry         the entry
     * @param systemPackage whether it excuses a system package
     * @param today         the date
     * @return what the entry has to do instead, empty when nothing is wrong
     */
    static Optional<String> fault(Element entry, boolean systemPackage, LocalDate today) {
        Optional<String> written = written(entry);
        if (written.filter(text -> !calendarDate(text)).isPresent()) {
            return Optional.of("write its until date, or its group's, as YYYY-MM-DD");
        }
        LocalDate last = today.plusDays(LONGEST);
        String fault = written.isEmpty()
            ? "say when it ends in an until attribute, as YYYY-MM-DD, because it excuses a system package of a"
                + " container image, whose fix exists"
            : "end it within " + LONGEST + " days, on " + last + " at the latest, and renew it then only if no other"
                + " base image ships the fix";
        return Optional.of(fault).filter(_ -> systemPackage)
            .filter(_ -> written.map(LocalDate::parse).filter(end -> !end.isAfter(last)).isEmpty());
    }

    private static Optional<String> written(Element entry) {
        // A schema date may end in a time zone, which no date is told apart by here.
        return Stream.of(entry, entry.getParentNode()).filter(Element.class::isInstance).map(Element.class::cast)
            .map(holder -> holder.getAttribute(UNTIL).strip()).filter(date -> !date.isEmpty())
            .map(date -> date.substring(0, Math.min(DATE_LENGTH, date.length()))).findFirst();
    }

    private static boolean calendarDate(String text) {
        try {
            return text.equals(LocalDate.parse(text).toString());
        } catch (DateTimeParseException _) {
            return false;
        }
    }
}
