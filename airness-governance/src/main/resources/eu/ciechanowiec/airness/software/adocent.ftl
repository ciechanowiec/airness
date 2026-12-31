<#include "words.ftl">
<#macro indented file>
<#local text><#include file></#local>
${adoc.indented(text)}
</#macro>
version: ${adocentVersion}

guidelines: [en]

document:
  header: |-
<@indented "header.ftl"/>
  htmlPreamble: |-
<@indented "preamble.ftl"/>
  about: |-
<@indented "about.ftl"/>
  htmlFooter: |-
<@indented "footer.ftl"/>

# The lists of components and vulnerabilities grow with the project, and the vulnerability databases write the
# descriptions, so the length of a section or a paragraph says nothing about how the report is written.
rules:
  Readability.ParagraphSentences: off
  Structure.DominantSubsection: off
  Structure.SectionBodyLength: off

convert:
  pdf:
    theme: .adocent/resources/conversion/report.yml
