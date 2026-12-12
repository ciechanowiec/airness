#!/usr/bin/env sh

run_qodana_profile() {
    create_qodana_fixture
    add_early_qodana_sources "${qodana_consumer}"
    run_maven qodana_profile containers "${qodana_consumer}" airness:qodana
    qodana_log="$(execution_log qodana_profile)"
    expect_exit qodana_profile 'qodana: the intended negative control fails enforcement' 1
    qodana_sarif="${qodana_consumer}/target/qodana/qodana.sarif.json"
    if [ ! -f "${qodana_sarif}" ]; then
        fail 'qodana: the run left no report to read'
        excerpt_log "${qodana_log}" >&2
    else
        verify_early_qodana_findings "${qodana_sarif}"
        for dropped in InnerClassOnInterface ClassWithTooManyDependencies Singleton MagicNumber SwitchStatement; do
            reported="$(grep -c "\"ruleId\": \"${dropped}\"" "${qodana_sarif}" || true)"
            if [ "${reported}" -eq 0 ]; then
                pass "qodana: ${dropped} reports nothing on the fixture"
            else
                fail "qodana: ${dropped} reported ${reported} finding(s)"
            fi
        done
        expect_file_match "${qodana_sarif}" \
            'qodana: a switch without a default is still reported' \
            '"ruleId": "SwitchStatementsWithoutDefault"'
        # The same reports read through the findings table, which places each one at its file and line.
        expect_finding qodana_profile 'qodana: the switch without a default is placed at its statement' \
            qodana 'src/main/java/org/sample/IncompleteDispatch.java:26' '^SwitchStatementsWithoutDefault '
        expect_finding qodana_profile 'qodana: the over-coupled class is placed at its declaration' \
            qodana 'src/main/java/org/sample/CommandRouter.java:9' '^ClassCoupling .*overly coupled'
        if grep -q "'CommandRouter' is overly coupled" "${qodana_sarif}"; then
            pass 'qodana: ClassCoupling still reports an over-coupled class'
        else
            fail 'qodana: ClassCoupling stopped reporting the over-coupled class'
            excerpt_log "${qodana_log}" >&2
        fi
        for spared in CommandRunner JdkHeavy; do
            if grep -q "'${spared}' is overly coupled" "${qodana_sarif}"; then
                fail "qodana: ClassCoupling reported ${spared}"
            else
                pass "qodana: ClassCoupling leaves ${spared} alone"
            fi
        done
        if grep -q "'Consignment' has too many fields" "${qodana_sarif}"; then
            pass 'qodana: FieldCount still reports a class carrying too much state of its own'
        else
            fail 'qodana: FieldCount stopped reporting a class carrying too much state of its own'
            excerpt_log "${qodana_log}" >&2
        fi
        if grep -q "'Soundings' has too many fields" "${qodana_sarif}"; then
            fail 'qodana: FieldCount counted the constants a class holds as state of its own'
        else
            pass 'qodana: FieldCount leaves the bounds and tables a class holds as constants alone'
        fi
        if grep -q "Class 'Tool' has only 'static' members" "${qodana_sarif}"; then
            pass 'qodana: a static-only class with a main is still reported'
        else
            fail 'qodana: the utility-class exemption reached a project without the annotation'
        fi
        for named in bar 'then'; do
            if grep -q "Questionable name '${named}'" "${qodana_sarif}"; then
                fail "qodana: QuestionableName refused the domain word ${named}"
            else
                pass "qodana: QuestionableName leaves the domain word ${named} alone"
            fi
        done
        if grep -q "Package 'org.sample.failure' contains only exception classes" "${qodana_sarif}"; then
            pass 'qodana: ExceptionPackage still reports a production package of exceptions alone'
        else
            fail 'qodana: ExceptionPackage stopped reporting a production package of exceptions alone'
        fi
        if grep -q "Package 'org.sample.probe' contains only exception classes" "${qodana_sarif}"; then
            fail 'qodana: ExceptionPackage read a test package holding only tests as a package of exceptions'
        else
            pass 'qodana: ExceptionPackage leaves a test package holding only tests alone'
        fi
        if grep -q "Questionable name 'foo'" "${qodana_sarif}"; then
            pass 'qodana: QuestionableName still reports a placeholder'
        else
            fail 'qodana: QuestionableName stopped reporting a placeholder'
        fi
    fi
}

