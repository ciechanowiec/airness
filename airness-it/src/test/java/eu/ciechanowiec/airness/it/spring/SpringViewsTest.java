package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringViewsTest {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String TEMPLATES = "src/main/resources/templates/";
    private static final String MODULE_GOAL = "airness:spring-module";
    private static final String STAGE = "add";
    private static final String EVERYTHING = "--all";

    private static final String ROWS = """
        package org.sample;

        import org.springframework.stereotype.Controller;

        /**
         * Rows drawn through one fragment view.
         */
        @Controller
        public final class Rows {

            private static final String FRAGMENT = "row/list :: rows('one', 'two')";

            /**
             * Answers the rows fragment with an argument list too long for it.
             *
             * @return the fragment view name
             */
            @org.springframework.web.bind.annotation.GetMapping("/rows")
            public String rows() {
                return FRAGMENT;
            }
        }
        """;

    private static final String ROW_FAILURES = """
        package org.sample;

        import org.springframework.web.bind.annotation.ControllerAdvice;

        /**
         * The failure boundary of the controller fixture.
         */
        @ControllerAdvice
        public final class Failures {
        }
        """;

    private static final String ROW_LIST = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <body>
        <div th:fragment="rows(value)">
            <span th:text="${value}">Value</span>
        </div>
        </body>
        </html>
        """;

    private static final String PAGES = """
        package org.sample;

        import org.springframework.stereotype.Controller;
        import org.springframework.web.bind.annotation.GetMapping;
        import org.springframework.web.bind.annotation.ResponseBody;

        @Controller
        public final class Pages {

            private static final String PAGE = "room/list";
            private static final String CONTENT = "payload";

            @GetMapping("/rooms")
            public String page() {
                return PAGE;
            }

            @ResponseBody
            @GetMapping("/content")
            public String content() {
                return CONTENT;
            }
        }
        """;

    private static final String PAGE_FAILURES = """
        package org.sample;

        import org.springframework.web.bind.annotation.ControllerAdvice;
        import org.springframework.web.bind.annotation.ExceptionHandler;

        @ControllerAdvice
        public final class Failures {

            private static final String PAGE = "room/failure";

            @ExceptionHandler(IllegalArgumentException.class)
            public String failure() {
                return PAGE;
            }
        }
        """;

    private static final String ROOM = """
        <!DOCTYPE html>
        <html lang="en"><body><p>Room</p></body></html>
        """;

    @Test
    void anExplicitControllerFragmentArgumentMismatchFailsTheModuleGoal() {
        assertEquals(1, Run.VIEW_ARGUMENTS.status(), Run.VIEW_ARGUMENTS::toString);
    }

    @Test
    void theFragmentViewFindingNamesBothArgumentCounts() {
        assertTrue(
            Run.VIEW_ARGUMENTS.matches("Rows.java.*hands 2 argument[(]s[)].*declared to take 1"),
            Run.VIEW_ARGUMENTS::toString
        );
    }

    @Test
    void mixedControllersAndHtmlAdviceCannotHideMissingViews() {
        assertEquals(1, Run.VIEW_HANDLERS.status(), Run.VIEW_HANDLERS::toString);
    }

    @Test
    void theMissingControllerViewNamesItsReturnLine() {
        assertTrue(
            Run.VIEW_HANDLERS.matches("Pages.java: line 15: the view name room/list"), Run.VIEW_HANDLERS::toString
        );
    }

    @Test
    void theMissingAdviceViewNamesItsReturnLine() {
        assertTrue(
            Run.VIEW_HANDLERS.matches("Failures.java: line 13: the view name room/failure"), Run.VIEW_HANDLERS::toString
        );
    }

    @Test
    void supplyingBothTemplatesRepairsTheSameConsumer() {
        assertEquals(0, Run.VIEW_HANDLERS_REPAIRED.status(), Run.VIEW_HANDLERS_REPAIRED::toString);
    }

    /**
     * The module goal over copies of the spring consumer, run once, in order, when the first test reaches them: a
     * controller fragment view whose explicit argument list the fragment does not take, though both template and
     * fragment exist, then a controller mixing HTML and response-body methods beside exception advice, each naming a
     * view no template supplies, then the same consumer once both templates exist.
     */
    private static final class Run {

        private static final Execution VIEW_ARGUMENTS = SpringBuildFixtures.copy("spring-view-arguments")
            .write(MAIN + "Rows.java", ROWS).write(MAIN + "Failures.java", ROW_FAILURES)
            .write(TEMPLATES + "row/list.html", ROW_LIST).git(STAGE, EVERYTHING)
            .maven("spring_view_arguments", MODULE_GOAL);
        private static final Consumer HANDLERS = SpringBuildFixtures.copy("spring-view-handlers")
            .write(MAIN + "Pages.java", PAGES).write(MAIN + "Failures.java", PAGE_FAILURES).git(STAGE, EVERYTHING);
        private static final Execution VIEW_HANDLERS = HANDLERS.maven("spring_view_handlers", MODULE_GOAL);
        private static final Execution VIEW_HANDLERS_REPAIRED = HANDLERS.write(TEMPLATES + "room/list.html", ROOM)
            .write(TEMPLATES + "room/failure.html", ROOM).git(STAGE, EVERYTHING)
            .maven("spring_view_handlers_repaired", MODULE_GOAL);
    }
}
