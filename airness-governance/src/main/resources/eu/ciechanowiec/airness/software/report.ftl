<#--
    The software report. This file holds its wording, with places for values and conditions, and no fact about a
    project. Every sentence has to be true for every kind of project, such as an internal tool, a library or a website.
-->
<#include "words.ftl">
<#assign image = severalImages?then("container images", "container image")>
<#assign foundation = "a published container image that serves as the foundation for">
<#macro terms subject caption entries>
<#if checked>
The following table shows the main ${subject}. The build runs further checks, which the report doesn't describe:

.${caption}
[cols="3,9,2",options="header"]
|===
| Check | Description | Result
<#list entries as entry>
| ${entry[0]} | ${entry[1]} | Passed
</#list>
|===
<#else>
The report contains no results of the ${subject}, because it wasn't created by a complete build that enforces them.
</#if>
</#macro>
[.text-justify]
= ${name} // Software Report
<#include "header.ftl">
:lang: en

<#include "preamble.ftl">

[[abstract]]
== Abstract

<#if drafts?size == 1>
. The report is a draft. ${drafts?first}
<#elseif drafts?has_content>
. The report is a draft for the following reasons:
<#list drafts as reason>
.. ${reason?uncap_first?remove_ending(".")}${reason?is_last?then(".", ",")}
</#list>
</#if>
. The report documents the third-party software in version `${version}` of ${name}, the licenses and known vulnerabilities of that software, and the results of automated checks as of ${adoc.day(created)}.
. The project configuration describes ${name} as follows:
+
<@quote description/>
<#if included?has_content>
. ${name} contains ${included?size} third-party software ${pick(included?size, "component", "components")}, such as libraries and frameworks. The report contains a xref:#component-list[complete list of the components].
<#else>
. ${name} contains no third-party software components. The report lists xref:#development-components[the components used to develop, test, and build ${name}] with their licenses.
</#if>
<#if refused?has_content>
. xref:#refused-licenses[${opening(refused?size)} ${pick(refused?size, "component", "components")}] ${pick(refused?size, "has a license that isn't", "have licenses that aren't")} allowed.
<#else>
. All ${included?has_content?then("included", "checked")} components have xref:#license-policy[an allowed license].
</#if>
. As of ${adoc.day(created)}, <#rt>
<#if open?has_content>
xref:#open[${counted(open?size)} known ${pick(open?size, "vulnerability", "vulnerabilities")}] ${pick(open?size, "requires", "require")} a fix.${worst(open)} <#t>
</#if>
<#if awaiting?has_content>
xref:#awaiting[${open?has_content?then(opening(awaiting?size), counted(awaiting?size))} known ${pick(awaiting?size, "vulnerability", "vulnerabilities")}] in the ${images?has_content?then(image, "development environment")} ${pick(awaiting?size, "remains", "remain")} open, because ${installedByImage?then("no update contains a fix", severalImages?then("the latest base images contain no fix", "the latest base image contains no fix"))}.${worst(awaiting)} <#t>
</#if>
<#if !open?has_content && !awaiting?has_content>
the xref:#known-vulnerabilities[search for known vulnerabilities] found none that affects ${name}. <#t>
</#if>
The following figure shows the main results:<#lt>
+
<@figure "main-results", "Main results", "key-figures", "Included components: ${included?size}. Components without an allowed license: ${refused?size}. Vulnerabilities that require a fix: ${open?size}." + images?has_content?then(" Vulnerabilities awaiting an update: ${awaiting?size}.", "")/>
<#if refused?has_content || open?has_content>
. The build of ${name} fails because of ${listed(refused?has_content?then(["the " + pick(refused?size, "license that isn't", "licenses that aren't") + " allowed"], []) + open?has_content?then(["the " + pick(open?size, "vulnerability that requires", "vulnerabilities that require") + " a fix"], []))}.
</#if>
<#if included?has_content || inImage?has_content>
. The licenses set xref:#duties[obligations] for the distribution of ${name}.
</#if>
<#if checked>
. ${name} passed the xref:#security-checks[main security checks] and the xref:#code-quality[main quality checks].
</#if>

[[components]]
== Components

[[component-groups]]
=== Component Groups

