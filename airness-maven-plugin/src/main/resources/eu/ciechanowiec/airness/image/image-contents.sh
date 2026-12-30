#!/bin/sh
# Reads, from the file system of an image exported to the standard input, what its scanner leaves out. It runs in the
# scanner's container, with no network, and prints one tab-separated line for each fact:
#   declares <package> <version> <license>  the license an Alpine package declares, with its AND and OR
#   runtime <node|java> <path>              a Node.js or a Java the distribution itself doesn't package
# A runtime of the distribution's own package is left out, because the distribution fixes it in versions of its own, and
# its package is looked up under the distribution. A package of another vendor, such as Amazon Corretto, Azul Zulu,
# Temurin or NodeSource, has no advisories there, so the runtime it installs is printed like one no package owns.
set -eu

files=/tmp/files.tar
cat > "${files}"
mkdir /tmp/lists
cd /tmp/lists

databases='^((usr/)?lib/apk/db/installed|var/lib/dpkg/(status|info/[^/]+[.]list|status[.]d/[^/]+))$'
tar -tf "${files}" > /tmp/names
grep -E "${databases}" /tmp/names > /tmp/databases || true
if [ -s /tmp/databases ]; then
    tar -xf "${files}" -T /tmp/databases
fi

# Alpine keeps one record for each package, whose lines name it (P), its version (V), its license (L), the package it
# was built from (o), and each of its directories (F) before the files that lie there (R).
find . -path '*/apk/db/installed' -type f -exec cat {} + > /tmp/apk
awk '
    function flush() { if (name != "") print "declares\t" name "\t" version "\t" license; name = version = license = "" }
    { value = substr($0, 3) }
    /^P:/ { name = value }
    /^V:/ { version = value }
    /^L:/ { license = value }
    /^$/ { flush() }
    END { flush() }
' /tmp/apk

# The source packages the distributions build their runtimes from, which are the names they file advisories under.
# NodeSource names its package nodejs too, but only a version of Debian and Ubuntu says dfsg.
own='^(nodejs|nodejs-current|openjdk[0-9]+|openjdk-([0-9]+(-crac)?|lts))$'

# Every file such a package owns, written without a leading slash, as the archive writes it.
awk -v own="${own}" '
    { value = substr($0, 3) }
    /^P:/ { ours = 0 }
    /^o:/ { ours = (value ~ own) }
    /^F:/ { folder = value }
    /^R:/ { if (ours) print folder "/" value }
' /tmp/apk > /tmp/owned
find . -path '*/var/lib/dpkg/status*' ! -name '*.md5sums' -type f -exec awk -v own="${own}" '
    function flush() { if (source ~ own && (source != "nodejs" || version ~ /dfsg/)) print name; source = version = "" }
    FNR == 1 || /^$/ { flush() }
    /^Package: / { name = source = $2 }
    /^Source: / { source = $2 }
    /^Version: / { version = $2 }
    END { flush() }
' {} + > /tmp/packages
while IFS= read -r package; do
    find . \( -name "${package}.list" -o -name "${package}:*.list" \) -type f -exec sed 's|^/||' {} + >> /tmp/owned
    find . -name "${package}.md5sums" -type f -exec sed 's|^[0-9a-f]*  *||' {} + >> /tmp/owned
done < /tmp/packages

# Every executable file named after a runtime, whatever directory it lies in, with the path that holds its content. The
# archive holds the content of a file with several names, as pnpm links one from its store, under the first name alone,
# and lists each further name as a link to that one, with "->" between the two.
tar -tvf "${files}" > /tmp/entries
awk '
    /^-[-rwxsStT]*x[-rwxsStT]* / {
        sub(/^[^ ]+ +[^ ]+ +[^ ]+ +[^ ]+ +[^ ]+ /, "")
        path = holder = $0
        link = index($0, " -> ")
        if (link > 0) { path = substr($0, 1, link - 1); holder = substr($0, link + 4) }
        if (path ~ /^(.*\/)?(node|java)$/) print path "\t" holder
    }
' /tmp/entries > /tmp/executables

tab=$(printf '\t')
while IFS="${tab}" read -r file holder; do
    if grep -qxF -e "${file}" -e "${holder}" /tmp/owned; then
        continue
    fi
    # A script named after a runtime, such as a wrapper, is not the runtime: only a compiled program is. The name is the
    # image's own, so it follows the end of the options, where one that starts with a dash is read as a name.
    tar -xOf "${files}" -- "${holder}" > /tmp/program
    od -An -tx1 -N 4 /tmp/program > /tmp/magic
    if grep -q '7f 45 4c 46' /tmp/magic; then
        printf 'runtime\t%s\t/%s\n' "${file##*/}" "${file}"
    fi
done < /tmp/executables