run_container_cases() {
    if ! docker info >/dev/null 2>&1; then
        fail 'containers: Docker did not answer, so boundary evidence cannot run'
        return
    fi
    run_extended_consumer
    run_secret_scanner_control
    run_broken_secret_scan
    run_qodana_profile
    run_linked_worktree_checks
    run_image_cases
    run_module_image_cases
}

# The image gate against a real daemon and a real application: a node server whose image migrates the empty database
# it is given and then serves. Its own wrapper migrates the database before every other gate, as a governed project's
# does, so only the image gate's empty services can tell an image that migrates at startup from one that does not.
# The rule variants are proven by the Vitest suite of airness-node; this proves the gate is bound in the installed
# parent, builds with the daemon, starts the wrapper's services empty and reaches them from the container on the
# run's network, and leaves no image behind.
# The image of a Java module that holds no node project: no image gate builds it, so the compliance report lists it
# itself, once the module is packaged, by the same pinned scanner, and judges it beside the module's dependencies.
# Report-only mode lets the run finish whatever the scanners say of the fixture's Dockerfile.
run_module_image_cases() {
    new_consumer module-image
    cat > "${consumer_directory}/Dockerfile" <<'DOCKERFILE'
# The archive is built on the host by Maven and only copied here.
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
WORKDIR /application
COPY target/consumer-9.4.2.jar consumer.jar
USER 10001:10001
ENTRYPOINT ["java", "-cp", "consumer.jar", "org.sample.Example"]
DOCKERFILE
    git -C "${consumer_directory}" add Dockerfile
    git -C "${consumer_directory}" commit --quiet --message 'test(it): ship the consumer in an image' \
        --message 'The image is the one a Java module ships without a node project.'
    run_maven module_image containers "${consumer_directory}" -Pextended -Dairness.enforce=false \
        airness:compliance-report
    expect_exit module_image 'module image: the compliance report lists the image of a Java module' 0
    expect_file_match "${consumer_directory}/target/airness-images/image-Dockerfile.json" \
        'module image: the system packages of the image are listed by the pinned scanner' \
        '"purl" ?: ?"pkg:apk/alpine/'
    module_report="$(find "${consumer_directory}/target" -name 'oss-compliance-report-*.html' 2>/dev/null | head -n 1)"
    expect_file_match "${module_report:-${consumer_directory}/target/compliance/oss-compliance-report.html}" \
        'module image: the report names the image beside the dependencies' 'Dockerfile, on Alpine'
    expect_no_match module_image 'module image: the report is final rather than a draft' 'Container image not scanned'
    expect_no_gate_images 'module image: listing the image leaves no image it tagged'
}

prepare_image_fixture() {
    image_fixture="${scratch}/node-image"
    mkdir -p "${image_fixture}"
    cp -R "${repository}/airness-it/fixtures/node-image/." "${image_fixture}/"
    version_fixture "${image_fixture}/package.json"
    install_airness_node "${image_fixture}"
    cat > "${image_fixture}/pom.xml" <<POM
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>eu.ciechanowiec</groupId>
        <artifactId>airness-parent-node</artifactId>
        <version>${harness_version}</version>
    </parent>

    <groupId>org.sample</groupId>
    <artifactId>image-contract</artifactId>
    <version>1.0.0</version>
    <packaging>pom</packaging>

    <properties>
        <airness.package.root>org.sample</airness.package.root>
    </properties>
</project>
POM
    own_metadata "${image_fixture}/pom.xml" image-contract
    git -C "${image_fixture}" init --quiet --initial-branch=main
    git -C "${image_fixture}" config user.name Fixture
    git -C "${image_fixture}" config user.email fixture@example.invalid
    # The managed ignore files keep the installed dependencies and the registry's .npmrc out of the commit and the
    # build context, as in a governed project.
    prepare_maven image-assets containers "${image_fixture}" --quiet airness:assets-sync
    commit_image_fixture 'an image that migrates at startup'
}

commit_image_fixture() {
    git -C "${image_fixture}" add --all
    git -C "${image_fixture}" commit --quiet --message "test(image): record $1" \
        --message 'The real application proves the image gate against the installed harness and a real daemon.'
}

