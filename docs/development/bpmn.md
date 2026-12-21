# BPMN core modeling

Version 3.4.0 adds seven dedicated MCP tools and optional `/api/v1/bpmn`
routes. SysML/UML tools remain unchanged. No CBM jars are redistributed or
required to compile/start the bridge. The optional Cameo Business Modeler
runtime and a loaded **BPMN2 Profile** are required for BPMN operations.

The contract was checked against the public classes/constants in `cbm_api.jar`
and the BPMN2 Profile supplied with MagicDraw 2024x Refresh2. The generated
`BPMN2Profile` class is in the CBM plugin's `lib` jar, not `cbm_api.jar`.
Definitions live in nested UML Profiles; lookup is restricted to that profile
tree rather than resolving potentially ambiguous stereotype names globally.
Support is **SDK-checked, not live-qualified**. Neither 2022x BPMN behavior nor
license-dependent execution is claimed as qualified.

## Tools and routes

| MCP tool | HTTP route | Purpose |
|---|---|---|
| `cameo_get_bpmn_capabilities` | GET `/bpmn/capabilities` | Runtime/profile/type/diagram discovery, active `projectId` |
| `cameo_query_bpmn_elements` | POST `/bpmn/query` | Scoped, paged queries, including derived stereotypes |
| `cameo_get_bpmn_element` | POST `/bpmn/inspect` | Native element data, BPMN types/tags, membership and endpoints |
| `cameo_create_bpmn_element` | POST `/bpmn/elements` | Guarded creation using profile metaclasses |
| `cameo_update_bpmn_element` | POST `/bpmn/update` | Guarded name/lane-membership edits |
| `cameo_create_bpmn_flow` | POST `/bpmn/flows` | Guarded sequence/message flows |
| `cameo_create_bpmn_diagram` | POST `/bpmn/diagrams` | Guarded creation of installed native BPMN diagrams |

Routes above have the `/api/v1` prefix. Python tools use snake_case arguments;
HTTP bodies use camelCase. All routes except capabilities require an open
project and loaded profile. Capability discovery works without a project and
reports unavailable optional APIs explicitly.

The core creation catalog includes:

- BPMNProcess and Collaboration (`Activity`).
- Task, UserTask, ManualTask, ScriptTask, BusinessRuleTask (`OpaqueAction`);
  ServiceTask and SendTask (`CallOperationAction`); ReceiveTask
  (`AcceptEventAction`); CallActivity (`CallBehaviorAction`).
- SubProcess (`StructuredActivityNode`), StartEvent (`InitialNode`), EndEvent
  (`ActivityFinalNode`), IntermediateCatchEvent/BoundaryEvent
  (`AcceptEventAction`), IntermediateThrowEvent (`SendObjectAction`).
- ExclusiveGateway (`DecisionNode`), ParallelGateway, InclusiveGateway,
  ComplexGateway and EventBasedGateway (`ForkNode` by default).
  `gatewayDirection=Converging` uses `JoinNode` for parallel/inclusive/complex
  gateways; other accepted directions are `Diverging`, `Mixed`, `Unspecified`.
- Participant (`Property`), Pool and Lane (`ActivityPartition`).
- SequenceFlow (`ControlFlow`) and MessageFlow (`InformationFlow`).

Capabilities distinguish the core creation catalog from the complete installed
stereotype list. Queries accept any stereotype name from that list. Advanced
event definitions, task properties and other tags can be inspected/edited with
the existing specification and tagged-value tools. Those generic tools retain
their existing write semantics; the BPMN preview gates do not retrofit them.
The five generic event families are abstract stereotypes. Creation applies a
concrete variant from `eventTypes` in capabilities: StartEvent/EndEvent default
to NoneStartEvent/NoneEndEvent, and IntermediateCatchEvent defaults to
NoneIntermediateEvent. IntermediateThrowEvent and BoundaryEvent require an
explicit `eventType` (Python `event_type`), e.g. MessageThrowIntermediateEvent
or TimerBoundaryEvent. The preview reports the resolved `appliedStereotype`.
Timer conditions, referenced messages/signals and other event property values
still need configuration; choosing a variant does not supply these values.

## Ownership and membership

Processes and collaborations require an ordinary package owner. Tasks, events,
gateways, call activities and subprocesses require a BPMN process/subprocess
owner. `CallActivity` requires `behaviorId` referencing a BPMNProcess.
`BoundaryEvent` requires `attachedToId` referencing a BPMN activity in the same
container and a concrete `eventType`.

