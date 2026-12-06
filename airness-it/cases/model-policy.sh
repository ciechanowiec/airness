#!/usr/bin/env sh

run_model_policy_cases() {
    new_consumer model-policy
    model_consumer="${consumer_directory}"
    cp "${model_consumer}/pom.xml" "${scratch}/model-original.xml"
    run_maven model_cli_skip maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_cli_skip 'model: a command-line test skip remains available' 0
    # A property a bound goal reads in place of an unconfigured parameter is refused like the skip flags,
    # since Maven fills the parameter from it without the plugin ever being declared.
    for model_property in skipTests test maven.test.failure.ignore checkstyle.maxAllowedViolations; do
        cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
        MODEL_PROPERTY="${model_property}" perl -0pi -e \
            's{<properties>}{"<properties><".$ENV{MODEL_PROPERTY}.">true</".$ENV{MODEL_PROPERTY}.">"}e' \
            "${model_consumer}/pom.xml"
        run_maven "model_${model_property}" maven "${model_consumer}" airness:project-settings -DskipTests
        expect_exit "model_${model_property}" "model: committed ${model_property} cannot bypass preflight" 1
        expect_match "model_${model_property}" "model: committed ${model_property} is identified" \
            "Remove child property ${model_property}"
    done
    # A project profile of the format id, active by default, would switch the tree comparisons off on every build
    # without anyone asking for formatting, so the id is the harness's alone.
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_profile='<profiles><profile><id>format</id><activation>'
    model_profile="${model_profile}<activeByDefault>true</activeByDefault></activation></profile></profiles>"
    MODEL_PROFILE="${model_profile}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_PROFILE}."</project>"}e' "${model_consumer}/pom.xml"
    run_maven model_format_profile maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_format_profile 'model: a project profile cannot reuse the format id' 1
    expect_match model_format_profile 'model: the reused profile id is identified' 'Remove child profile format'
    # The reactive stack is refused where the project declares it, in a profile nobody activates too, and
    # report-only mode does not soften a preflight refusal.
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_reactive='<profiles><profile><id>reactive</id><dependencies><dependency>'
    model_reactive="${model_reactive}<groupId>org.springframework.boot</groupId>"
    model_reactive="${model_reactive}<artifactId>spring-boot-starter-webflux</artifactId><version>4.2.0</version>"
    model_reactive="${model_reactive}</dependency></dependencies></profile></profiles>"
    MODEL_REACTIVE="${model_reactive}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_REACTIVE}."</project>"}e' "${model_consumer}/pom.xml"
    run_maven model_reactive maven "${model_consumer}" airness:project-settings -DskipTests -Dairness.enforce=false
    expect_exit model_reactive 'model: a declared reactive starter is refused even in report-only mode' 1
    expect_match model_reactive 'model: the refusal names the starter and its replacement' \
        'Remove org[.]springframework[.]boot:spring-boot-starter-webflux; Airness runs work on virtual threads'
    # AssertJ is the project's to declare and the harness's to version: declared bare it passes, and its
    # version is the harness's, while a version the project writes is refused.
    model_assertj='<dependencies><dependency><groupId>org.assertj</groupId><artifactId>assertj-core</artifactId>'
    model_assertj="${model_assertj}<scope>test</scope></dependency>"
    # A JUnit Platform artifact declared bare takes the version of the JUnit release the harness pins.
    model_assertj="${model_assertj}<dependency><groupId>org.junit.platform</groupId>"
    model_assertj="${model_assertj}<artifactId>junit-platform-launcher</artifactId><scope>test</scope></dependency>"
    model_assertj="${model_assertj}</dependencies>"
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    MODEL_ASSERTJ="${model_assertj}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_ASSERTJ}."</project>"}e' "${model_consumer}/pom.xml"
    # Without the test skip, which would skip the dependency listing too and leave only the required checks.
    run_maven model_assertj_bare maven "${model_consumer}" airness:project-settings dependency:list
    expect_exit model_assertj_bare 'model: AssertJ and a JUnit Platform artifact declared without a version pass' 0
    model_assertj_version="$(sed -n 's:.*<assertj[.]version>\(.*\)</assertj[.]version>.*:\1:p' \
        "${repository}/pom.xml")"
    model_junit_version="$(sed -n 's:.*<junit[.]version>\(.*\)</junit[.]version>.*:\1:p' "${repository}/pom.xml")"
    expect_match model_assertj_bare 'model: a bare AssertJ resolves at the harness version' \
        "org[.]assertj:assertj-core:jar:${model_assertj_version}:test"
    expect_match model_assertj_bare 'model: a bare JUnit Platform artifact resolves at the pinned JUnit release' \
        "org[.]junit[.]platform:junit-platform-launcher:jar:${model_junit_version}:test"
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    # The first scope follows AssertJ, so only AssertJ is given a version.
    model_assertj="$(printf '%s' "${model_assertj}" \
        | sed 's:</artifactId><scope>test:</artifactId><version>3.26.0</version><scope>test:')"
    MODEL_ASSERTJ="${model_assertj}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_ASSERTJ}."</project>"}e' "${model_consumer}/pom.xml"
    run_maven model_assertj_version maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_assertj_version 'model: a project cannot choose its own AssertJ version' 1
    expect_match model_assertj_version 'model: the AssertJ version is identified' \
        'Remove child <version> from org[.]assertj:assertj-core; Airness owns this version'
    # A version that pins an artifact reads a property the project declares itself: a literal is refused, and so
    # is a property only the harness's own poms declare, while one the project declares is accepted.
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_versioned_dependency "${model_consumer}/pom.xml" 1.14.0
    run_maven model_literal_version maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_literal_version 'model: a literal dependency version is refused' 1
    expect_match model_literal_version 'model: the literal version is named with the property to declare' \
        '<version>1[.]14[.]0</version> of org[.]apache[.]commons:commons-text with [$][{]commons-text[.]version[}]'
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_versioned_dependency "${model_consumer}/pom.xml" '' airness.plugin.lang3.version
    run_maven model_borrowed_version maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_borrowed_version 'model: a version property only the harness declares is refused' 1
    expect_match model_borrowed_version 'model: the borrowed property is named as the harness'"'"'s' \
        'Airness owns [$][{]airness[.]plugin[.]lang3[.]version[}]'
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_versioned_dependency "${model_consumer}/pom.xml" '' commons-text.version
    declare_property "${model_consumer}/pom.xml" commons-text.version 1.14.0
    run_maven model_declared_version maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_declared_version 'model: a version property the project declares is accepted' 0
    # The Git configuration the tests read is the harness's, so a consumer that names its own is refused.
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_environment='<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId>'
    model_environment="${model_environment}<artifactId>maven-surefire-plugin</artifactId><configuration>"
    model_environment="${model_environment}<environmentVariables><GIT_CONFIG_GLOBAL>/elsewhere</GIT_CONFIG_GLOBAL>"
    model_environment="${model_environment}</environmentVariables></configuration></plugin></plugins></build>"
    MODEL_ENVIRONMENT="${model_environment}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_ENVIRONMENT}."</project>"}e' "${model_consumer}/pom.xml"
    run_maven model_git_environment maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_git_environment 'model: a consumer cannot name its own test Git configuration' 1
    expect_match model_git_environment 'model: the renamed Git configuration is identified' \
        'maven-surefire-plugin configuration GIT_CONFIG_GLOBAL'
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    model_execution='<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId>'
    model_execution="${model_execution}<artifactId>maven-surefire-plugin</artifactId><executions><execution>"
    model_execution="${model_execution}<id>default-test</id><phase>none</phase>"
    model_execution="${model_execution}</execution></executions></plugin></plugins></build>"
    MODEL_EXECUTION="${model_execution}" perl -0pi -e \
        's{</project>}{$ENV{MODEL_EXECUTION}."</project>"}e' "${model_consumer}/pom.xml"
    # The same run names the generic parent, which a module holding Java may not inherit on its own: both
    # model problems are reported together, so the refusal is proved without a run of its own.
    perl -0pi -e 's{<artifactId>airness-parent-java</artifactId>}{<artifactId>airness-parent</artifactId>}' \
        "${model_consumer}/pom.xml"
    run_maven model_test_phase maven "${model_consumer}" airness:project-settings
    expect_exit model_test_phase 'model: the default test execution cannot be unbound' 1
    expect_match model_test_phase 'model: the changed test phase is identified' 'default-test.*phase'
    expect_match model_test_phase 'model: Java under the generic parent is refused with the Java parent named' \
        'has Java sources but does not inherit eu[.]ciechanowiec:airness-parent-java'
    run_parent_model_cases
}