. A [[component]]_component_ is a piece of third-party software, such as a library, a framework, or a tool. For example, ${reference(example, [example])} in version ${adoc.code(example.version)} is a component.
. The [[build]]_build_ is the automated process that creates ${name} from its source code. It also checks the xref:#license-policy[licenses] and the xref:#known-vulnerabilities[vulnerabilities] of the components, the xref:#security-checks[security] of ${name}, and the xref:#code-quality[quality] of its source code. If one of the checks fails, the build fails.
<#if images?has_content>
. A [[container-image]]_container image_ is a package that contains an application and the environment in which it runs, such as an operating system. <#rt>
<#if severalImages>
The build creates ${counted(images?size)} container images of ${name}. Each of them is built on a [[base-image]]_base image_, which is ${foundation} other images.
. The following table identifies each container image by the path of its https://docs.docker.com/reference/dockerfile/[Dockerfile^], which is the file with the instructions for creating the image. A component can be in several images:
+
[[images]]
.Container images
[cols="6,6,>3",options="header"]
|===
| Image | Base image | Components
<#list images as one>
| ${adoc.code(one.path)} | ${adoc.code(one.base)} | ${inImage?filter(component -> component.images?seq_contains(one.path))?size}
</#list>
|===
<#else>
The build creates a container image of ${name}.
</#if>
</#if>
. The report covers xref:#component-list[${total} ${pick(total, "component", "components")}] in the following groups:
+
[[groups]]
.Component groups
[cols="4,>2,9",options="header"]
|===
| Group | Components | Meaning
<#if included?has_content>
| xref:#included-components[${groupLabel("included")}] | ${included?size} | The components are installed as part of ${name}.
</#if>
<#if inImage?has_content>
| xref:#image-components[${groupLabel("image")}] | ${inImage?size} | The components are in the ${image} in addition to ${name}. They provide the environment in which ${name} runs, such as the operating system.<#if (shared > 0)> ${opening(shared)} of them also ${pick(shared, "serves", "serve")} as ${pick(shared, "a development tool", "development tools")}.</#if>
</#if>
<#if development?has_content>
| xref:#development-components[${groupLabel("development")}] | ${development?size} | The components are used only to develop, test, and build ${name}. They aren't part of it.
</#if>
<#if absent?has_content>
| xref:#absent-components[${groupLabel("absent")}] | ${absent?size} | The components are optional and intended for other operating systems or processors. They weren't installed.
</#if>
|===
<#if included?has_content>
. Each of the xref:#included-components[included components] has one of the following types:
+
.Types of included components
[cols="4,>2,9",options="header"]
|===
| Type | Components | Meaning
| [[direct-dependency]]Direct dependency | ${direct} | ${name} itself uses the component.
| [[transitive-dependency]]Transitive dependency | ${included?size - direct - bundled} | Another component requires the component.
<#if (bundled > 0)>
| [[bundled-component]]Bundled component | ${bundled} | Another component or the source code of ${name} contains the component, or the build adds it, often without a stated version.
</#if>
|===
</#if>
<#if variants>
. Some components have a separate variant for each operating system and processor. The report lists xref:#included-components[every installed variant], although ${name} uses only the one for the system on which it runs.
</#if>

[[left-out]]
=== Software Not Covered

The report covers only the components in the xref:#groups[component groups]. The following software isn't covered. If ${name} contains or uses such software, that software requires a manual review:

<#if !images?has_content>
. the software on which ${name} runs, such as the operating system<#if java> and the https://dev.java[Java^] runtime</#if>,
</#if>
. third-party code that was copied into the source code of ${name} without a statement of its license,
. third-party code that an included component or a development tool adds to ${name} during the build,
. libraries bundled with the build tool https://maven.apache.org[Maven^],
. separate services that ${name} or its tests use, such as databases.

[[licenses]]
== Licenses

[[license-policy]]
=== Allowed Licenses

