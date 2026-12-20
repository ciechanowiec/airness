#!/usr/bin/env sh

expect_analysis_before_qodana() {
    for scanner_goal in shellcheck checkov opentofu docker actions; do
        expect_before "$1" "lifecycle: ${scanner_goal} precedes Qodana in $1" \
            "--- airness:[^ ]+:${scanner_goal} " '--- airness:[^ ]+:qodana [(]airness-qodana[)]'
    done
    for analysis_goal in 'checkstyle:[^ ]+:check' 'pmd:[^ ]+:check' 'pmd:[^ ]+:cpd-check'; do
        expect_before "$1" "lifecycle: ${analysis_goal} precedes Qodana in $1" \
            "--- ${analysis_goal} " '--- airness:[^ ]+:qodana [(]airness-qodana[)]'
    done
    expect_before "$1" "lifecycle: Checkstyle precedes PMD in $1" \
        '--- checkstyle:[^ ]+:check ' '--- pmd:[^ ]+:check '
    expect_before "$1" "lifecycle: PMD precedes CPD in $1" \
        '--- pmd:[^ ]+:check ' '--- pmd:[^ ]+:cpd-check '
}