# Replaces one line of the fixture's Dockerfile, each written with \n, and stops the suite when the line is gone.
edit_image_dockerfile() {
    python3 - "${image_fixture}/Dockerfile" "$1" "$2" <<'PY_EDIT'
import sys
from pathlib import Path
dockerfile = Path(sys.argv[1])
line, replacement = (argument.replace('\\n', '\n') for argument in sys.argv[2:4])
source = dockerfile.read_text()
if line not in source:
    sys.exit(f'the fixture Dockerfile no longer holds {line!r}')
dockerfile.write_text(source.replace(line, replacement))
PY_EDIT
}

# Commits the Dockerfile the fixture started with, so the next case begins from the image that passes.
restore_image_dockerfile() {
    first_image_commit="$(git -C "${image_fixture}" rev-list --max-parents=0 HEAD)"
    git -C "${image_fixture}" checkout --quiet "${first_image_commit}" -- Dockerfile
    commit_image_fixture "$1"
}

# The images the gate tags are its own, so none may remain once a run of it is over, whatever its verdict. The lane
# running the node domain beside this one builds images under the same prefix with tags of their own, and each
# of those goes once its gate ends, so an image seen here fails only while it is still present ten minutes on.
expect_no_gate_images() {
    left="$(gate_images)"
    gate_wait=0
    while [ -n "${left}" ] && [ "${gate_wait}" -lt 600 ]; do
        sleep 10
        gate_wait=$((gate_wait + 10))
        left="$(still_present "${left}")"
    done
    if [ -z "${left}" ]; then
        pass "$1"
    else
        fail "$1" "images left behind: ${left}"
    fi
}

gate_images() {
    docker images --quiet --filter 'reference=airness-image-*' 2>/dev/null
}

# The images of the given list that are still present.
still_present() {
    present="$(gate_images)"
    printf '%s\n' "$1" | while read -r image; do
        if printf '%s\n' "${present}" | grep -qx "${image}"; then
            printf '%s\n' "${image}"
        fi
    done
}

