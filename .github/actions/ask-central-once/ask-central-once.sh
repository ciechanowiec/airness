#!/usr/bin/env sh
# Asks Maven Central once the questions that only the builds of a released harness ask, so the consumer groups that
# start side by side after a release read the answers instead of each asking Central, which answers the shared
# addresses of hosted runners with HTTP 429 for minutes at a time.
#
# Usage: ask-central-once.sh <release version> <work directory>
#
# A SNAPSHOT build never asks about the Airness artifacts, because the version check passes over a pre-release
# version, and the PMD report of a SNAPSHOT build never asks for the site descriptors of the Airness parents, which
# Maven Central doesn't hold. A released build asks both. This script asks them in projects of its own, one under
# each Airness parent, and leaves behind what the consumer builds read in their place:
#
# - the version check of each project keeps Central's answer about every artifact it declares, and every artifact
#   the poms of its parents declare, in ~/.cache/airness/publisher-answers, as every build does;
# - the site descriptor of each Airness parent is asked for through the mirror the consumers use, and the 404 that
#   Central gives leaves a record beside the parent in the Maven repository, by which Maven answers the same request
#   for the rest of the day without asking. A refused request leaves no such record, and the consumer asks again.
#
# The questions are best effort: a version check that Central refuses is asked again in a later round, which asks
# only what no earlier round had an answer for, and a refusal that outlasts the rounds is reported as a warning
# rather than a failure, because the consumers then ask for themselves, as they did before.
set -eu

version="${1:?the release version is required}"
work="${2:?the work directory is required}"
repository="$(cd "$(dirname "${0}")/../../.." && pwd)"
rounds=3
pause=60

# Each module of the reactor is published under its directory name, and the reactor itself as airness, except the
# modules the Central publishing plugin excludes: those npm alone publishes, and the consumer suite, which is published
# nowhere. Central answers 404 for those, which fails the version check as any answer but 200 does.
excluded="$(sed -n '/<excludeArtifacts>/,/<\/excludeArtifacts>/s:^ *<excludeArtifact>\(.*\)</excludeArtifact>.*:\1:p' \
    "${repository}/pom.xml")"
modules="$(sed -n 's:^ *<module>\(.*\)</module>.*:\1:p' "${repository}/pom.xml")"
artifacts="$(printf '%s\n' "${modules}" | while IFS= read -r module; do
    if ! printf '%s\n' "${excluded}" | grep -qxF "${module}"; then
        printf ' %s' "${module}"
    fi
done)"
artifacts="airness${artifacts}"
dependency_plugin="$(sed -n \
    's:^ *<maven-dependency-plugin.version>\(.*\)</maven-dependency-plugin.version>.*:\1:p' "${repository}/pom.xml")"
test -n "${dependency_plugin}" || { echo 'pom.xml names no maven-dependency-plugin.version' >&2; exit 1; }

# A project of its own under the named parent, whose dependency management names every Airness artifact. It is a git
# working tree of its own, so the version check reads no project file of the clone it is made in.
project() {
    directory="${work}/${1}"
    mkdir -p "${directory}/.mvn"
    cp "${repository}/.mvn/settings.xml" "${directory}/.mvn/settings.xml"
    printf '%s\n' '--global-settings' "\${session.rootDirectory}/.mvn/settings.xml" > "${directory}/.mvn/maven.config"
    {
        printf '<?xml version="1.0" encoding="UTF-8"?>\n'
        printf '<project xmlns="http://maven.apache.org/POM/4.0.0">\n'
        printf '    <modelVersion>4.0.0</modelVersion>\n'
        printf '    <parent>\n'
        printf '        <groupId>eu.ciechanowiec</groupId>\n'
        printf '        <artifactId>%s</artifactId>\n' "${1}"
        printf '        <version>%s</version>\n' "${version}"
        printf '        <relativePath/>\n'
        printf '    </parent>\n'
        printf '    <groupId>org.sample.central</groupId>\n'
        printf '    <artifactId>%s-questions</artifactId>\n' "${1}"
        printf '    <version>1.0.0</version>\n'
        printf '    <packaging>pom</packaging>\n'
        printf '    <dependencyManagement>\n'
        printf '        <dependencies>\n'
        for artifact in ${artifacts}; do
            printf '            <dependency>\n'
            printf '                <groupId>eu.ciechanowiec</groupId>\n'
            printf '                <artifactId>%s</artifactId>\n' "${artifact}"
            printf '                <version>%s</version>\n' "${version}"
            printf '            </dependency>\n'
        done
        printf '        </dependencies>\n'
        printf '    </dependencyManagement>\n'
        printf '</project>\n'
    } > "${directory}/pom.xml"
    git -C "${directory}" init --quiet
}

# Every Airness parent a consumer can inherit, each with its whole chain behind it. A project under a parent asks
# again what one under its child asked, but finds it kept, so each project asks Central only what is new to it.
parents=''
for artifact in ${artifacts}; do
    case "${artifact}" in
        airness-parent*) parents="${parents} ${artifact}" ;;
        *) ;;
    esac
done
parents="${parents# }"
test -n "${parents}" || { echo 'the reactor names no Airness parent' >&2; exit 1; }
for parent in ${parents}; do
    project "${parent}"
done

unanswered="${parents}"
round=1
while [ -n "${unanswered}" ]; do
    still=''
    for parent in ${unanswered}; do
        if ! (cd "${work}/${parent}" && mvn --batch-mode --no-transfer-progress -Dairness.enforce=false \
            "eu.ciechanowiec:airness-maven-plugin:${version}:dependency-freshness"); then
            still="${still} ${parent}"
        fi
    done
    unanswered="${still# }"
    if [ -z "${unanswered}" ] || [ "${round}" -ge "${rounds}" ]; then
        break
    fi
    printf 'Asking again in %s seconds for: %s\n' "${pause}" "${unanswered}"
    sleep "${pause}"
    round=$((round + 1))
done
if [ -n "${unanswered}" ]; then
    printf '::warning::Maven Central left the version questions of %s unanswered after %s rounds\n' \
        "${unanswered}" "${rounds}"
fi

# The site descriptors of every Airness parent and of the reactor's own pom, the chain the PMD report asks along.
asker="${parents%% *}"
for artifact in airness ${parents}; do
    if (cd "${work}/${asker}" && mvn --batch-mode --no-transfer-progress --quiet \
        "org.apache.maven.plugins:maven-dependency-plugin:${dependency_plugin}:get" -Dtransitive=false \
        "-Dartifact=eu.ciechanowiec:${artifact}:${version}:xml:site") > /dev/null 2>&1; then
        printf 'Maven Central holds a site descriptor of %s %s\n' "${artifact}" "${version}"
    else
        printf 'Asked for the site descriptor of %s %s\n' "${artifact}" "${version}"
    fi
done