. A license defines the permitted uses of a component and their conditions. The build of ${name} compares the licenses of the components with a [[allowed-licenses]]_list of allowed licenses_. If a compared component has no allowed license, the build fails. If several licenses of a component apply together, each of them must be allowed. If one of them can be chosen, one allowed license is sufficient.
. [[distribution]]_Distribution_ of software means that the software itself is provided to another party. Use within a single organization usually isn't distribution. Other cases can require a legal assessment.
. Where possible, the report uses the short names of licenses from the https://spdx.org/licenses/[Software Package Data Exchange (SPDX) License List^], which also contains the license texts.
. The list of allowed licenses contains two types of licenses.
.. A [[permissive]]_permissive license_ allows use, modification, and distribution under simple conditions. The usual condition is to include the copyright notice and the license text. The list contains the following ${permissive?size} permissive licenses: ${listed(permissive?map(license -> adoc.code(license)))}.
.. A [[weak-copyleft-license]]_weak copyleft license_ also requires the source code of the component to be available to the recipients. The requirement doesn't extend to the source code of ${name}. The list contains the following ${weak?size} weak copyleft licenses: ${listed(weak?map(license -> adoc.code(license)))}.
. Strong copyleft licenses, such as the https://www.gnu.org/licenses/licenses.html#GPL[GNU General Public License (GPL)^], aren't on the list of allowed licenses. They can require the entire source code of ${name} to be disclosed.
<#if inImage?has_content>
. The components of the ${image} aren't compared with the list of allowed licenses, because they belong to the environment in which ${name} runs and aren't part of it. <#if (shared > 0)>Only the ${pick(shared, "one", "ones")} that also ${pick(shared, "serves", "serve")} as ${pick(shared, "a development tool is", "development tools are")} compared. </#if>Their xref:#image-components[licenses] set xref:#image-duty[separate obligations].
</#if>
<#if tools?has_content>
. [[container-tools]]${opening(tools?size)} development ${pick(tools?size, "tool isn't", "tools aren't")} compared with the list of allowed licenses, because ${pick(tools?size, "it runs in its own container", "they run in their own containers")}. <#if tools?size == 1>The tool is ${references(tools)}.<#else>The tools are the following:</#if>
<#if (tools?size > 1)>
<@components tools/>
</#if>
</#if>
<#if absent?has_content>
. The xref:#absent-components[components that weren't installed] aren't compared with the list of allowed licenses.
</#if>

<#if refused?has_content>
[[refused-licenses]]
=== Licenses That Aren't Allowed

Each component in the following table has to be replaced or removed, unless its license is added to the list of allowed licenses:

<@grid "Components with a license that isn't allowed", refused, false, true/>

</#if>
<#if included?has_content>
[[included-licenses]]
=== Licenses of the Included Components

The following figure shows the number of included components for each license.<#rt>
<#if chart.weak> A gold bar marks a weak copyleft license.</#if><#t>
<#if chart.choice> The word _or_ means that one of the licenses can be chosen.</#if><#t>
<#if chart.mild> If one of these licenses is permissive, the component counts as permissive.</#if><#t>
<#if chart.joint> The word _and_ means that all the licenses apply.</#if><#t>
<#if (chart.rest > 0)> The bar _Other licenses_ combines the less frequent xref:#condition-table[licenses].<#if (chart.hidden > 0)> ${opening(chart.hidden)} ${pick(chart.hidden, "component in this bar has", "components in this bar have")} a weak copyleft license.</#if></#if><#t>


<@figure "license-counts", "Included components by license", "licenses", "Bar chart. " + chart.bars?map(bar -> "${adoc.words(bar.label)}: ${bar.value}.")?join(" ")/>

[[license-conditions]]
=== License Conditions

The following table covers every license of the included components and<#if !summarized>, where available,</#if> summarizes its conditions for distribution. The summary is for orientation only, and the license text is binding. Where available, the name of the license links to the text:

[[condition-table]]
.License conditions
[cols="4,10",options="header"]
|===
| License | Main conditions
<#list conditions as license>
| <#if license.page?has_content>${license.page}[${adoc.code(license.name)}^]<#else>${adoc.code(license.name)}</#if> | ${license.condition}
</#list>
|===

</#if>
<#if included?has_content || inImage?has_content>
[[duties]]
=== License Obligations

