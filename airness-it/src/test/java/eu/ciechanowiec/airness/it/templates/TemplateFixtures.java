package eu.ciechanowiec.airness.it.templates;

import eu.ciechanowiec.airness.it.Consumer;
import lombok.experimental.UtilityClass;

/**
 * The Thymeleaf templates whose planted defects the template goals report, each defect at a line the tests name.
 */
@UtilityClass
final class TemplateFixtures {

    private static final String TEMPLATES = "src/main/resources/templates/";

    private static final String FRAGMENTS = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <body>
        <div th:fragment="panel(one, two, three, four, five, six)">
            <span th:text="${one}">One</span>
        </div>
        </body>
        </html>
        """;

    private static final String PAGE = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <body>
        <div th:if="${ready}" th:replace="~{fragments :: panel('1', '2', '3', '4', '5', '6')}"></div>
        <div th:replace="~{fragments :: missing('one')}"></div>
        <img alt="asset" th:src="@{${@assets.path()}}">
        <div th:replace="~{fragments :: panel(${@vocabulary.of(status)}, '2', '3', '4', '5', '6')}"></div>
        <span th:utext="${content}">Content</span>
        <span th:text="__${expression}__">Expression</span>
        <span th:text="${ready} ? words.of('yes') : 'no'">Choice</span>
        </body>
        </html>
        """;

    private static final String SCOPED = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <body>
        <div th:with="ordered=${room.editable()}">
            <section th:fragment="rows"><a th:if="${ordered}">Move up</a></section>
        </div>
        </body>
        </html>
        """;

    private static final String DRAWN = """
        <!DOCTYPE html>
        <html th:replace="~{fragments :: panel(~{:: #body}, '2', '3', '4', '5', '6')}" \
        xmlns:th="http://www.thymeleaf.org">
        <body>
        <div id="body">What the layout is handed</div>
        <div id="toast">What nobody receives</div>
        </body>
        </html>
        """;

    private static final String INLINE = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <head>
        <style>.inline { color: red; }</style>
        <script type="application/json" id="data">{"ready": true}</script>
        <script src="/js/page.js" type="module"></script>
        </head>
        <body>
        <script>window.ready = true;</script>
        <button type="button" onclick="go()">Go</button>
        <button type="button" x-on:click="open = !open" hx-get="/rows" th:text="${label}">Toggle</button>
        </body>
        </html>
        """;

    /**
     * The consumer whose templates hold every planted defect, made once and shared by the report-only and the
     * enforcing builds.
     *
     * @return the consumer
     */
    static Consumer findings() {
        return Findings.CONSUMER;
    }

    private static final class Findings {

        private static final Consumer CONSUMER = Consumer.copy("template-findings")
            .write(TEMPLATES + "fragments.html", FRAGMENTS)
            .write(TEMPLATES + "page.html", PAGE)
            .write(TEMPLATES + "scoped.html", SCOPED)
            .write(TEMPLATES + "drawn.html", DRAWN)
            .write(TEMPLATES + "inline.html", INLINE);
    }
}
