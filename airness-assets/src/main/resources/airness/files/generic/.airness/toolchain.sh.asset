#!/usr/bin/env sh
# Installs the toolchain that toolchain.properties beside this script pins, and activates it. It needs no root
# privileges, only curl, tar and a SHA-256 tool, and installs into ~/.airness/toolchain/<digest>, named by the
# digest of the manifest and this script, so the toolchains of different Airness versions sit side by side.
#
#   sh .airness/toolchain.sh install              installs every tool the manifest pins for this platform
#   sh .airness/toolchain.sh env                  installs, then prints the settings that activate the toolchain,
#                                                 for eval "$(sh .airness/toolchain.sh env)"
#   sh .airness/toolchain.sh run <command>...     installs, then runs the command with the toolchain activated
set -eu

fail() {
    printf '%s\n' "${1}" >&2
    exit 1
}

usage() {
    printf 'Usage: sh .airness/toolchain.sh install | env | run <command>...\n' >&2
    exit 2
}

# The value of a tool's key, where the entry for this platform replaces the one for every platform.
pin() {
    value="$(sed -n "s|^${1}[.]${2}[.]${platform}=||p" "${manifest}")"
    if [ -z "${value}" ]; then
        value="$(sed -n "s|^${1}[.]${2}=||p" "${manifest}")"
    fi
    printf '%s\n' "${value}"
}

sha256() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum | cut -d ' ' -f 1
    else
        shasum -a 256 | cut -d ' ' -f 1
    fi
}

# Wraps a value in single quotes for a shell to read back, so a path holding a space or a quote survives eval.
quote() {
    escaped="$(printf '%s' "${1}" | sed "s/'/'\\\\''/g")"
    printf "'%s'\n" "${escaped}"
}

install_tool() {
    tool="${1}"
    if [ -d "${root}/${tool}" ]; then
        return 0
    fi
    version="$(pin "${tool}" version)"
    base="$(pin "${tool}" base)"
    archive="$(pin "${tool}" archive)"
    expected="$(pin "${tool}" sha256)"
    if [ -z "${base}" ] || [ -z "${archive}" ] || [ -z "${expected}" ]; then
        fail "The toolchain manifest ${manifest} pins no ${tool} archive for ${platform}"
    fi
    staging="$(mktemp -d "${root}/.staging.XXXXXX")"
    printf 'Installing %s %s from %s%s\n' "${tool}" "${version}" "${base}" "${archive}" >&2
    curl --fail --silent --show-error --location --retry 3 --retry-all-errors \
        --output "${staging}/archive" "${base}${archive}" \
        || fail "The ${tool} archive could not be downloaded from ${base}${archive}"
    actual="$(sha256 < "${staging}/archive")"
    if [ "${actual}" != "${expected}" ]; then
        fail "The ${tool} archive from ${base}${archive} has SHA-256 ${actual}, but ${manifest} pins ${expected}"
    fi
    mkdir "${staging}/${tool}"
    tar -xzf "${staging}/archive" -C "${staging}/${tool}" --strip-components=1
    mv "${staging}/${tool}" "${root}/${tool}"
    rm -rf "${staging}"
}

# One installer at a time per toolchain, so two builds starting together install each tool once. The lock is a
# directory, because creating one is atomic, and it names the process that holds it. An installer waits for one
# that runs; a lock whose process is gone is left by an installer that was killed, and it is reported rather than
# taken over, because two installers taking it over at once could both proceed.
install_toolchain() {
    if [ -f "${root}/.installed" ]; then
        return 0
    fi
    lock="${root}.lock"
    mkdir -p "${HOME}/.airness/toolchain"
    announced=false
    until mkdir "${lock}" 2>/dev/null; do
        holder="$(cat "${lock}/pid" 2>/dev/null || true)"
        if [ -n "${holder}" ] && ! kill -0 "${holder}" 2>/dev/null; then
            fail "A killed installer, process ${holder}, left the lock ${lock}; remove it once no installer runs"
        fi
        if [ "${announced}" = false ]; then
            printf 'Waiting for the toolchain installer that process %s runs\n' "${holder:-unknown}" >&2
            announced=true
        fi
        sleep 1
    done
    trap 'rm -rf "${root}"/.staging.* "${lock}"' EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM
    printf '%s\n' "$$" > "${lock}/pid"
    mkdir -p "${root}"
    while IFS= read -r each; do
        install_tool "${each}"
    done <<TOOLS
${tools}
TOOLS
    : > "${root}/.installed"
    rm -rf "${lock}"
    trap - EXIT INT TERM
}

# Sets PATH and each tool's home variable in this shell, and keeps the settings as lines a shell can eval.
activate() {
    tool_path=''
    settings=''
    while IFS= read -r each; do
        home="${root}/${each}"
        inner="$(pin "${each}" home)"
        if [ -n "${inner}" ]; then
            home="${home}/${inner}"
        fi
        tool_path="${tool_path}${home}/bin:"
        variable="$(pin "${each}" variable)"
        case "${variable}" in
            '') ;;
            [!A-Z_]* | *[!A-Z0-9_]*) fail "The toolchain manifest names ${variable} as ${each}.variable" ;;
            *)
                export "${variable}=${home}"
                quoted="$(quote "${home}")"
                settings="${settings}export ${variable}=${quoted}
"
                ;;
        esac
    done <<TOOLS
${tools}
TOOLS
    PATH="${tool_path}${PATH}"
    export PATH
    quoted="$(quote "${PATH}")"
    settings="${settings}export PATH=${quoted}"
}

manifest="$(cd "$(dirname "${0}")" && pwd)/toolchain.properties"
system="$(uname -s)"
machine="$(uname -m)"
case "${system}-${machine}" in
    Linux-x86_64 | Linux-amd64) platform=linux-x64 ;;
    Linux-aarch64 | Linux-arm64) platform=linux-arm64 ;;
    Darwin-arm64) platform=macos-arm64 ;;
    *) fail "The Airness toolchain supports linux-x64, linux-arm64 and macos-arm64, not ${system} ${machine}" ;;
esac
tools="$(sed -n 's/^\([a-z0-9-]*\)[.]version=.*$/\1/p' "${manifest}")"
digest="$(cat "${manifest}" "${0}" | sha256)"
digest="$(printf '%s' "${digest}" | cut -c 1-16)"
root="${HOME}/.airness/toolchain/${digest}"

case "${1-}" in
    install)
        if [ "$#" -ne 1 ]; then
            usage
        fi
        install_toolchain
        ;;
    env)
        if [ "$#" -ne 1 ]; then
            usage
        fi
        install_toolchain
        activate
        printf '%s\n' "${settings}"
        ;;
    run)
        if [ "$#" -lt 2 ]; then
            usage
        fi
        shift
        install_toolchain
        activate
        exec "$@"
        ;;
    *)
        usage
        ;;
esac