. The obligations in this section apply when ${name} is distributed. The development tools set no obligations for the distribution, because they aren't part of ${name}, except for xref:#left-out[code that they add to it].
<#if texts?has_content>
. *License texts*
+
Most licenses require the copyright notice and the license text to be included in the distribution. The report contains the xref:#included-texts[texts that the components provide], including `NOTICE` files, and can be included for this purpose.
</#if>
<#if missing?has_content>
. *Missing license texts*
+
<#if !texts?has_content>Most licenses require the copyright notice and the license text to be included in the distribution. </#if>xref:#missing-texts[${opening(missing?size)} included ${pick(missing?size, "component", "components")}] ${pick(missing?size, "doesn't", "don't")} contain the required license text. The file `THIRD-PARTY-NOTICES.txt`, which the build writes for the distribution, contains the standard text of each license that has one. Any other text has to be obtained from another source, usually the website of the component.
</#if>
<#if source?has_content>
. *Source code*
+
xref:#source-duty[${opening(source?size)} ${pick(source?size, "component", "components")}] ${pick(source?size, "has a license", "have licenses")} that can require the source code of the component to be available to the recipients.
</#if>
<#if included?has_content>
. *Special conditions*
+
Some licenses set xref:#condition-table[further conditions], such as marking modified files.
</#if>
<#if inImage?has_content>
. [[image-duty]]*${groupLabel("image")}*
+
For the components of the ${image}, the report states the xref:#image-components[licenses], but neither their conditions nor their texts. If ${severalImages?then("a", "the")} container image is distributed, the conditions and texts have to be obtained separately.<#if unstated?size == 1> The license of the component ${references(unstated)} isn't stated and has to be determined first.<#elseif unstated?has_content> The licenses of the following components aren't stated and have to be determined first:</#if>
<#if (unstated?size > 1)>
<@components unstated/>
</#if>
</#if>

</#if>
<#if source?has_content>
[[source-duty]]
=== Components with Source Code Obligations

The licenses of the components in the following table can require the source code of the component to be available to the recipients. Where available, the version links to the page of the component in a public registry, which usually links to the source code:

<@grid "Components with source code obligations", source, true, true/>

</#if>
[[security]]
== Security

[[known-vulnerabilities]]
=== Known Vulnerabilities

. A [[vulnerability]]_vulnerability_ is a weakness in software that an attacker can exploit. The build searches xref:#databases[public databases] for known vulnerabilities of the components. The search doesn't cover xref:#security-limits[all software]. If a vulnerability requires a fix, the build fails.
<#if findings?has_content>
. The search returned ${counted(findings?size)} ${pick(findings?size, "vulnerability", "vulnerabilities")}. <#if findings?filter(finding -> !finding.identity?starts_with("CVE"))?has_content>In the following table, the identifiers come from the databases or<#else>The identifiers in the following table come</#if> from the international list https://www.cve.org[Common Vulnerabilities and Exposures (CVE)^]. The severity comes from the databases. Each identifier links to the details:
+
[[vulnerability-table]]
.Vulnerabilities
[cols="4,2,4,5",options="header"]
|===
| Vulnerability | Severity | Component group | Status
<#list findings as finding>
| xref:#${finding.anchor}[${adoc.code(finding.identity)}] | ${finding.rated?then(finding.severity, "Not stated")} | ${listed(finding.groups?map(group -> (group == "")?then("Not determined", groupLabel(group) + (severalImages && group == "image")?then(": " + imageNames(finding.images)?uncap_first, ""))))} | <#if finding.status == "open">xref:#open[Requires a fix]<#elseif finding.status == "awaiting">xref:#awaiting[Awaiting an update]<#else>xref:#accepted[Doesn't affect ${name}]</#if>
</#list>
|===
<#else>
. The search returned no vulnerabilities.
</#if>

