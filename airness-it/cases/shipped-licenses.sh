#!/usr/bin/env sh

# The license obligations of what a product ships, read from real dependencies a real shade packs. The
# preparation invokes the packaging goals alone; only the subsequent enforced goal supplies a verdict.
#
# javax.inject carries no license file, commons-lang3 carries Apache's at META-INF/LICENSE.txt,
# logback-core is offered under EPL-2.0 or LGPL-2.1-only, spotbugs-annotations under LGPL-2.1 alone,
# and language-detector carries its own LICENSE and README.md at the root of its archive.
run_shipped_license_cases() {
    new_consumer shipped-licenses
    shipped_consumer="${consumer_directory}"
    shipped_archive="${shipped_consumer}/target/consumer-9.4.2.jar"
    shipped_notices="${shipped_consumer}/notices.txt"
    shipped_block="$(cat <<'XML'
  <dependencies>
    <dependency>
      <groupId>javax.inject</groupId>
      <artifactId>javax.inject</artifactId>
      <version>1</version>
    </dependency>
    <dependency>
      <groupId>org.apache.commons</groupId>
      <artifactId>commons-lang3</artifactId>
      <version>3.22.0</version>
    </dependency>
    <dependency>
      <groupId>ch.qos.logback</groupId>
      <artifactId>logback-core</artifactId>
      <version>1.5.38</version>
      <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>
    </dependency>
    <dependency>
      <groupId>com.optimaize.languagedetector</groupId>
      <artifactId>language-detector</artifactId>
      <version>0.6</version>
      <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-shade-plugin</artifactId>
        <executions>
          <execution>
            <id>repackage</id>
            <phase>package</phase>
            <goals>
              <goal>shade</goal>
            </goals>
            <configuration>
              <createDependencyReducedPom>false</createDependencyReducedPom>
              <transformers>
                <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
                  <manifestEntries>
                    <Multi-Release>true</Multi-Release>
                  </manifestEntries>
                </transformer>
              </transformers>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
XML
)"
    SHIPPED_BLOCK="${shipped_block}" perl -0pi -e \
        's{</project>}{"\n".$ENV{SHIPPED_BLOCK}."\n</project>"}e' "${shipped_consumer}/pom.xml"

    shade_shipped_consumer shipped_build
    run_maven shipped_accept repository "${shipped_consumer}" airness:artifact-content
    expect_exit shipped_accept 'licenses: a shaded archive with the generated notices is accepted' 0
    unzip -p "${shipped_archive}" META-INF/THIRD-PARTY-NOTICES.txt > "${shipped_notices}" 2>/dev/null || true
    expect_file_match "${shipped_notices}" 'licenses: the notices open by saying what the file is' \
        '^WHAT THIS FILE IS$'
    expect_file_match "${shipped_notices}" 'licenses: the index names a component by its number' \
        '^ +[[][0-9]+[]]  javax[.]inject:javax[.]inject [.]+ 1 +Apache-2[.]0$'
    expect_file_match "${shipped_notices}" 'licenses: a component with no license file of its own has a section' \
        '^[[][0-9]+[]] javax[.]inject:javax[.]inject 1$'
    expect_file_match "${shipped_notices}" 'licenses: the section keeps the full coordinate' \
        '^ +javax[.]inject:javax[.]inject:jar:1$'
    expect_file_match "${shipped_notices}" 'licenses: the Apache text answers for the component without one' \
        '^LICENSE TEXT: Apache-2[.]0$'
    expect_file_match "${shipped_notices}" 'licenses: a dependency license file is attributed to its component' \
        '^  ---- begin META-INF/LICENSE[.]txt ----$'
    expect_file_match "${shipped_notices}" 'licenses: a dual-licensed component records the choice made' \
        '^  License:    EPL-2[.]0, full text under "LICENSE TEXT: EPL-2[.]0"$'
    expect_file_match "${shipped_notices}" 'licenses: a dual-licensed component names the other choice' \
        '^  Also offered under:  LGPL-2[.]1-only$'
    expect_file_match "${shipped_notices}" 'licenses: a weak copyleft component names where its source is' \
        '^  Source:     '
    expect_file_match "${shipped_notices}" 'licenses: the source names the sources artifact' \
        'ch[.]qos[.]logback:logback-core:jar:sources:1[.]5[.]38'
    if jar --list --file "${shipped_archive}" | grep -Eq '^(META-INF/)?(LICENSE|NOTICE|README)([.](txt|md))?$'; then
        fail 'licenses: the inherited shade filter keeps dependency legal and documentation files out' \
            'a dependency LICENSE, NOTICE or README shipped'
    else
        pass 'licenses: the inherited shade filter keeps dependency legal and documentation files out'
    fi
    expect_file_match "${shipped_notices}" 'licenses: the notices title names the product and its version' \
        '^ {2,}[^ ].* 9[.]4[.]2$'
    expect_file_match "${shipped_notices}" 'licenses: the notices name the product license' \
        ' is licensed under LicenseRef-Proprietary, as PRODUCT-LICENSE[.]txt,'
    unzip -p "${shipped_archive}" META-INF/PRODUCT-LICENSE.txt > "${shipped_consumer}/product.txt" 2>/dev/null || true
    expect_file_match "${shipped_consumer}/product.txt" 'licenses: the archive carries the product license' \
        '^[^ ].* is licensed under LicenseRef-Proprietary[.]$'
    expect_file_match "${shipped_consumer}/product.txt" 'licenses: a proprietary product reserves every right' \
        '^All rights reserved[.]$'
    unzip -p "${shipped_archive}" META-INF/MANIFEST.MF > "${shipped_consumer}/manifest.txt" 2>/dev/null || true
    expect_file_match "${shipped_consumer}/manifest.txt" 'licenses: the manifest names the product version' \
        '^Implementation-Version: 9[.]4[.]2'

    perl -0pi -e 's{<createDependencyReducedPom>false</createDependencyReducedPom>}{$&<filters><filter><artifact>*:*</artifact><excludes><exclude>META-INF/*.SF</exclude></excludes></filter></filters>}' \
        "${shipped_consumer}/pom.xml"
    run_maven shipped_merged_filters repository "${shipped_consumer}" airness:build-practices
    expect_exit shipped_merged_filters 'licenses: a project filter merged over the inherited one is refused' 1
    expect_match shipped_merged_filters 'licenses: the refusal names the dropped inherited filter' \
        'Shade configurations that drop the inherited filters'
    expect_match shipped_merged_filters 'licenses: the refusal names the attribute that appends' \
        'combine[.]children="append"'
    perl -0pi -e 's{<filters><filter>}{<filters combine.children="append"><filter>}' "${shipped_consumer}/pom.xml"
    # The fixture writes some tags on one line, which the layout rule of the same goal reports, so the
    # appended filter is judged by the absence of its own finding rather than by the exit code.
    run_maven shipped_appended_filters repository "${shipped_consumer}" airness:build-practices
    expect_no_match shipped_appended_filters 'licenses: a project filter appended to the inherited one is accepted' \
        'Shade configurations that drop the inherited filters'
    perl -0pi -e 's{<filters combine.children="append">.*?</filters>}{}s' "${shipped_consumer}/pom.xml"

    perl -0pi -e 's{<createDependencyReducedPom>false</createDependencyReducedPom>}{$&<filters combine.self="override"></filters>}' \
        "${shipped_consumer}/pom.xml"
    shade_shipped_consumer shipped_unfiltered_build
    run_maven shipped_generic repository "${shipped_consumer}" airness:artifact-content
    expect_exit shipped_generic 'licenses: a dependency license file at a generic path is refused' 1
    expect_match shipped_generic 'licenses: the refusal names the generic-path rule' \
        'Third-party license files at a generic archive path'
    expect_match shipped_generic 'licenses: the refusal names the dependency file' 'META-INF/LICENSE[.]txt'
    perl -0pi -e 's{<filters combine.self="override"></filters>}{}' "${shipped_consumer}/pom.xml"

    lgpl_dependency="$(cat <<'XML'
    <dependency>
      <groupId>com.github.spotbugs</groupId>
      <artifactId>spotbugs-annotations</artifactId>
      <version>4.9.8</version>
      <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>
    </dependency>
  </dependencies>