Pools and participants belong to a Collaboration. A Pool creates a companion
Participant property, represents it, and optionally sets its `processRef` using
`processId`; the response includes both real IDs. Without `processId` this is
a black-box participant. A standalone Participant can also be created.
Lanes belong to a process, subprocess, Pool, or Lane. Use `partitionIds` on
node creation/update to assign lanes; nodes are not owned by lanes. Lane
membership must resolve to the node's BPMN process. An empty array on update
clears membership.

SequenceFlow must remain within one immediate process/subprocess container;
it cannot leave an EndEvent or enter a StartEvent/BoundaryEvent. MessageFlow
belongs to a Collaboration and must connect different participants in it.
Pool endpoints resolve to their represented Participant properties. Activity/
event endpoints must resolve to exactly one participant through `processRef`;
gateways are not accepted as message endpoints. If a process is referenced
by several participants, use explicit Pool/Participant endpoints.

Native diagram types are discovered from Cameo's creatable registry:
`BPMN Process Diagram`, `BPMN Collaboration Diagram`,
`BPMN Choreography Diagram`, `BPMN Conversation Diagram`.
Process diagrams require a BPMNProcess/SubProcess owner; collaboration diagrams
require a Collaboration owner. Other types require a Namespace and remain
subject to Cameo's native ownership checks. Choreography/conversation element
creation is outside the core catalog.

## Write safety

Every BPMN mutation requires the active `projectId` returned by discovery.
`dryRun` defaults to `true`; `allowWrite` defaults to `false`. A preview validates
references, ownership, profile availability and supported fields, but creates
no model element, presentation, or editing session. Apply requires boolean
`dryRun:false` **and** `allowWrite:true`.

Owners/modified elements must be editable primary-project elements, and
BPMN2 Profile must already be applied to their package or an ancestor.
Referenced model elements must also belong to the primary project. The bridge
never loads/applies profiles, joins existing editing sessions, opens diagrams,
executes scripts, or saves as a side effect of these routes.

Each apply revalidates the request and owns one EDT model transaction, cancelled
on failure. Native setters/stereotype application and key references are checked
before commit. A preview is not a stored/hash-bound creation plan: model changes
between preview and apply are revalidated, not fingerprint-locked. For these
single-operation routes, `projectId` is the project/session identity check.
Do not automatically retry writes after timeouts; the EDT may still complete.
Inspect native IDs/model state first. These routes do not provide durable
at-most-once receipts like `/creation`.

## Example

1. Load/apply BPMN2 Profile in Cameo and choose an existing package.
2. Discover `projectId` with `cameo_get_bpmn_capabilities`.
3. Preview `cameo_create_bpmn_element(project_id=..., type="BPMNProcess",
   name="Order handling", owner_id=...)`.
4. After approval, repeat with `dry_run=False, allow_write=True`.
5. Using the returned ID, preview/apply StartEvent, Task and EndEvent creation.
6. Preview/apply two SequenceFlows with the process as owner and the node IDs
   as endpoints.
7. Preview/apply `cameo_create_bpmn_diagram` with
   `type="BPMN Process Diagram"` and the process ID as owner.
8. Reuse `cameo_add_to_diagram`, `cameo_add_diagram_paths`,
   `cameo_auto_layout`, shape/property inspection and image export. These
   generic presentation operations retain their existing transaction behavior.

Use the existing native validation capability/suite discovery and validation
tools to find/run installed BPMN validation suites. The bridge's core checks
are not a complete BPMN semantic validator. BPMN XML import/export, execution,
simulation and methodology recipes are outside this extension.

## Offline validation

Run Python tests with `python -m pytest tests\test_bpmn.py tests\test_client.py
tests\test_server.py` from `mcp-server`.

Run Java tests from the repository root with:

```powershell
.\plugin\gradlew.bat -p plugin test --tests '*Bpmn*' --tests '*BridgeCapabilitiesTest' sdkLinkageSmoke --console=plain -PcameoHome='D:\MD\MagicDraw-2024Refresh2' -Pjdk17Home='<JDK17_HOME>'
```

`BpmnSdkProfileTest` checks the installed profile's stereotype/metaclass/tag
contract without initializing Cameo. It is explicitly skipped when the optional
profile is absent. SDK linkage verifies the bridge without linking CBM classes.
Offline validation does not install/restart the plugin or mutate a running model.
Live qualification must be separately authorized against a disposable project,
including pool/participant rendering, lane membership, flow constraints,
rollback, Undo, and installed native validation.