<#macro described finding>
<#local several = (finding.components?size > 1)>
<#local place><#if several>the following components<#else>${references(finding.components)}</#if><#if finding.bases?has_content> of the ${pick(finding.bases?size, "base image", "base images")} ${listed(finding.bases?map(base -> adoc.code(base)))}</#if><#if severalImages && finding.images?has_content><#if finding.images?size == images?size>, found in all container images<#else>, found in the container ${pick(finding.images?size, "image", "images")} ${imageNames(finding.images)}</#if></#if></#local>
<#local fix><#if finding.status == "awaiting"><#if finding.fixedBases?has_content && finding.unfixed?has_content>A fix has been published for the base ${pick(finding.fixedBases?size, "image", "images")} ${listed(finding.fixedBases?map(base -> adoc.code(base)))}, but the latest base image doesn't contain it. No fix has been published for ${listed(finding.unfixedBases?has_content?then(["the base " + pick(finding.unfixedBases?size, "image", "images") + " " + listed(finding.unfixedBases?map(base -> adoc.code(base)))], []) + finding.unfixed?seq_contains("")?then(["components that don't come from a base image"], []))}. <#elseif finding.fixedBases?has_content>A fix has been published, but the latest base image doesn't contain it. <#else>No fix has been published. </#if></#if></#local>
<#local text>${fix}The database <#if finding.description?has_content>describes the vulnerability as follows:<#else>contains no description.</#if></#local>
. [[${finding.anchor}]]<#if finding.url?has_content>${finding.url}[${adoc.code(finding.identity)}^]<#else>${adoc.code(finding.identity)}</#if>, <#if finding.rated>severity ${finding.severity?lower_case}<#else>no stated severity</#if>, in ${place}<#if several>:<#else>. ${text}</#if>
<#if several>
<@components finding.components/>
+
${text}
</#if>
<#if finding.description?has_content>
+
<@quote finding.description/>
</#if>
</#macro>
<#if open?has_content>
[[open]]
=== Vulnerabilities That Require a Fix

. Each vulnerability in this section requires an update, a replacement, or the removal of the affected component, or a documented reason why the vulnerability doesn't affect ${name}. The identifier links to the database entry, which states the affected versions.
<#list open as finding>
<@described finding/>
</#list>

</#if>
<#if awaiting?has_content>
[[awaiting]]
=== Vulnerabilities Awaiting an Update

<#if !images?has_content>
. The vulnerabilities in this section are in the container that provides the development environment, which isn't part of ${name}. Once an update with a fix is available, the build fails until the update is installed.
<#elseif installedByImage>
. The vulnerabilities in this section are in components of the ${image}. If a component comes from <#if severalImages>a base image<#else>a [[base-image]]_base image_, which is ${foundation} the container image of ${name}</#if>, the build accepts a fix for it only as part of an updated base image. Any other component is updated on its own. Once such an update with the fix is available, the build fails until the update is installed.
<#else>
. The vulnerabilities in this section are in components that come from <#if severalImages>the base images<#else>a [[base-image]]_base image_, which is ${foundation} the container image of ${name}</#if>. The build accepts a fix for them only as part of an updated base image. Once a base image with the fix is available, the build fails until the update is installed.
</#if>
<#if fixDays?has_content>
. If a fix has been published for a vulnerability in a base image, and the severity is critical, high, or not stated, the build accepts the vulnerability until ${fixDays} days after it became public. After that, the build fails even if no updated base image is available.
</#if>
<#if images?has_content>
. The effect of the vulnerabilities on ${name} hasn't been assessed, so they remain an open risk until the update.
</#if>
<#list awaiting as finding>
<@described finding/>
</#list>

</#if>
<#if accepted?has_content>
[[accepted]]
=== Vulnerabilities Without Effect

. The search matched the vulnerabilities in this section to components, but the vulnerabilities don't affect ${name}.
<#list accepted as finding>
<@described finding/>
<#list finding.accounts as account>
<#if (finding.accounts?size > 1 && account.components?size > 1)>
+
The vulnerability doesn't affect ${name} through the following components:
<@components account.components/>
+
The reason, documented on ${adoc.date(account.recorded)}, is the following:
<#else>
+
The vulnerability doesn't affect ${name} for the following reason, documented on ${adoc.date(account.recorded)}<#if (finding.accounts?size > 1)> for ${references(account.components)}</#if>:
</#if>
+
<@quote account.reason/>
</#list>
</#list>

</#if>
[[security-checks]]
=== Security Checks

<@terms "security checks of ${name}", "Security checks", [
    ["Secrets", "The scan with https://gitleaks.io[Gitleaks^] found no passwords, keys, or other secrets in the source code and its history."],
    ["Static analysis", "The automated analysis of the source code found no unresolved security problem. Accepted exceptions are documented with reasons in the source code."]
] + probed?then([
    ["Dynamic analysis", "The scan with https://docs.projectdiscovery.io/opensource/nuclei/overview[Nuclei^] sent typical attack requests to the running application, and none revealed a vulnerability."]
], []) + configured?has_content?then([
    ["Configuration", "The scan with https://www.checkov.io[Checkov^] of the files that configure ${listed(configured)} found no insecure settings." + images?has_content?then(severalImages?then(" The application in each container image", " The application in the container image") + " runs without administrator privileges.", "")]
], []) + content?then([
    ["Access control", "Every type of stored content has rules for read and write access."]
], []) + npm?then([
    ["Release age", "Components from https://www.npmjs.com[npm^], the public registry for JavaScript packages, were published at least one day before their use. The check exists because malicious releases are often discovered soon after publication."]
], [])/>