XML
)"
    LGPL_DEPENDENCY="${lgpl_dependency}" perl -0pi -e 's{\s*</dependencies>}{"\n".$ENV{LGPL_DEPENDENCY}}e' \
        "${shipped_consumer}/pom.xml"
    shade_shipped_consumer shipped_lgpl_build
    run_maven shipped_lgpl repository "${shipped_consumer}" airness:artifact-content
    expect_exit shipped_lgpl 'licenses: an LGPL-only library shaded into the archive is refused' 1
    expect_match shipped_lgpl 'licenses: the refusal names the merged LGPL library' \
        'com[.]github[.]spotbugs:spotbugs-annotations:jar:4[.]9[.]8: its entries are shaded into the archive'
    expect_no_match shipped_lgpl 'licenses: the dual-licensed library ships under its other choice' \
        'logback-core:jar:1[.]5[.]38: its'

    perl -0pi -e 's{<createDependencyReducedPom>false</createDependencyReducedPom>}{$&<relocations><relocation><pattern>edu.umd.cs.findbugs</pattern><shadedPattern>org.sample.shaded.findbugs</shadedPattern></relocation></relocations>}' \
        "${shipped_consumer}/pom.xml"
    shade_shipped_consumer shipped_relocated_build
    run_maven shipped_relocated repository "${shipped_consumer}" airness:artifact-content
    expect_exit shipped_relocated 'licenses: an LGPL-only library relocated into the archive is refused' 1
    expect_match shipped_relocated 'licenses: the refusal names the relocation' \
        'spotbugs-annotations:jar:4[.]9[.]8: the packaging relocates its classes under edu/umd/cs/findbugs/'

    # Without the shade the module is a library, whose archive embeds nothing and so carries no notices.
    perl -0pi -e 's{\s*<build>.*</build>}{}s' "${shipped_consumer}/pom.xml"
    prepare_maven shipped_library_build repository "${shipped_consumer}" --quiet \
        airness:third-party-notices jar:jar -DskipTests
    if jar --list --file "${shipped_archive}" | grep -q '^META-INF/THIRD-PARTY-NOTICES[.]txt$'; then
        fail 'licenses: a library archive carries no notices' 'the notices reached a library archive'
    else
        pass 'licenses: a library archive carries no notices'
    fi
    run_maven shipped_library repository "${shipped_consumer}" airness:artifact-content
    expect_exit shipped_library 'licenses: a library that declares an LGPL dependency ships nothing under LGPL' 0

    run_provenance_cases
}