run_parent_model_cases() {
    cp "${scratch}/model-original.xml" "${model_consumer}/pom.xml"
    mkdir -p "${scratch}/company-parent"
    cp "${scratch}/model-original.xml" "${scratch}/company-parent/pom.xml"
    perl -0pi -e 's{<artifactId>consumer</artifactId>}{<artifactId>company-parent</artifactId>};
        s{<version>9.4.2</version>}{<version>9.4.2</version><packaging>pom</packaging>}' \
        "${scratch}/company-parent/pom.xml"
    perl -0pi -e 's{<parent>.*?</parent>}{<parent><groupId>org.sample</groupId>
        <artifactId>company-parent</artifactId><version>9.4.2</version>
        <relativePath>../company-parent/pom.xml</relativePath></parent>}s' "${model_consumer}/pom.xml"
    run_maven model_valid_parent maven "${model_consumer}" airness:project-settings
    expect_exit model_valid_parent 'model: an ordinary parent outside the reactor remains valid' 0
    # A version property the project's own parent declares counts as the project's, outside the reactor too.
    cp "${scratch}/company-parent/pom.xml" "${scratch}/company-original.xml"
    cp "${model_consumer}/pom.xml" "${scratch}/child-original.xml"
    model_versioned_dependency "${scratch}/company-parent/pom.xml" '' commons-text.version
    perl -0pi -e 's{(<dependencies>.*</dependencies>)}{<dependencyManagement>$1</dependencyManagement>}s' \
        "${scratch}/company-parent/pom.xml"
    declare_property "${scratch}/company-parent/pom.xml" commons-text.version 1.14.0
    model_versioned_dependency "${model_consumer}/pom.xml" '' commons-text.version
    run_maven model_parent_version maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_parent_version 'model: a version property the project'"'"'s own parent declares is accepted' 0
    cp "${scratch}/company-original.xml" "${scratch}/company-parent/pom.xml"
    cp "${scratch}/child-original.xml" "${model_consumer}/pom.xml"
    cp "${scratch}/company-parent/pom.xml" "${scratch}/parent-original.xml"
    for model_property in airness.enforce skipTests airness.version; do
        cp "${scratch}/parent-original.xml" "${scratch}/company-parent/pom.xml"
        MODEL_PROPERTY="${model_property}" MODEL_VERSION="${harness_version}" perl -0pi -e \
            's{<properties>}{"<properties><".$ENV{MODEL_PROPERTY}.">".
                ($ENV{MODEL_PROPERTY} eq "airness.version" ? $ENV{MODEL_VERSION} :
                    $ENV{MODEL_PROPERTY} eq "skipTests" ? "true" : "false").
                "</".$ENV{MODEL_PROPERTY}.">"}e' \
            "${scratch}/company-parent/pom.xml"
        run_maven "parent_${model_property}" maven "${model_consumer}" airness:project-settings -DskipTests
        expect_exit "parent_${model_property}" "model: inherited ${model_property} is refused outside the reactor" 1
        expect_match "parent_${model_property}" "model: the offending parent POM is identified" \
            'company-parent/pom[.]xml'
    done
    run_installed_parent_model_cases
}