[[security-limits]]
=== Limits of the Vulnerability Search

<#if unversioned?has_content || tools?has_content>
The search for vulnerabilities doesn't cover the following software, which requires a manual review:

<#if unversioned?has_content>
. ${counted(unversioned?size)} xref:#included-components[included ${pick(unversioned?size, "component", "components")}] without a stated version, because the search requires a version,
</#if>
<#if tools?has_content>
. xref:#container-tools[${counted(tools?size)} development ${pick(tools?size, "tool", "tools")}] that ${pick(tools?size, "runs in its own container", "run in their own containers")},
</#if>
. the xref:#left-out[software that the report doesn't cover].
<#else>
The search for vulnerabilities doesn't cover the xref:#left-out[software that is outside the report].
</#if>

[[source-code]]
== Source Code

[[code-size]]
=== Size

The source code of ${name} consists of ${files} ${pick(files, "file", "files")}, and its text files contain ${lines} ${pick(lines, "line", "lines")}, excluding blank lines.<#if areas?filter(area -> area.label == "Generated files")?has_content> Generated files are created by tools and not edited manually.</#if> The following figure shows the lines by type:

<@figure "code-areas", "Lines of source code", "code", "Bar chart. " + areas?map(area -> "${area.label}: ${area.value} lines.")?join(" ")/>

[[code-quality]]
=== Quality

<@terms "quality checks of the source code", "Quality checks", [
    ["Automated tests", "All tests pass. They run at least 80% of the code, apart from parts that are excluded with a documented reason."]
] + browser?then([
    ["Browser tests", "All automated browser tests pass in https://www.chromium.org[Chromium^], https://www.firefox.com[Firefox^], and https://webkit.org[WebKit^], the browser engine of https://www.apple.com/safari/[Safari^]."]
], []) + [
    ["Static analysis", "The automated analysis found no unresolved defects and no unused code. Accepted exceptions are documented with reasons in the source code."]
] + browser?then([
    ["Accessibility", "The automated checks of the pages found no violations of the https://www.w3.org/TR/WCAG22/[Web Content Accessibility Guidelines (WCAG) 2.2^] at level AA. Some of the guidelines can only be checked manually."]
], []) + (npm || java)?then([
    ["Architecture", "No parts of the source code depend on each other in a cycle, and the application code doesn't depend on test code."]
], []) + [
    ["Component versions", included?has_content?then("No direct dependency", "No component that the project uses directly") + " is two or more major versions behind its latest release."]
]/>

[[component-list]]
== List of Components

<#if total == 1>The only component is listed here.<#else>All ${total} components are listed here by xref:#groups[group].</#if>

<#assign grouped = ([included, inImage, development, absent]?filter(group -> group?has_content)?size > 1)>
<#macro inventory group title items shape>
[[${group}-components]]
=== ${title}

<#nested>
[%header,cols="${shape}"]
|===
| Component | Version<#if group != "absent"> | License</#if><#if group == "included"> | Direct | License text</#if><#if group == "image" && severalImages> | Image</#if>
<#list items as component>
| [[component-${component.number?c}]]${adoc.code(component.name)} | ${versionOf(component)}<#if group != "absent"> | ${licenseOf(component)}</#if><#if group == "image" && severalImages> | ${imageNames(component.images)}</#if><#if group == "included"> | ${component.bundled?then("Bundled", component.direct?then("Yes", "No"))} | <#if component.texts?has_content>${component.texts?map(text -> "xref:#license-text-${text?c}[${text?c}]")?join(" ")}<#else>${component.free?then("Not required", "Missing")}</#if></#if>
</#list>
|===

