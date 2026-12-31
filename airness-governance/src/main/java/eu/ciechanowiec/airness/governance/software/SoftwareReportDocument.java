package eu.ciechanowiec.airness.governance.software;

import freemarker.core.UndefinedOutputFormat;
import freemarker.template.Configuration;
import freemarker.template.DefaultObjectWrapperBuilder;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Writes a software report as the files of an adocent writing project, which adocent then lints and converts.
 */
@UtilityClass
public final class SoftwareReportDocument {

    /**
     * The document within the writing project.
     */
    public static final String DOCUMENT = "README.adoc";

    private static final String RESOURCES = "/eu/ciechanowiec/airness/software/";
    private static final String VISUALS = ".adocent/resources/visuals/";
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");
    // Names of tools the report mentions, which the dictionaries of adocent don't hold.
    private static final List<String> NAMES = List.of(
        "GNU", "CycloneDX", "Checkov", "Dockerfile", "Gitleaks", "Nuclei", "npm", "Playwright"
    );
    private static final Configuration TEMPLATES = templates();

    /**
     * Writes the report.
     *
     * @param report  what it states
     * @param adocent the version of adocent that checks and converts it
     * @return the content of each file by its path within the writing project
     */
    public static Map<String, String> files(SoftwareReport report, String adocent) {
        Map<String, Object> values = new HashMap<>(new ReportView(report).values());
        values.put("adocentVersion", adocent);
        Map<String, String> files = new LinkedHashMap<>();
        String own = LoneSections.merged(TermLinks.linked(filled("report.ftl", values)));
        files.put(DOCUMENT, squeezed(new AsciiDocText().placed(own, report.licenses().texts())));
        files.put(".adocent/adocent.yaml", filled("adocent.ftl", values));
        files.put(".adocent/vocabulary.txt", String.join("\n", NAMES) + '\n');
        files.put(".adocent/resources/conversion/report.yml", filled("report.yml", values));
        files.put(VISUALS + "cover.svg", filled("cover.svg", values));
        files.put(VISUALS + "key-figures.svg", Figures.numbers(KeyFigures.of(report)));
        files.put(VISUALS + "code.svg", Figures.bars(typed(Objects.requireNonNull(values.get("areas")))));
        List<Bar> licenses = ((LicenseChart) Objects.requireNonNull(values.get("chart"))).bars();
        if (!licenses.isEmpty()) {
            files.put(VISUALS + "licenses.svg", Figures.bars(licenses));
        }
        return Map.copyOf(files);
    }

    private static List<Bar> typed(Object bars) {
        return ((List<?>) bars).stream().map(Bar.class::cast).toList();
    }

    private static String squeezed(String document) {
        return BLANK_LINES.matcher(document).replaceAll("\n\n");
    }

    private static String filled(String template, Map<String, Object> values) {
        StringWriter written = new StringWriter();
        try {
            TEMPLATES.getTemplate(template).process(values, written);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the template " + template, exception);
        } catch (TemplateException exception) {
            throw new IllegalStateException("Could not fill the template " + template, exception);
        }
        return written.toString();
    }

    private static Configuration templates() {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_34);
        configuration.setClassForTemplateLoading(SoftwareReportDocument.class, RESOURCES);
        configuration.setObjectWrapper(new DefaultObjectWrapperBuilder(Configuration.VERSION_2_3_34).build());
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setLocale(Locale.ENGLISH);
        configuration.setTimeZone(TimeZone.getTimeZone("UTC"));
        configuration.setNumberFormat(",##0");
        configuration.setOutputFormat(UndefinedOutputFormat.INSTANCE);
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        return configuration;
    }
}
