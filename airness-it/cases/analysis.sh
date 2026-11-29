#!/usr/bin/env sh

run_analysis_cases() {
    # One fixture carries every planted analyzer defect that no other one can mask: each lives in a file
    # of its own and is read by a different rule. The report-only run asserts every one of them, at its
    # file and line, from the analyzers' own reports, and the enforcing run beside it proves that what the
    # batch reports fails a build. The rule variants this batch replaced (the final and nearby locals, the
    # joined dot, an ordinary Spring component, a named request map) are proven in process by
    # CheckstyleVariantTest; what stays here is that the installed parent selects and wires each rule.
    new_consumer analysis-batch
    analysis_batch="${consumer_directory}"
    write_analysis_batch "${analysis_batch}"

    run_maven analysis_batch analysis "${analysis_batch}" \
        checkstyle:check pmd:check pmd:cpd-check -Dairness.enforce=false
    expect_exit analysis_batch 'report-only: analyzer findings do not stop compatible goals' 0
    expect_match analysis_batch 'analysis: the Checkstyle goal actually executed' \
        'checkstyle:[^:]+:check'
    expect_match analysis_batch 'analysis: the PMD goal actually executed' \
        'pmd:[^:]+:check'
    expect_match analysis_batch 'analysis: report-only still executes CPD after PMD findings' \
        'pmd:[^:]+:cpd-check'
    expect_finding analysis_batch 'checkstyle: the representative finding stays visible at its file' \
        checkstyle 'src/main/java/org/sample/InferredLocal.java:7' 'Write the type'
    expect_no_finding analysis_batch 'checkstyle: the clean control stays free of the representative rule' \
        checkstyle 'src/main/java/org/sample/Example.java' 'Write the type'
    expect_finding analysis_batch 'pmd: the representative rule ID stays visible at its file' \
        pmd 'src/main/java/org/sample/BlankJustification.java:6' '^JustificationNeedsText '
    expect_finding analysis_batch 'cpd: the duplicated pair stays visible' \
        cpd 'src/main/java/org/sample/FirstScorer.java' 'SecondScorer[.]java'
    expect_finding analysis_batch 'analysis: a distant local fails the packaged distance check' \
        checkstyle 'src/main/java/org/sample/Reading.java:9' \
        '^VariableDeclarationUsageDistance .*remembered'
    expect_no_match analysis_batch 'analysis: the distance diagnostic never recommends final' \
        'making that variable final'
    expect_finding analysis_batch 'analysis: a detached chained dot fails packaged Checkstyle' \
        checkstyle 'src/main/java/org/sample/JoinedValues.java:14' '^AirnessDetachedChainDot .*Join this dot'
    expect_finding analysis_batch 'checkstyle: an Airness rule reports on test sources too' \
        checkstyle 'src/test/java/org/sample/RatioTest.java:11' 'floating-point literal suffix in upper case'
    expect_finding analysis_batch 'checkstyle: the plain parent keeps the finality rule for a repository' \
        checkstyle 'src/main/java/org/sample/Catalogue.java:8' '^RequireFinalClass '

    run_maven analysis_batch_enforced analysis "${analysis_batch}" checkstyle:check
    expect_exit analysis_batch_enforced 'checkstyle: the batched packaged findings fail enforcement' 1
    expect_match analysis_batch_enforced 'checkstyle: enforcement names the exact fixture' \
        'InferredLocal[.]java:.*Write the type'
    # Every batched Checkstyle finding is named by the failing run too, so a severity below the failing
    # threshold could not hide behind the one representative finding.
    expect_match analysis_batch_enforced 'checkstyle: enforcement names the distant local' \
        'Reading[.]java:.*VariableDeclarationUsageDistance'
    expect_match analysis_batch_enforced 'checkstyle: enforcement names the detached dot' \
        'JoinedValues[.]java:.*AirnessDetachedChainDot'
    expect_match analysis_batch_enforced 'checkstyle: enforcement names the test-source finding' \
        'RatioTest[.]java:.*floating-point literal suffix in upper case'
    expect_match analysis_batch_enforced 'checkstyle: enforcement names the plain-parent repository' \
        'Catalogue[.]java:.*RequireFinalClass'
    run_analysis_lifecycle
    run_early_analysis_lifecycle
    run_jspecify_annotation_locations
    run_platform_shadowing_cases
    run_modernization_cases
    run_project_metadata_cases
}

