# Build and publish target-specific plugin ZIPs

The 3.4.0 source includes optional [BPMN core modeling](bpmn.md) and can start a separate loopback browser listener, normally on
port 18741. Ensure the configured native and browser ports are distinct and
available before startup. Native Python clients must match plugin 3.4.0. Keep
qualified previous ZIPs for rollback. See [browser-service configuration](browser-service.md).

Run these commands from the repository root. The current release is
[3.3.1 for 2022x and 2024x](https://github.com/Open-MBEE/cameo-mcp-bridge/releases/tag/v3.3.1),
with the paired browser service and native approval dialogs. Previous releases
remain available for rollback.
Keep the target (`2024x` or `2022x`) in downloadable filenames and release titles.
2024x remains the default. The published 3.1.0 release passed basic live
read-only smoke on both targets. Native dialogs and guarded writes require target-specific live acceptance
before release. See the [bridge validation record](browser-service-validation.md).

## Prerequisites and source

Use a Java 17 JDK, the checked-in Gradle wrapper, and a licensed Cameo/CATIA
Magic 2024x SDK installation. Gradle needs the installation's `lib/` and
required plugin API JARs. It may download Gradle on first use. Publishing needs
GitHub CLI (`gh`), `gh auth login`, and release write access to the target repo.
The proprietary SDK is compile-only and must not be distributed in the ZIP.

Before a new release, commit and push its source and documentation. Check
`git status --short`, `git remote -v`, and `git rev-parse HEAD`. Align versions in
`plugin/build.gradle`, `plugin/plugin.xml`, `plugin/resource-descriptor.xml`,
`plugin/src/com/claude/cameo/bridge/util/BridgeCapabilities.java`,
`mcp-server/pyproject.toml`, and `mcp-server/cameo_mcp/client.py`.
Update the resource version integers/date and installation JAR paths too.
The Python client requires the matching plugin version; a platform suffix in
the ZIP filename does not replace that compatibility check.

Version 3.0.0 is already published. Use a new version for subsequent code
changes, including the System Options port setting; do not replace the existing
2024x asset or move its tag.

## Build and verify

PowerShell (adjust the JDK path to an installed JDK 17):

```powershell
$env:JAVA_HOME = 'C:/path/to/jdk-17'
& ./plugin/gradlew.bat -p plugin clean test packagePlugin '-PcameoHome=C:/Program Files/MSOSA2024xR2' "-Pjdk17Home=$env:JAVA_HOME" --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Plugin build or tests failed' }
```

On Linux/macOS, from `plugin/`, use `./gradlew clean test packagePlugin`
with the same properties and platform-appropriate paths. Java executable
selection is platform-neutral. Set `JAVA_HOME` to JDK 17 for Gradle and optionally
pass `-Pjdk17Home` for the compiler and `-PtestJavaHome` for the test JVM.

The 3.4.0 output is `plugin/build/2024x/cameo-mcp-bridge-3.4.0-2024x.zip`.
`assemblePlugin` only prepares a directory; `packagePlugin` creates the
Resource/Plugin Manager installer. Build/test/package do not deploy the plugin.
Do not run `deploy`, `install.sh`, restart Cameo, or mutate a model as a side
effect of release validation.

Check `plugin/build/2024x/reports/tests/test/index.html` for passing tests. List and
extract the ZIP into a temporary directory; it must contain:

```text
data/resourcemanager/MDR_Plugin_Cameo_MCP_Bridge_11974001_descriptor.xml
plugins/com.claude.cameo.bridge/plugin.xml
plugins/com.claude.cameo.bridge/cameo-mcp-bridge-3.4.0.jar
```

Verify every resource descriptor installation source exists in the ZIP, the
plugin descriptor names the packaged JAR, all version fields match, and the JAR
contains `com/claude/cameo/bridge/CameoMCPBridgePlugin.class`. Do not include Cameo
SDK classes/JARs. Record the checksum:

```powershell
Get-FileHash ./plugin/build/2024x/cameo-mcp-bridge-3.4.0-2024x.zip -Algorithm SHA256
```

The original 3.0.0 build passed 32 plugin tests against local 2024x R2 libraries.
Its SHA-256 is `9fa1b6a25b14b48f30f244344b34339c61552fd0624edb797a86f4bcc0aaa09f`.
This is a record of the published artifact; later builds may differ.
Compile/unit verification does not establish live runtime support.

## Additional 2022x build

The shared source also supports a 2022x build target. The
prior 3.1.0 artifact passed installation and basic read-only live tests on 2022x;
that evidence does not qualify every new 3.3.x browser path. Native
export and guarded-write workflows remain experimental pending separate live
qualification; unit tests and basic smoke checks do not qualify those workflows.
The new 3.4.0 BPMN surface has only been SDK-checked on 2024x Refresh2; do not
infer 2022x BPMN qualification from older builds.

From the repository root in PowerShell:

```powershell
$env:JAVA_HOME = 'C:/path/to/jdk-17'
& ./plugin/gradlew.bat -p plugin clean test packagePlugin sdkLinkageSmoke '-PcameoTarget=2022x' '-PcameoHome=C:/Program Files/Magic Systems of Systems Architect' "-Pjdk17Home=$env:JAVA_HOME" --console=plain
if ($LASTEXITCODE -ne 0) { throw '2022x validation failed' }
py -3 scripts/verify_plugin_zip.py plugin/build/2022x/cameo-mcp-bridge-3.4.0-2022x.zip --target 2022x
```

Gradle and compilation run on JDK 17, with `--release 11` for the 2022x target.
Tests and the linkage probe run on the SDK's bundled `jre` (Java 11). Supply
`-PtestJavaHome=/path/to/java11` if that runtime is not present. The test suite
checks the actual Java feature version, not just the compiler flag. The SDK's
own Gson is used (2.2.4 on the tested 2022x install); it is never bundled.
Hamcrest 1.3 is a test-only dependency downloaded from Maven Central on first use.

The ZIP is `plugin/build/2022x/cameo-mcp-bridge-3.4.0-2022x.zip`, and the test report
is `plugin/build/2022x/reports/tests/test/index.html`. Build target names and SDK
descriptor versions are validated before compilation. Generated descriptors use
2022x plugin dependencies and `mdVersionMin=mdVersionMax=2022x`; installation on
refresh/hotfix variants still needs live Resource Manager verification. The
2022x plugin also refuses to start on a non-2022x exporter version.

Always run the 2024x regression gate after shared-source changes:

```powershell
& ./plugin/gradlew.bat -p plugin clean test packagePlugin sdkLinkageSmoke '-PcameoTarget=2024x' '-PcameoHome=C:/Program Files/MSOSA2024xR2' "-Pjdk17Home=$env:JAVA_HOME" --console=plain
if ($LASTEXITCODE -ne 0) { throw '2024x regression gate failed' }
py -3 scripts/verify_plugin_zip.py plugin/build/2024x/cameo-mcp-bridge-3.4.0-2024x.zip --target 2024x
```

Outputs (including `clean`) are isolated under `plugin/build/<target>/`. Existing
archives directly under `plugin/build/` are historical builds, not current
outputs. `sdkLinkageSmoke` resolves bridge class signatures, checks the table
wait API and the after-startup activity API using installed SDK libraries without
initializing Cameo or a project. The ZIP verifier checks target descriptors,
every class's Java bytecode level, embedded build metadata, installer paths,
absence of foreign dependency classes/JARs, and prints SHA-256.

Both target builds use bridge version 3.4.0 and the same Python client contract.
Capabilities add `cameoTarget`, `targetJavaRelease`, `runtimeJavaVersion`,
`platformQualification`, and `platformLimitations`. Matching older 2024x builds
without the additive fields remain accepted. Unknown target names are refused.
On 2022x, table responses report `cellValuesLoadWaitSupported=false` and warn
that values may still be loading; read again after the table loads. The 2024x
wait behavior is retained. Both variants retain the listening-port option.

Do not replace the installed working 2024x build or overwrite its existing
release asset to qualify 2022x. Publish one release with separate target ZIPs and record both build evidence
and the remaining qualification limits. See the
[compatibility plan](../plans/2022x-plugin-support.md) for further live checks.

## Publish a new release

The following example shows the 3.4.0 publication workflow. For a later release,
set the version to the new version already committed and built; never replace
the existing release or move its tag. Prepare a Markdown notes file with
changes, supported platform, matching Python version, source SHA, checksum,
test results, and any live-validation limitations.

```powershell
$repo = 'Open-MBEE/cameo-mcp-bridge'
$version = '3.4.0'
$tag = "v$version"
$assets = @(
    "plugin/build/2024x/cameo-mcp-bridge-$version-2024x.zip",
    "plugin/build/2022x/cameo-mcp-bridge-$version-2022x.zip"
)
$commit = git rev-parse HEAD
gh auth status
git tag -a $tag $commit -m "Cameo MCP Bridge $version for 2022x and 2024x"
git push origin $tag
gh release create $tag @assets --repo $repo --verify-tag --draft --title "Cameo MCP Bridge $version for 2022x and 2024x" --notes-file ./release-notes.md
gh release view $tag --repo $repo --json name,isDraft,tagName,assets,url
```

Stop if any command fails. Verify the draft's source tag, asset name, size, and
release notes before publishing:

```powershell
gh release edit $tag --repo $repo --draft=false
gh release view $tag --repo $repo --json name,isDraft,tagName,assets,url
gh release download $tag --repo $repo --pattern "cameo-mcp-bridge-$version-2024x.zip" --dir ./tmp/release-download
Get-FileHash "./tmp/release-download/cameo-mcp-bridge-$version-2024x.zip" -Algorithm SHA256
```

Compare the downloaded checksum with the local asset. Attach both target-specific installer ZIPs
as release assets; GitHub's automatic source archives are not plugin installers.
If `gh` is unavailable, use GitHub's Releases page to create a draft from the
same source tag, attach the ZIP, verify it, and publish.

Command references: [GitHub release create](https://cli.github.com/manual/gh_release_create),
[release edit](https://cli.github.com/manual/gh_release_edit), and
[managing releases](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository).