run_image_cases() {
    prepare_image_fixture
    run_maven image_boots containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_boots 'image: an image that migrates the empty database it is given passes' 0
    expect_match image_boots 'image: the gate builds and boots the image' 'Node gate image in [.] passed'
    # A gate that passes leaves its output in its own log rather than replaying it into the build's.
    image_log="$(find "${image_fixture}/target/airness/node-logs" -name gate-image.log 2>/dev/null | head -n 1)"
    expect_file_match "${image_log:-${image_fixture}/target/airness/node-logs/gate-image.log}" \
        'image: the wrapper starts the services empty, with no preparation run' \
        'answer empty, as the image gate asks, with no preparation run'
    expect_no_gate_images 'image: the gate removes the image it built once the image passes'
    image_evidence="$(find "${image_fixture}/target/airness/node" -name 'image-Dockerfile.json' 2>/dev/null | head -n 1)"
    expect_file_match "${image_evidence:-${image_fixture}/target/airness/node/image-Dockerfile.json}" \
        'image: the gate lists the system packages of the image it built, by the pinned scanner' \
        '"purl": ?"pkg:apk/alpine/'

    # The fixture's base is a release of node:26 whose Alpine packages have fixes a newer release ships, so the report
    # names the FROM line that takes it. The verdict reads OSV and Docker Hub as they are today, so only its shape is
    # asserted, and report-only mode lets the run finish with the finding it names.
    run_maven image_report containers "${image_fixture}" -Pextended -Dairness.enforce=false \
        airness:node-gate@node-gate-image airness:compliance-report
    expect_exit image_report 'image: the compliance report judges what the built image holds' 0
    expect_match image_report 'image: a fixed base package names the newer release of the base as the repair' \
        'replace FROM node:26[.]8[.]2-alpine@sha256:ef24c5053d50fdc3e4e56eb4e7ddb7861874ab0fdc797046ba897581deb8e868 with FROM node:26[.][0-9.]+-alpine@sha256:[0-9a-f]{64}'
    expect_match image_report 'image: the repair refuses an upgrade inside the Dockerfile' \
        'Upgrading packages inside the Dockerfile is refused'
    expect_no_gate_images 'image: listing the base and its releases leaves no image the gate tagged'

    printf 'RUN apk upgrade --no-cache\n' >> "${image_fixture}/Dockerfile"
    run_maven image_upgrade containers "${image_fixture}" airness:dockerfile-upgrades
    expect_exit image_upgrade 'image: a Dockerfile that upgrades what its base holds fails' 1
    expect_match image_upgrade 'image: the refusal names the command at its line' "Dockerfile:[0-9]+ runs \`apk upgrade --no-cache\`"
    expect_match image_upgrade 'image: the refusal names the newer base as the repair' \
        'move FROM to a newer release of the base image'
    git -C "${image_fixture}" checkout --quiet -- Dockerfile

    # An image that names no user inherits root from its base, which every pinned Node.js base runs as.
    edit_image_dockerfile 'USER 1000:1000\n' ''
    commit_image_fixture 'an image that runs as root'
    run_maven image_root containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_root 'image: an image that runs as root fails' 1
    expect_match image_root 'image: the gate says the image runs as root' \
        'Dockerfile: the image runs as root, because neither its final stage nor its base image sets USER'
    expect_no_gate_images 'image: the gate removes the image that runs as root'
    restore_image_dockerfile 'an image that runs as its unprivileged user again'

    # The node user owns its home directory, so the write below succeeds in any container but one whose root
    # filesystem is read-only. Declaring the directory a volume, which keeps its owner, is the repair.
    edit_image_dockerfile 'CMD ["node", "src/server.ts"]\n' \
        'CMD ["sh", "-c", "touch /home/node/started && exec node src/server.ts"]\n'
    commit_image_fixture 'an image that writes to its home directory'
    run_maven image_readonly containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_readonly 'image: an image that writes to its read-only root filesystem fails' 1
    expect_match image_readonly 'image: the failure names a volume as the repair' \
        'declare each other path the application writes with VOLUME'
    edit_image_dockerfile 'USER 1000:1000\n' 'VOLUME /home/node\nUSER 1000:1000\n'
    commit_image_fixture 'an image that writes to the volume it declares'
    run_maven image_volume containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_volume 'image: an image that writes only to the volume it declares passes' 0
    expect_no_gate_images 'image: the gate removes the image whose volume it wrote'
    restore_image_dockerfile 'an image that writes nothing again'

    # Without Cache-Control a CDN in front of the image applies its own default lifetime, so the gate fails the image
    # whose answers declare none, wherever it answers.
    python3 - "${image_fixture}/src/server.ts" <<'PY_UNCACHED'
import sys
from pathlib import Path
server = Path(sys.argv[1])
source = server.read_text()
declared = "{ 'content-type': 'text/plain', 'cache-control': 'no-store' }"
if declared not in source:
    sys.exit(f'the fixture server no longer answers with {declared!r}')
server.write_text(source.replace(declared, "{ 'content-type': 'text/plain' }"))
PY_UNCACHED
    commit_image_fixture 'an image whose answer declares no caching'
    run_maven image_uncached containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_uncached 'image: an image whose answer declares no caching fails' 1
    expect_match image_uncached 'image: the gate names the path whose answer declares no caching' \
        'GET /: cache-control must be declared'
    expect_no_gate_images 'image: the gate removes the image whose answer declares no caching'
    git -C "${image_fixture}" checkout --quiet HEAD~1 -- src/server.ts
    commit_image_fixture 'an image whose answers declare their caching again'

    python3 - "${image_fixture}/src/server.ts" <<'PY_UNMIGRATED'
import sys
from pathlib import Path
server = Path(sys.argv[1])
source = server.read_text()
for line in ("import { migrate } from './migrate.ts'\n", 'await migrate(databaseUrl)\n'):
    if line not in source:
        sys.exit(f'the fixture server no longer holds {line!r}')
    source = source.replace(line, '')
server.write_text(source)
PY_UNMIGRATED
    commit_image_fixture 'an image that never migrates'
    run_maven image_unmigrated containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_unmigrated 'image: an image that leaves an empty database without its schema fails' 1
    expect_match image_unmigrated 'image: the gate names the path that answered 500' 'GET / answered 500'
    expect_match image_unmigrated "image: the failure shows the container's log" 'relation "greeting" does not exist'
    expect_no_gate_images 'image: the gate removes the image it built once the image fails'

    git -C "${image_fixture}" checkout --quiet HEAD~1 -- src/server.ts
    python3 - "${image_fixture}/Dockerfile" <<'PY_PUBLIC'
import sys
from pathlib import Path
dockerfile = Path(sys.argv[1])
source = dockerfile.read_text()
if 'COPY src ./src\n' not in source:
    sys.exit('the fixture Dockerfile no longer copies src')
dockerfile.write_text(source.replace('COPY src ./src\n', 'COPY src ./src\nCOPY public ./public\n'))
PY_PUBLIC
    commit_image_fixture 'a Dockerfile that copies a directory the build never made'
    run_maven image_unbuilt containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_unbuilt 'image: a Dockerfile that cannot build fails' 1
    expect_match image_unbuilt 'image: the gate says the image does not build' \
        'Dockerfile: the image does not build from the node project.s directory'

    git -C "${image_fixture}" rm --quiet Dockerfile
    commit_image_fixture 'a project without a Dockerfile'
    run_maven image_absent containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_absent 'image: a node project without a Dockerfile completes the gate' 0
    expect_match image_absent 'image: the gate does not apply without a Dockerfile' \
        'Node gate image in [.] not applicable'

    # A member of a pnpm workspace installs by the lockfile and workspace file at the project's root, so its image
    # builds with the node project's directory as the context and names its own files from there.
    mkdir -p "${image_fixture}/web"
    printf '{\n  "name": "fixture-web",\n  "private": true,\n  "license": "LicenseRef-Proprietary",\n  "type": "module"\n}\n' > "${image_fixture}/web/package.json"
    cat > "${image_fixture}/web/Dockerfile" <<'DOCKERFILE'
FROM node:26.8.2-alpine@sha256:ef24c5053d50fdc3e4e56eb4e7ddb7861874ab0fdc797046ba897581deb8e868
WORKDIR /app
COPY pnpm-workspace.yaml ./
COPY web/package.json ./web/
USER 1000:1000
CMD ["node", "--version"]
DOCKERFILE
    printf '\npackages:\n  - web\n' >> "${image_fixture}/pnpm-workspace.yaml"
    commit_image_fixture 'a workspace member whose image reads the workspace file'
    run_maven image_member containers "${image_fixture}" -Pextended airness:node-gate@node-gate-image
    expect_exit image_member "image: a workspace member's image builds from the node project's directory" 0
    member_log="$(find "${image_fixture}/target/airness/node-logs" -name gate-image.log 2>/dev/null | head -n 1)"
    expect_file_match "${member_log:-${image_fixture}/target/airness/node-logs/gate-image.log}" \
        "image: the member's Dockerfile copies the workspace file from the project's root" 'COPY pnpm-workspace.yaml'
    expect_no_gate_images "image: the gate removes the member's image once it passes"
}