write_analysis_batch() {
    cat > "$1/src/main/java/org/sample/InferredLocal.java" <<'JAVA'
package org.sample;

/** Carries the representative packaged-Checkstyle finding. */
final class InferredLocal {

    String value() {
        var value = "inferred";
        return value;
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/BlankJustification.java" <<'JAVA'
package org.sample;

import eu.ciechanowiec.airness.Justification;

/** Carries the representative packaged-PMD finding. */
@Justification(" ")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
final class BlankJustification {

    private BlankJustification() {
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/FirstScorer.java" <<'JAVA'
package org.sample;

import java.util.List;
import java.util.Locale;

/** Carries a block long enough to cross the duplication bound. */
final class FirstScorer {

    private FirstScorer() {
    }

    static int score(List<String> values) {
        int total = 0;
        for (int index = 0; index < values.size(); index++) {
            String entry = values.get(index);
            if (entry.isEmpty()) {
                continue;
            }
            String trimmed = entry.trim().toLowerCase(Locale.ROOT);
            if (trimmed.startsWith("a") || trimmed.startsWith("b")) {
                total = total + trimmed.length() * 2;
            } else if (trimmed.endsWith("z")) {
                total = total - trimmed.length();
            } else {
                total = total + 1;
            }
            if (total > 1000) {
                total = 1000;
            }
        }
        return total;
    }
}
JAVA
    sed 's/FirstScorer/SecondScorer/g' "$1/src/main/java/org/sample/FirstScorer.java" \
        > "$1/src/main/java/org/sample/SecondScorer.java"
    cat > "$1/src/main/java/org/sample/Reading.java" <<'JAVA'
package org.sample;

/**
 * Holds a value across several operations to exercise the distance diagnostic.
 */
final class Reading {

    String before(StringBuilder content) {
        String remembered = content.toString();
        content.append('a');
        content.append('b');
        content.append('c');
        content.append('d');
        return remembered;
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/JoinedValues.java" <<'JAVA'
package org.sample;

import java.util.List;

/**
 * Joins the supplied values into one readable line.
 */
final class JoinedValues {

    String read(List<String> values) {
        return String.join(
            ",", values
        )
        .strip();
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/Catalogue.java" <<'JAVA'
package org.sample;

import org.springframework.stereotype.Repository;

/**
 * A catalogue whose public lookup can be called through a Spring proxy.
 */
@Repository
public class Catalogue {

    /**
     * Reads a normalized catalogue key.
     *
     * @param key the requested key
     * @return the normalized key
     */
    public String lookup(String key) {
        return key.strip();
    }
}
JAVA
    cat > "$1/src/test/java/org/sample/RatioTest.java" <<'JAVA'
package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RatioTest {

    @Test
    void halvesTheValue() {
        assertEquals(0.5f, new Example().value() / 2.0F);
    }
}
JAVA
}

run_jspecify_annotation_locations() {
    new_consumer jspecify-locations
    jspecify_consumer="${consumer_directory}"
    cat > "${jspecify_consumer}/src/main/java/org/sample/Nullness.java" <<'JAVA'
package org.sample;

import org.jspecify.annotations.Nullable;

public final class Nullness {

    private Nullness() {
    }

    public static @Nullable int value() {
        return 1;
    }

    public static String @Nullable [] values() {
        return new String[] {"value"};
    }
}
JAVA
    run_maven jspecify_invalid analysis "${jspecify_consumer}" clean compiler:compile
    expect_exit jspecify_invalid 'nullness: an annotation on a primitive fails compilation' 1
    expect_match jspecify_invalid 'nullness: the new checker names the meaningless annotation' \
        'JSpecifyUnrecognizedAnnotationLocation.*|nullness annotation on a primitive type'
    expect_match jspecify_invalid 'nullness: the compiler locates the invalid return annotation' \
        'Nullness[.]java:.*10'

    run_maven jspecify_report analysis "${jspecify_consumer}" clean compiler:compile -Dairness.enforce=false
    expect_exit jspecify_report 'nullness: report-only compilation preserves its established behavior' 0
    expect_match jspecify_report 'nullness: report-only still reports the new checker' \
        'JSpecifyUnrecognizedAnnotationLocation'

    perl -0pi -e 's/\@Nullable int/int/' "${jspecify_consumer}/src/main/java/org/sample/Nullness.java"
    run_maven jspecify_repaired analysis "${jspecify_consumer}" clean compiler:compile
    expect_exit jspecify_repaired 'nullness: a valid array annotation and repaired primitive compile' 0
    expect_no_match jspecify_repaired 'nullness: the repaired source carries no annotation-location finding' \
        '\[JSpecifyUnrecognizedAnnotationLocation\]'
}

# javac refuses a class in a package a platform module exports, and compiles one into a package the module
# keeps to itself. The JVM then never loads it from the class path, so the copy ships and the platform's own
# class runs in its place: the compiler is the only point at which the shadow can be seen.
run_platform_shadowing_cases() {
    new_consumer platform-shadowing
    shadowing_consumer="${consumer_directory}"
    mkdir -p "${shadowing_consumer}/src/main/java/sun/nio/ch"
    cat > "${shadowing_consumer}/src/main/java/sun/nio/ch/Net.java" <<'JAVA'
package sun.nio.ch;

/**
 * A copy of a class the platform keeps in a package it does not export.
 */
public final class Net {

    private Net() {
    }
}
JAVA
    run_maven platform_shadowing analysis "${shadowing_consumer}" clean compiler:compile
    expect_exit platform_shadowing 'compiler: a class shadowing a platform class fails compilation' 1
    expect_match platform_shadowing 'compiler: the shadowing class is named' \
        'Net[.]java:.*BootclasspathShadowing'
}

run_modernization_cases() {
    new_consumer modernization-compiler
    modernization_compiler="${consumer_directory}"
    cat > "${modernization_compiler}/src/main/java/org/sample/Draw.java" <<'JAVA'
package org.sample;

/** Carries the representative Airness compiler finding. */
final class Draw {

    private Draw() {
    }

    static double next() {
        return Math.random();
    }
}
JAVA
    run_maven modernization_compiler analysis "${modernization_compiler}" compile
    expect_exit modernization_compiler 'error prone: an Airness compiler rule fails the compile' 1
    expect_match modernization_compiler 'error prone: the finding names the Airness rule at its file' \
        'Draw[.]java:.*AirnessJdkApiHasAModernForm'

    run_maven modernization_compiler_report analysis "${modernization_compiler}" compile -Dairness.enforce=false
    expect_exit modernization_compiler_report 'report-only: an Airness compiler finding does not stop the compile' 0
    expect_match modernization_compiler_report 'report-only: the Airness compiler finding stays visible' \
        'Draw[.]java:.*AirnessJdkApiHasAModernForm'

    # The execution-model checks admit no suppression, so a justified one changes nothing.
    rm "${modernization_compiler}/src/main/java/org/sample/Draw.java"
    cat > "${modernization_compiler}/src/main/java/org/sample/Pool.java" <<'JAVA'
package org.sample;

import eu.ciechanowiec.airness.Justification;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Asks for a platform pool behind a justified suppression. */
final class Pool {

    private Pool() {
    }

    @SuppressWarnings("AirnessThreadIsVirtual")
    @Justification("a bounded pool is wanted here")
    static ExecutorService create() {
        return Executors.newFixedThreadPool(2);
    }
}
JAVA
    run_maven execution_model_suppressed analysis "${modernization_compiler}" compile
    expect_exit execution_model_suppressed 'error prone: an execution-model check refuses a justified suppression' 1
    expect_match execution_model_suppressed 'error prone: the platform pool is still reported' \
        'Pool[.]java:.*AirnessThreadIsVirtual'

    new_consumer build-practices
    build_practices="${consumer_directory}"
    # The template states its own url, so the case moves that url below the properties rather than add a second.
    perl -0pi -e 's{\n    (<url>[^<\n]*</url>)}{}; my $url = $1; s{(    </properties>\n)}{$1\n    $url\n}' \
        "${build_practices}/pom.xml"
    run_maven build_practices analysis "${build_practices}" validate
    expect_exit build_practices 'build practices: a pom element out of order fails validation' 1
    expect_match build_practices 'build practices: the finding names both elements' \
        'url is written after properties'

    new_consumer build-practices-clean
    run_maven build_practices_clean analysis "${consumer_directory}" validate
    expect_exit build_practices_clean 'build practices: the template consumer passes validation' 0

    # The layout is held at validate like the other practices: a block written straight after the one above it and a
    # nested element written on its parent's line are both refused, each named at its line.
    new_consumer pom-layout
    pom_layout="${consumer_directory}"
    perl -0pi -e 's{(    </parent>\n)\n}{$1};
        s{    <licenses>\s*<license>\s*<name>([^<]*)</name>\s*</license>\s*</licenses>}
            {    <licenses><license><name>$1</name></license></licenses>}' \
        "${pom_layout}/pom.xml"
    run_maven pom_layout analysis "${pom_layout}" validate
    expect_exit pom_layout 'pom layout: a pom laid out otherwise fails validation' 1
    expect_match pom_layout 'pom layout: the missing blank line is named' \
        'pom[.]xml:[0-9]+: no blank line between <parent> and <groupId>'
    expect_match pom_layout 'pom layout: the element on its parent line is named' \
        'pom[.]xml:[0-9]+: <license> follows other markup on its line'
}