</#macro>
<#if included?has_content>
<@inventory "included", "Included Components", included, "12,6,7,4,>3">
<#if grouped>
. In the _Direct_ column, _Yes_ marks a direct dependency<#if (bundled > 0)>, _No_ marks a transitive dependency, and _Bundled_ marks a bundled component<#else>, and _No_ marks a transitive dependency</#if>.
<#if texts?has_content>
. The last column contains the number of the xref:#included-texts[license text], _Missing_ if the component doesn't contain a <#if missing?has_content>xref:#missing-texts[required text]<#else>required text</#if>, or _Not required_ if the license doesn't require one.
<#else>
. None of the included components contains its license text. In the last column, _Missing_ marks a component that doesn't contain a <#if missing?has_content>xref:#license-texts[required text]<#else>required text</#if>, and _Not required_ marks a component whose license doesn't require one.
</#if>

</#if>
</@inventory>
</#if>
<#if inImage?has_content>
<@inventory "image", severalImages?then("Container Images", "Container Image"), inImage, severalImages?then("10,6,7,8", "13,6,7")>
<#if grouped>
The following components are in the ${image} in addition to ${name}<#if severalImages>. The last column identifies the xref:#images[images] that contain each component</#if>:

</#if>
</@inventory>
</#if>
<#if development?has_content>
<@inventory "development", "Development Tools", development, "13,6,7">
<#if grouped>
The following components are used only to develop, test, and build ${name}:

</#if>
</@inventory>
</#if>
<#if absent?has_content>
<@inventory "absent", "Components Not Installed", absent, "18,8">
<#if grouped>
The search for vulnerabilities covers the following components. They weren't installed, so their licenses xref:#license-policy[weren't checked]:

</#if>
</@inventory>
</#if>
[[evidence]]
== Sources and Software Bill of Materials

. The build produced the report from the source code and the databases in the following table. Vulnerabilities published after the stated times aren't included:
+
[[databases]]
.Sources of the report
[cols="4,9",options="header"]
|===
| Source | State
| [[source-commit]]Source code | https://git-scm.com[Git^] commit `${commit}`<#if changed> with later changes</#if>
<#if maven>
| Vulnerabilities of Java components | https://nvd.nist.gov[National Vulnerability Database^], ${adoc.stamp(scanned)}
</#if>
<#if others>
| Vulnerabilities of other components | https://osv.dev[Open Source Vulnerabilities^], ${adoc.stamp(created)}
</#if>
|===
. A [[sbom]]_software bill of materials_ (SBOM) is a machine-readable list of components. The file ${adoc.code(sbomFile)} is an SBOM that accompanies the report and lists the same components. It uses the https://cyclonedx.org[CycloneDX^] format. The https://csrc.nist.gov/pubs/fips/180-4/upd1/final[SHA-256^] checksum of the file, which makes later changes detectable, is the following:
+
....
${sbomHash}
....

<#if texts?has_content || missing?has_content>
[[license-texts]]
== ${texts?has_content?then("License Texts", "Missing License Texts")}

</#if>
<#if missing?has_content>
[[missing-texts]]
=== Missing License Texts

The following components don't contain the required license text:

<@grid "Components with a missing license text", missing, true/>

</#if>
<#if texts?has_content>
[[included-texts]]
=== Included License Texts

Each license text follows a table of the components that contain it. If the texts of several components differ only in the copyright notice, the text appears once, and the table contains the notices. The texts come word for word from the components, and only the line breaks were adapted.

<#list texts as text>
<#assign apart = (text.owners > 1)>
[[license-text-${text.number?c}]]
.Components with license text ${text.number?c}
[cols="<#if apart>5,3,8<#else>5,3</#if>",options="header"]
|===
| Component | Version<#if apart> | Copyright notice</#if>
<#list text.holders as holder>
| ${adoc.code(holder.name)} | ${versionOf(holder)}<#if apart> | <#if holder.notice?has_content>${holder.notice?map(line -> adoc.code(line))?join(" +\n")}<#else>${text.shared?then("In the license text", "None")}</#if></#if>
</#list>
|===

.License text ${text.number?c}
${adoc.fence(text.body)}
${adoc.place(text.number)}
${adoc.fence(text.body)}

</#list>
</#if>

[[about-the-document]]
<#include "about.ftl">

<#include "footer.ftl">