shade_shipped_consumer() {
    prepare_maven "$1" repository "${shipped_consumer}" --quiet \
        airness:third-party-notices jar:jar shade:shade@repackage -DskipTests
}

run_provenance_cases() {
    mkdir -p "${shipped_consumer}/src/main/resources"
    cp "${repository}/airness-it/fixtures/document-binaries/module.wasm" \
        "${shipped_consumer}/src/main/resources/codec.wasm"
    run_maven provenance_missing repository "${shipped_consumer}" airness:provenance
    expect_exit provenance_missing 'licenses: a committed WebAssembly module without provenance is refused' 1
    expect_match provenance_missing 'licenses: the refusal names the binary' \
        'src/main/resources/codec[.]wasm: no src/main/resources/codec[.]wasm[.]license'
    printf 'SPDX-FileCopyrightText: 2026 Codec Authors\nSPDX-License-Identifier: Apache-2.0\n' \
        > "${shipped_consumer}/src/main/resources/codec.wasm.license"
    run_maven provenance_declared repository "${shipped_consumer}" airness:provenance airness:third-party-notices
    expect_exit provenance_declared 'licenses: a declared WebAssembly module is accepted' 0
    expect_file_match "${shipped_consumer}/target/airness/notices/THIRD-PARTY-NOTICES.txt" \
        'licenses: the declared binary is named in the notices' '^ +src/main/resources/codec[.]wasm$'

    # A file the build downloads lives only in the build directory, so its module declares it under src/main/downloads.
    download_block="$(cat <<'XML'
  <build>
    <plugins>
      <plugin>
        <groupId>io.github.download-maven-plugin</groupId>
        <artifactId>download-maven-plugin</artifactId>
        <executions>
          <execution>
            <id>model</id>
            <phase>generate-resources</phase>
            <goals>
              <goal>wget</goal>
            </goals>
            <configuration>
              <url>https://models.example.invalid/v1/detection.onnx</url>
              <outputDirectory>${project.build.directory}/models</outputDirectory>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
XML
)"
    DOWNLOAD_BLOCK="${download_block}" perl -0pi -e \
        's{</project>}{"\n".$ENV{DOWNLOAD_BLOCK}."\n</project>"}e' "${shipped_consumer}/pom.xml"
    run_maven provenance_download_missing repository "${shipped_consumer}" airness:provenance
    expect_exit provenance_download_missing 'licenses: a downloaded file without provenance is refused' 1
    expect_match provenance_download_missing 'licenses: the refusal names the declaration and the address' \
        'src/main/downloads/detection[.]onnx: no src/main/downloads/detection[.]onnx[.]license with both lines [(]downloaded from https://models[.]example[.]invalid/v1/detection[.]onnx[)]'
    mkdir -p "${shipped_consumer}/src/main/downloads"
    printf 'SPDX-FileCopyrightText: 2026 Model Authors\nSPDX-License-Identifier: Apache-2.0\n' \
        > "${shipped_consumer}/src/main/downloads/detection.onnx.license"
    run_maven provenance_download_declared repository "${shipped_consumer}" \
        airness:provenance airness:third-party-notices
    expect_exit provenance_download_declared 'licenses: a declared download is accepted' 0
    expect_file_match "${shipped_consumer}/target/airness/notices/THIRD-PARTY-NOTICES.txt" \
        'licenses: the declared download is named in the notices by its address' \
        '^ +https://models[.]example[.]invalid/v1/detection[.]onnx$'
}
