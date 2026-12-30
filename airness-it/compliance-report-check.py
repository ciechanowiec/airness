"""Judge installed report output against the fixture's own commit and resolved tool override."""

import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

PAIR_SIZE = 2
SHORT_COMMIT = 12

root = Path(sys.argv[1])
directory = root / "target/compliance"
files = sorted(directory.iterdir())
if len(files) != PAIR_SIZE or {file.suffix for file in files} != {".html", ".pdf"}:
    raise SystemExit("Expected exactly one HTML/PDF report pair")
html_file = next(file for file in files if file.suffix == ".html")
pdf_file = next(file for file in files if file.suffix == ".pdf")
if html_file.stem != pdf_file.stem or not pdf_file.read_bytes().startswith(b"%PDF-"):
    raise SystemExit("The report pair is incomplete or the PDF is not a PDF")
html = html_file.read_text(encoding="utf-8")
match = re.search(r'<script type="application/json" id="report-data">(.*?)</script>', html, re.S)
if match is None:
    raise SystemExit("The offline report has no embedded downloads")
downloads = json.loads(match.group(1))
sbom = json.loads(downloads["sbom"])
if sys.argv[2] == "patched":
    names = {component["name"] for component in sbom["components"]}
    if not {"consumer", "report-first", "report-second"}.issubset(names):
        raise SystemExit("The parallel report omitted a reactor module")
    if any((root / module / "target/compliance").exists() for module in ("report-first", "report-second")):
        raise SystemExit("A reactor module published an extra report pair")
    tools = [component for component in sbom["components"] if component.get("name") == "log4j-core"]
    if not any(component["version"] == "2.26.1" and component.get("licenses") for component in tools):
        raise SystemExit("The evaluated plugin override or its declared license is missing")
    if any(component["version"] == "2.14.1" for component in tools):
        raise SystemExit("The report retained a replaced tool version")
    if '"Build"' not in downloads["csv"] or "log4j-core" not in downloads["csv"]:
        raise SystemExit("The CSV lost the tool's Maven use")
if sys.argv[2] == "mixed":
    components = sbom["components"]
    references = {component.get("bom-ref") for component in components}
    purls = {component.get("purl", "") for component in components}
    if f"pkg:npm/%40airness/node@{sys.argv[3]}" not in purls:
        raise SystemExit("The SBOM omits the npm packages of the TypeScript module")
    if "pkg:npm/fixture-library" not in references:
        raise SystemExit("The SBOM omits the node project the npm packages belong to")
    if not any(purl.startswith("pkg:generic/toolchain/node@") for purl in purls) or not any(
        purl.startswith("pkg:npm/%40pnpm/exe.") for purl in purls
    ):
        raise SystemExit("The SBOM omits the pinned Node and pnpm")
    for tool in ("openjdk", "maven"):
        listed = [entry for entry in components if entry.get("purl", "").startswith(f"pkg:generic/toolchain/{tool}@")]
        if len(listed) != 1 or not listed[0].get("hashes") or not listed[0].get("licenses"):
            raise SystemExit(f"The SBOM does not list the {tool} of the toolchain once, with its checksum and license")
    if not {"consumer", "report-first", "report-web"}.issubset({component["name"] for component in components}):
        raise SystemExit("The SBOM lost a Maven module of the reactor")
    if len(references) != len(components):
        raise SystemExit("A component is listed twice in the merged SBOM")
    edges = {entry["ref"]: entry["dependsOn"] for entry in sbom["dependencies"]}
    web = [ref for ref in edges if ref.startswith("org.sample:report-web:")]
    if not web or "pkg:npm/fixture-library" not in edges[web[0]]:
        raise SystemExit("The graph does not join the TypeScript module to its node project")
    if "api.osv.dev/v1/querybatch" not in html:
        raise SystemExit("The report does not name the database the npm packages were looked up in")
    if "no scanner has read them" in html:
        raise SystemExit("The report still calls the scanned npm packages unscanned")
    if 'data-inventory="inventory-npm"' not in html or "looked up in OSV, an open vulnerability database" not in html:
        raise SystemExit("The report lists no npm inventory, or does not say how the npm packages were scanned")
    npm_rows = [line for line in downloads["csv"].splitlines() if line.startswith('"pkg:npm/')]
    tool_rows = [line for line in npm_rows if line.startswith('"pkg:npm/%40pnpm/exe.')]
    package_rows = [line for line in npm_rows if line not in tool_rows]
    if not package_rows or not all('"Production"' in line or '"Development"' in line for line in package_rows):
        raise SystemExit("An npm package is listed without saying whether the product ships it")
    if not tool_rows or not all('"Build"' in line for line in tool_rows):
        raise SystemExit("The pinned pnpm is not listed as a build tool")
    if (root / "report-web/target/compliance").exists():
        raise SystemExit("The TypeScript module published a report of its own")
    print("One SBOM merges the Maven and npm evidence and the pinned toolchain, with one graph")
    sys.exit(0)
commit = subprocess.run(["git", "-C", str(root), "rev-parse", "HEAD"], check=True, capture_output=True, text=True).stdout.strip()
if commit not in html or commit[:SHORT_COMMIT] not in html_file.name:
    raise SystemExit("The report does not identify its source commit")
if hashlib.sha256(downloads["sbom"].encode("utf-8")).hexdigest() not in html:
    raise SystemExit("The embedded SBOM differs from the digest printed beside it")
if "Draft: not release evidence" not in html or "reported problems without failing on them" not in html:
    raise SystemExit("The report-only invocation is presented as release evidence")
verdict_match = re.search(r'<ul class="statements verdict">(.*?)</ul>', html, re.S)
verdict = verdict_match.group(1) if verdict_match else ""
if not verdict or re.search("compliant", verdict, re.I):
    raise SystemExit("The report opens without its verdict statements, or calls the project compliant")
if ("satisfy the policy this report states" in html) != ('<li class="fail">' in verdict):
    raise SystemExit("The draft banner and the verdict disagree about the policy")
if html.find('class="statements verdict"') > html.find('id="toc"'):
    raise SystemExit("The verdict does not precede the contents")
if "Every production artifact version ships a license file." in html and "No production dependency ships" in html:
    raise SystemExit("The notices section contradicts itself")
if "p{margin:0 0 .9em;text-align:justify" not in html:
    raise SystemExit("The report does not justify its prose")
if re.search(r'<(?:script|link)[^>]+(?:src|href)="https?://', html):
    raise SystemExit("The report loads an external script or stylesheet")
print("HTML/PDF pair, inventory, licensing, source identity, verdict, draft status and embedded hashes passed")
