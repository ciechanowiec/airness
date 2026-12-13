#!/usr/bin/env sh

# The scanner reads a fixed public advisory through its real file-feed and database implementations.
# Plugin declaration overrides below are confined to this deliberately noncompliant scanner fixture.
run_plugin_vulnerability_cases() {
    prepare_vulnerability_feed
    prepare_vulnerability_scan
    run_maven plugin_vulnerability maven "${vulnerability_consumer}" \
        install:help shade:help download:help assembly:help build-helper:help failsafe:help \
        airness:plugin-inputs org.owasp:dependency-check-maven:check
    expect_exit plugin_vulnerability 'vulnerabilities: a finding reachable only through a plugin fails the scan' 1
    expect_match plugin_vulnerability 'vulnerabilities: the fixed advisory reaches the failure gate' 'CVE-2021-44228'
    if python3 "${repository}/airness-it/plugin-scan-check.py" \
        "${vulnerability_consumer}/target/dependency-check-report.json"; then
        pass 'vulnerabilities: plugin artifacts and transitive dependencies are scanned'
    else
        fail 'vulnerabilities: plugin artifacts and transitive dependencies are scanned'
    fi
    perl -0pi -e 's{<version>2.14.1</version>}{<version>2.26.1</version>}' \
        "${vulnerability_consumer}/pom.xml"
    run_maven plugin_scan_control maven "${vulnerability_consumer}" \
        install:help shade:help download:help assembly:help build-helper:help failsafe:help \
        airness:plugin-inputs org.owasp:dependency-check-maven:check
    expect_exit plugin_scan_control 'vulnerabilities: a patched plugin override replaces the vulnerable version' 0
    expect_file_no_match "${vulnerability_consumer}/target/dependency-check-report.json" \
        'vulnerabilities: replaced plugin versions leave no stale scan inputs' 'log4j-core-2[.]14[.]1'
    run_dev_container_suppression_cases
    run_compliance_report_cases
}

# An entry for a package of the dev container sits in the document at the repository root, which the scan reads as
# a copy without it: the scan never reads the dev container, so it would otherwise count the entry as unused.
run_dev_container_suppression_cases() {
    dev_container_package="$(python3 - "${repository}/airness-assets/src/main/resources/airness/devcontainer/inventory.json" <<'PY'
import json
import sys

components = json.load(open(sys.argv[1], encoding="utf-8"))["components"]
print(next(component["purl"] for component in components if component.get("purl", "").startswith("pkg:deb/")))
PY
)"
    mkdir -p "${vulnerability_consumer}/.airness"
    cat > "${vulnerability_consumer}/.airness/dependency-check-suppressions.xml" <<XML
<suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
    <suppress>
        <notes>The dev container runs only the build. Added 2026-12-13. Mitigation: The next Airness release.</notes>
        <packageUrl>${dev_container_package}</packageUrl>
        <cve>CVE-2026-99999</cve>
    </suppress>
</suppressions>
XML
    perl -0pi -e 's{<suppressionFiles combine.self="override"/>}{<suppressionFiles combine.self="override"><suppressionFile>\$\{airness.dependency-check.suppressions\}</suppressionFile></suppressionFiles>}' \
        "${vulnerability_consumer}/pom.xml"
    run_maven dev_container_entry maven "${vulnerability_consumer}" \
        install:help shade:help download:help assembly:help build-helper:help failsafe:help \
        airness:plugin-inputs org.owasp:dependency-check-maven:check
    expect_exit dev_container_entry 'vulnerabilities: an entry for a dev container package does not trip the scan' 0
    expect_file_no_match "${vulnerability_consumer}/target/airness/dependency-check-suppressions.xml" \
        'vulnerabilities: the scan reads the root document without the dev container entry' 'CVE-2026-99999'
    rm "${vulnerability_consumer}/.airness/dependency-check-suppressions.xml"
    perl -0pi -e 's{<suppressionFiles combine.self="override"><suppressionFile>[^<]*</suppressionFile></suppressionFiles>}{<suppressionFiles combine.self="override"/>}' \
        "${vulnerability_consumer}/pom.xml"
}

prepare_vulnerability_feed() {
    new_consumer plugin-vulnerability
    vulnerability_consumer="${consumer_directory}"
    mkdir -p "${vulnerability_consumer}/feed"
    cp "${repository}/airness-it/fixtures/nvd/cve-2021-44228.json" "${vulnerability_consumer}/feed/advisory.json"
    python3 - "${vulnerability_consumer}/feed" <<'PY'
import gzip
import sys
from pathlib import Path

feed = Path(sys.argv[1])
data = feed.joinpath("advisory.json").read_bytes()
feed.joinpath("nvdcve-modified.json.gz").write_bytes(gzip.compress(data, mtime=0))
feed.joinpath("cache.properties").write_text(
    "lastModifiedDate=2026-10-09T00:00:00Z\nlastModifiedDate.modified=2026-10-09T00:00:00Z\n",
    encoding="utf-8",
)
PY
}

prepare_vulnerability_scan() {
    vulnerability_plugins="$(cat <<'XML'
    <build>
        <plugins>
            <plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>build-helper-maven-plugin</artifactId>
            </plugin>
            <plugin>
                <groupId>io.github.download-maven-plugin</groupId>
                <artifactId>download-maven-plugin</artifactId>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-install-plugin</artifactId>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.logging.log4j</groupId>
                        <artifactId>log4j-core</artifactId>
                        <version>2.14.1</version>
                    </dependency>
                </dependencies>
            </plugin>
            <plugin>
                <groupId>org.owasp</groupId>
                <artifactId>dependency-check-maven</artifactId>
                <configuration>
                    <dataDirectory>${project.build.directory}/advisory-database</dataDirectory>
                    <nvdDatafeedUrl>file://${maven.multiModuleProjectDirectory}/feed/nvdcve-{0}.json.gz</nvdDatafeedUrl>
                    <nvdValidForHours>24</nvdValidForHours>
                    <!-- The fixed feed contains none of the advisories excused by the harness. -->
                    <suppressionFiles combine.self="override"/>
                    <hostedSuppressionsEnabled>false</hostedSuppressionsEnabled>
                    <knownExploitedEnabled>false</knownExploitedEnabled>
                    <retireJsAnalyzerEnabled>false</retireJsAnalyzerEnabled>
                    <centralAnalyzerEnabled>false</centralAnalyzerEnabled>
                    <formats>
                        <format>JSON</format>
                    </formats>
                </configuration>
            </plugin>
        </plugins>
    </build>
XML
)"
    VULNERABILITY_PLUGINS="${vulnerability_plugins}" perl -0pi -e \
        's{</project>}{"\n".$ENV{VULNERABILITY_PLUGINS}."\n</project>"}e' "${vulnerability_consumer}/pom.xml"
}