# A worktree made by git worktree add keeps its history in the main clone. Mounted alone, it handed gitleaks
# a pointer to nowhere, and gitleaks scanned no commit and reported a clean history; Qodana refused it. Both
# now mount the clone's Git directories beside the worktree, so a worktree reads as the clone does.
run_linked_worktree_checks() {
    secret_worktree="${scratch}/secret-history-worktree"
    git -C "${secret_consumer}" worktree add --quiet --detach "${secret_worktree}"
    run_maven secret_worktree containers "${secret_worktree}" \
        airness:scan-secrets -Dairness.enforce=false
    expect_exit secret_worktree 'worktree: the secret scan runs in a linked worktree' 0
    expect_match secret_worktree 'worktree: the secret scan reads the history the clone holds' \
        'leaks found: 1'
    expect_no_match secret_worktree 'worktree: Git inside the scanner finds the repository' \
        'not a git repository'

    git -C "${qodana_consumer}" add --all
    git -C "${qodana_consumer}" commit --quiet --message 'test(qodana): record the inspected sources'
    qodana_worktree="${scratch}/qodana-profile-worktree"
    git -C "${qodana_consumer}" worktree add --quiet --detach "${qodana_worktree}"
    run_maven qodana_worktree containers "${qodana_worktree}" airness:qodana
    expect_exit qodana_worktree 'worktree: Qodana inspects a linked worktree and reports its findings' 1
    expect_finding qodana_worktree 'worktree: Qodana places the findings in the worktree' \
        qodana 'src/main/java/org/sample/IncompleteDispatch.java:26' '^SwitchStatementsWithoutDefault '
    expect_no_match qodana_worktree 'worktree: Qodana no longer asks for a standalone clone' \
        'standalone clone'
}