# Adds a dependency on commons-text to a pom, versioned by the literal given or, when a third argument names a
# property, by a reference to that property.
model_versioned_dependency() {
    MODEL_LITERAL="$2" MODEL_VERSION_PROPERTY="${3:-}" perl -0pi -e '
        my $version = $ENV{MODEL_VERSION_PROPERTY} eq "" ? $ENV{MODEL_LITERAL} : "\${$ENV{MODEL_VERSION_PROPERTY}}";
        s{</project>}{<dependencies><dependency><groupId>org.apache.commons</groupId>
            <artifactId>commons-text</artifactId><version>$version</version></dependency></dependencies>
</project>} or die "no project end\n";
    ' "$1"
}

run_installed_parent_model_cases() {
    cp "${scratch}/parent-original.xml" "${scratch}/company-parent/pom.xml"
    perl -0pi -e 's{<artifactId>company-parent</artifactId>}{<artifactId>airness-model-policy-parent</artifactId>}' \
        "${scratch}/company-parent/pom.xml"
    prepare_maven model_install_parent setup "${repository}" --non-recursive install:install-file \
        "-Dfile=${scratch}/company-parent/pom.xml" "-DpomFile=${scratch}/company-parent/pom.xml"
    perl -0pi -e 's{<artifactId>company-parent</artifactId>}{<artifactId>airness-model-policy-parent</artifactId>};
        s{<relativePath>.*?</relativePath>}{<relativePath/>}' "${model_consumer}/pom.xml"
    run_maven model_installed_parent maven "${model_consumer}" airness:project-settings
    expect_exit model_installed_parent 'model: an ordinary repository-resolved parent remains valid' 0
    perl -0pi -e 's{<properties>}{<properties><airness.enforce>false</airness.enforce>}' \
        "${scratch}/company-parent/pom.xml"
    prepare_maven model_install_bad_parent setup "${repository}" --non-recursive install:install-file \
        "-Dfile=${scratch}/company-parent/pom.xml" "-DpomFile=${scratch}/company-parent/pom.xml"
    run_maven model_installed_override maven "${model_consumer}" airness:project-settings -DskipTests
    expect_exit model_installed_override 'model: a repository-resolved parent cannot override the harness' 1
    expect_match model_installed_override 'model: the cached parent POM is named' 'airness-model-policy-parent.*[.]pom'
}
