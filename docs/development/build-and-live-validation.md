# Build And Live Validation

This repo is commonly used from Windows against a local CATIA Magic install at `D:\DevTools\CatiaMagic`.

The build defaults to 2024x; see the release guide for the additional 2022x
target, target-isolated outputs, and required Java 11 validation. Live installation
and model tests require an explicitly authorized session.

## Java Build

For installer ZIP packaging and GitHub publication, use the
[plugin release guide](plugin-releases.md). Build and publication are
separate from deployment and live model validation below; deployment requires
an explicit installation task.

From `Z:\cameo-mcp-bridge\plugin`:

```powershell
cmd.exe /c gradlew.bat test -PcameoHome=D:/DevTools/CatiaMagic -Pjdk17Home=D:/DevTools/jdk17/jdk-17.0.18+8
```

Use the explicit JDK 17 path. The machine default `java` may not be compatible with the plugin build.

## Python Tests

From `Z:\cameo-mcp-bridge\mcp-server`:

```powershell
py -3 -m pytest tests\test_client.py tests\test_server.py
```

## Deploy

From `Z:\cameo-mcp-bridge\plugin`:

```powershell
cmd.exe /c gradlew.bat deploy -PcameoHome=D:/DevTools/CatiaMagic -Pjdk17Home=D:/DevTools/jdk17/jdk-17.0.18+8
```

Restart CATIA Magic after deploying. Do not trust newly added endpoints until `/api/v1/status` and `/api/v1/capabilities` report the rebuilt plugin.

The deploy task removes stale `cameo-mcp-bridge-*.jar` files from the installed plugin directory before copying the current jar. If CATIA Magic is still running, the current jar may be locked; close CATIA, rerun deploy, then reopen CATIA. When redeploying without a version bump, also verify the CATIA `javaw.exe` start time is later than the installed jar `LastWriteTime`; `/api/v1/status` can still report the same plugin version while the process is running older in-memory bytecode.

## Autopilot Route Surface Smoke Test

After CATIA Magic is restarted and a project is open, from `Z:\cameo-mcp-bridge\mcp-server`:

```powershell
py -3 scripts\live_validate_autopilot_route_surface.py --base-url http://127.0.0.1:18740/api/v1 --timestamped --require-open-project
```

The script writes:

```text
validation-output/autopilot-route-surface/<timestamp>/
  manifest.json
  route-surface.json
  summary.md
```

Optional-product routes should return structured unsupported/probing payloads when the relevant CATIA plugin is not installed. Treat bridge crashes, unstructured errors, or missing capability responses as failures.

## Goal-Specific Live Checks

### Native Documentation regression

Documentation uses `com.nomagic.magicdraw.uml2.Elements.getComment` and
`Elements.setComment`, never concatenated owned UML Comments. All writes remain
inside undoable bridge model sessions. Ordinary Comments are not migrated,
converted, overwritten, or deleted. Existing native Documentation is updated in
place. Non-empty Documentation is returned in `documentation`; when native
Documentation is empty, the field is omitted as before. Native read/write failures
are surfaced rather than falling back to ordinary Comments.

On element creation/modification and specification REST routes, omission leaves
Documentation unchanged; an explicit `""` or JSON `null` clears it using the
native API, which can remove the Documentation Comment. Clearing an absent field
is safe. Whitespace-only strings are stored without trimming. Python/MCP
`create_element` and `modify_element` omit `None` for backwards compatibility;
use `documentation=""` to clear, or `set_specification` with
`properties={"documentation": None}`. In specification writes, `documentation`
always refers to the native field, even if an applied stereotype has a tag with
that name.

Requirements import treats `text` (with legacy `description` fallback) as the
requirement stereotype's Text tag, and `documentation` exclusively as native
Documentation. Text alone does not create Documentation or an ordinary Comment;
Documentation alone does not populate Text. A requirement stereotype must be
available. Existing elements are not migrated by this create-only import.

After an explicitly authorized deployment/restart, open a **local disposable
SysML project** (with the requirement stereotype available), then run from
`mcp-server`:

```powershell
.\.venv\Scripts\python.exe scripts\live_validate_documentation.py --allow-write --project-name "Documentation regression"
```

This opt-in suite checks ordinary Comments alone, creation, native-seeded and
bridge-created Documentation, both update routes, omission, empty/null clearing
(including already-absent Documentation), and independent requirement Text and
Documentation. It compares bridge reads with native `Elements.getComment`,
Documentation Comment identity, and ordinary Comment IDs/bodies/owners/annotation
targets. Where installed, it also checks Report Wizard's
`ElementHelper.getProperty(element, "documentation")`, the native property
resolver for `$element.documentation`; this is not a rendered report test.
Missing Report Wizard is recorded explicitly in the JSON evidence; resolver
failures and mismatches fail the suite.

The script requires the exact project name and explicit write authorization,
creates only a disposable package, deletes it in `finally`, and never saves or
deploys the plugin. A project change prevents cleanup in the wrong project.
Create/delete operations still affect undo history and may mark the disposable
project dirty. Do not run this as an ordinary unit/build check.

### Promoted routes

After the 2026-05-04 Autopilot patch is deployed and CATIA Magic is restarted, validate the promoted routes with the open project:

```powershell
$base = 'http://127.0.0.1:18740/api/v1'
Invoke-RestMethod "$base/reports/templates"
Invoke-RestMethod "$base/reports/generate" -Method Post -ContentType 'application/json' -Body (@{
  templateName = 'Use Case (Simple)'
  outputPath = 'Z:\cameo-mcp-bridge\mcp-server\validation-output\goal-live\report-endpoint-proof.docx'
  format = 'docx'
  recursive = $true
  displayInViewer = $false
  allowWrite = $true
} | ConvertTo-Json)
```

For requirements apply, create a disposable package first, target that package, and keep `dryRun=true` until the preview payload is correct. A write requires both `dryRun=false` and `allowWrite=true`. Native ReqIF stays gated until a sample ReqIF roundtrip is captured.

After previewing, prove JSON/CSV apply/export only against that disposable package:

```powershell
$applyBody = @{
  format = 'json'
  dryRun = $false
  allowWrite = $true
  targetPackageId = '<disposable-package-id>'
  requirements = @(
    @{ externalId = 'MCP-REQ-001'; name = 'Roundtrip proof requirement A'; text = 'Disposable proof row.' }
  )
} | ConvertTo-Json -Depth 20
Invoke-RestMethod "$base/import-export/requirements/apply" -Method Post -ContentType 'application/json' -Body $applyBody

Invoke-RestMethod "$base/import-export/requirements/export" -Method Post -ContentType 'application/json' -Body (@{
  format = 'json'
  rootId = '<disposable-package-id>'
  limit = 50
} | ConvertTo-Json)
```

Expected proof shape: dry run reports no write, `dryRun=false` without `allowWrite=true` returns `403`, the explicit write creates the expected Requirement elements, scoped export returns only those Requirement elements, and the disposable package is deleted afterward. CATIA may mark the project dirty after create/delete validation because the undo stack changed; do not save that state unless the model owner explicitly wants it.
