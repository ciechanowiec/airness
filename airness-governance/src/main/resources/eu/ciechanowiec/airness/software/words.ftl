<#-- The words that depend on a number or a list, shared by every part of the report. -->
<#function pick number one many><#return (number == 1)?then(one, many)></#function>
<#function counted number><#return (number < 10)?then(["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"][[number, 9]?min], number?string)></#function>
<#function opening number><#return counted(number)?cap_first></#function>
<#function listed items><#if items?size < 3><#return items?join(" and ")></#if><#return items[0..<items?size - 1]?join(", ") + ", and " + items?last></#function>
<#function versioned component among><#return component.name + (among?filter(other -> other.name == component.name)?size > 1)?then(" " + component.version, "")></#function>
<#function reference component among><#if component.holder().isPresent()><#return adoc.code(component.name) + ", which is part of " + reference(component.holder().get(), among)></#if><#if !component.listed()><#return adoc.code(component.name)></#if><#return "xref:#component-" + component.number?c + "[" + adoc.code(versioned(component, among)) + "]"></#function>
<#function references components><#return listed(components?map(component -> reference(component, components)))></#function>
<#function versionOf component><#return component.version?has_content?then(adoc.code(component.version), "Not stated")></#function>
<#function licenseOf component><#return component.license?has_content?then(adoc.licenses(component.license), "Not stated")></#function>
<#function groupLabel group>
    <#if group == "image"><#return severalImages?then("Container images", "Container image")></#if>
    <#return {"included": "Included", "development": "Development tools", "absent": "Not installed"}[group]>
</#function>
<#function imageNames names><#return (names?size == images?size)?then("All", listed(names?map(name -> adoc.code(name))))></#function>
<#function worst findings>
    <#local rated = findings?filter(finding -> finding.rated)>
    <#if !rated?has_content><#return " The databases state no severity for " + pick(findings?size, "it.", "them.")></#if>
    <#local level = rated?first.severity?lower_case>
    <#if rated?size < findings?size><#return " The highest severity stated by the databases is " + level + "."></#if>
    <#return pick(findings?size, " Its severity is ", " The most severe one is rated ") + level + ".">
</#function>
<#macro quote text>
____
${adoc.verbatim(text)}
____
</#macro>
<#-- Several components as a table inside an item. A single one stays in the sentence. -->
<#macro components items>
+
[cols="3,1",options="header"]
|===
| Component | Version
<#list items as component>
| ${reference(component, [component])} | ${versionOf(component)}
</#list>
|===
</#macro>
<#macro grid caption items pages=false groups=false>
.${caption}
[cols="8,3,5<#if groups>,3</#if>",options="header"]
|===
| Component | Version | License<#if groups> | Group</#if>
<#list items as component>
| ${reference(component, [component])} | <#if pages && component.page?has_content>${component.page}[${versionOf(component)}^]<#else>${versionOf(component)}</#if> | ${licenseOf(component)}<#if groups> | ${groupLabel(component.group)}</#if>
</#list>
|===
</#macro>
<#macro figure anchor caption name description>
[[${anchor}]]
.${caption}
image::.adocent/resources/visuals/${name}.svg["${description?replace("\"", "&#34;")}",pdfwidth=100%]
</#macro>