run_extended_consumer() {
    new_consumer extended-profile
    extended_consumer="${consumer_directory}"
    git -C "${extended_consumer}" commit --quiet --allow-empty --message 'wip'
    run_maven extended_profile containers "${extended_consumer}" \
        clean verify -Pextended -Dairness.enforce=false
    expect_exit extended_profile 'extended: a consumer completes the installed Extended profile in report-only mode' 0
    expect_count extended_profile 'extended: every repository governance goal is reached' \
        'airness:[^ ]+:(commit-history|commit-typography|linear-history|scan-secrets) \(airness-governance-extended\)' 4
    expect_match extended_profile 'extended: the real secret scanner runs in the profile' \
        'commits scanned|no leaks found'
    expect_match extended_profile 'extended: the real Qodana inspection runs in the profile' \
        'Qodana - Detailed summary|Analysis results:'
    expect_match extended_profile 'extended: report-only keeps the history finding visible' \
        'Commits that break the policy'
    expect_analysis_before_qodana extended_profile
}

# Gitleaks exits with 1 for findings by default and for every failure, so a configuration it refuses read as
# findings, and report-only mode let a scan that never ran pass with a warning. Findings now have a code of their own.
run_broken_secret_scan() {
    new_consumer secret-configuration
    broken_secrets="${consumer_directory}"
    cat >> "${broken_secrets}/.gitleaks.toml" <<'TOML'

[[allowlists]]
description = "An exception scoped to a rule the scanner does not have"
targetRules = ["no-such-rule"]
regexTarget = "secret"
regexes = [
    '''^never-matched$''',
]
TOML
    git -C "${broken_secrets}" add --all
    git -C "${broken_secrets}" commit --quiet --message 'test(secrets): scope an exception to an unknown rule'
    run_maven broken_secrets containers "${broken_secrets}" \
        airness:scan-secrets -Dairness.enforce=false
    expect_exit broken_secrets 'secrets: report-only mode still fails a scan the scanner could not run' 1
    expect_match broken_secrets 'secrets: the broken scan is reported as a failure, not as findings' \
        'failed operationally'
}

run_secret_scanner_control() {
    new_consumer secret-history
    secret_consumer="${consumer_directory}"
    {
        printf '%s%s%s\n' '-----BEGIN OPEN' 'SSH PRIVATE ' 'KEY-----'
        printf '%s\n' 'b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAAB'
        printf '%s%s%s\n' '-----END OPEN' 'SSH PRIVATE ' 'KEY-----'
    } > "${secret_consumer}/committed-credential.txt"
    git -C "${secret_consumer}" add committed-credential.txt
    git -C "${secret_consumer}" commit --quiet \
        --message 'test(secrets): add a committed scanner control' \
        --message 'The credential-shaped fixture proves that the container reads complete Git history.'
    rm "${secret_consumer}/committed-credential.txt"
    git -C "${secret_consumer}" add --all
    git -C "${secret_consumer}" commit --quiet \
        --message 'test(secrets): remove the scanner control from the tree'
    # A branch the checked-out commit does not reach, as a fetched branch of someone else's is, holds a second
    # credential: the scan reads the history of the code checked out, so it must leave that one unreported.
    git -C "${secret_consumer}" switch --quiet --create unmerged-work
    {
        printf '%s%s%s\n' '-----BEGIN OPEN' 'SSH PRIVATE ' 'KEY-----'
        printf '%s\n' 'b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAAC'
        printf '%s%s%s\n' '-----END OPEN' 'SSH PRIVATE ' 'KEY-----'
    } > "${secret_consumer}/unmerged-credential.txt"
    git -C "${secret_consumer}" add unmerged-credential.txt
    git -C "${secret_consumer}" commit --quiet \
        --message 'test(secrets): add a credential on a branch the checked-out commit does not reach'
    git -C "${secret_consumer}" switch --quiet -
    run_maven secret_history containers "${secret_consumer}" \
        airness:scan-secrets -Dairness.enforce=false
    expect_exit secret_history 'secrets: history-wide findings remain reportable' 0
    expect_match secret_history \
        'secrets: the removed working-tree value is still found in history, and an unreached branch is not read' \
        'leaks found: 1'
    expect_match secret_history 'secrets: the container reports scanning commits' \
        '[0-9]+ commits scanned'
}
