package com.claude.cameo.bridge.handlers;

import com.claude.cameo.bridge.HttpBridgeServer;
import com.claude.cameo.bridge.util.*;
import com.google.gson.*;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.core.ProjectUtilities;
import com.nomagic.magicdraw.openapi.uml.ModelElementsManager;
import com.nomagic.magicdraw.openapi.uml.SessionManager;
import com.nomagic.magicdraw.uml.DiagramType;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.*;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Package;
import com.nomagic.uml2.ext.magicdraw.mdprofiles.Profile;
import com.nomagic.uml2.ext.magicdraw.mdprofiles.Stereotype;
import com.nomagic.uml2.ext.magicdraw.activities.mdfundamentalactivities.*;
import com.nomagic.uml2.ext.magicdraw.activities.mdbasicactivities.ActivityEdge;
import com.nomagic.uml2.ext.magicdraw.activities.mdstructuredactivities.StructuredActivityNode;
import com.nomagic.uml2.ext.magicdraw.activities.mdintermediateactivities.ActivityPartition;
import com.nomagic.uml2.ext.magicdraw.actions.mdbasicactions.CallBehaviorAction;
import com.nomagic.uml2.ext.magicdraw.auxiliaryconstructs.mdinformationflows.InformationFlow;
import com.nomagic.uml2.ext.jmi.helpers.StereotypesHelper;
import com.sun.net.httpserver.*;
import org.eclipse.emf.ecore.EObject;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Optional BPMN integration: no CBM class is linked when the bridge loads. */
public final class BpmnHandler implements HttpHandler {
    private static final Logger LOG = Logger.getLogger(BpmnHandler.class.getName());
    private static final String PREFIX = "/api/v1/bpmn/";

    @Override public void handle(HttpExchange exchange) throws java.io.IOException {
        try {
            String route = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (route.equals(PREFIX + "capabilities") && method.equals("GET")) {
                HttpBridgeServer.sendJson(exchange, 200, capabilities());
                return;
            }
            String operation = route.startsWith(PREFIX) ? route.substring(PREFIX.length()) : "";
            if (!Set.of("query", "inspect", "elements", "flows", "diagrams", "update").contains(operation)) {
                HttpBridgeServer.sendError(exchange, 404, "NOT_FOUND", "Unknown BPMN endpoint");
                return;
            }
            if (!method.equals("POST")) {
                HttpBridgeServer.sendError(exchange, 405, "METHOD_NOT_ALLOWED", "Use POST");
                return;
            }
            byte[] bytes = exchange.getRequestBody().readNBytes(65537);
            if (bytes.length > 65536) throw new IllegalArgumentException("BPMN request exceeds 64 KiB");
            JsonElement parsed = new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) throw new IllegalArgumentException("BPMN request must be a JSON object");
            JsonObject body = parsed.getAsJsonObject();
            boolean read = operation.equals("query") || operation.equals("inspect");
            boolean dryRun = read || BpmnContract.dryRun(body);
            JsonObject result = dryRun
                    ? EdtDispatcher.readOnEdt("Inspect/preview BPMN", p -> execute(p, operation, body, true), 30)
                    : EdtDispatcher.write("MCP BPMN " + operation, p -> execute(p, operation, body, false));
            HttpBridgeServer.sendJson(exchange, 200, result);
        } catch (Exception error) {
            Throwable cause = error;
            while (cause.getCause() != null) cause = cause.getCause();
            LOG.log(Level.WARNING, "BPMN request failed", error);
            int status = cause instanceof IllegalArgumentException || cause instanceof JsonParseException ? 400
                    : cause instanceof IllegalStateException ? 409 : 500;
            HttpBridgeServer.sendError(exchange, status, "BPMN_REFUSED", String.valueOf(cause.getMessage()));
        }
    }

    private static JsonObject capabilities() {
        JsonObject result = OptionalCapabilitySupport.baseCapabilities("bpmn", "optional");
        JsonObject probe = OptionalCapabilitySupport.classProbe(
                "com.nomagic.magicdraw.cbm.BPMNHelper",
                "com.nomagic.magicdraw.cbm.profiles.BPMN2Profile");
        result.add("runtime", probe);
        Project project = Application.getInstance().getProject();
        Profile profile = project == null ? null : StereotypesHelper.getProfile(project, BpmnContract.PROFILE);
        result.addProperty("available", probe.get("allFound").getAsBoolean());
        result.addProperty("profileLoaded", profile != null);
        result.addProperty("profileName", BpmnContract.PROFILE);
        if (project != null) result.addProperty("projectId", ProjectIdentity.token(project));
        Map<String, Stereotype> stereotypes = profile == null ? Collections.emptyMap() : profileStereotypes(profile);
        JsonArray types = BpmnContract.catalog();
        for (JsonElement value : types) {
            JsonObject row = value.getAsJsonObject();
            Stereotype stereotype = stereotypes.get(row.get("type").getAsString());
            row.addProperty("available", stereotype != null);
            if (stereotype != null) row.addProperty("stereotypeId", stereotype.getID());
            if (row.has("eventTypes")) {
                JsonArray installed = new JsonArray();
                for (JsonElement name : row.getAsJsonArray("eventTypes"))
                    if (stereotypes.containsKey(name.getAsString())) installed.add(name);
                row.add("eventTypes", installed);
            }
        }
        result.add("types", types);
        JsonArray definitions = new JsonArray();
        for (String name : new TreeSet<>(stereotypes.keySet())) {
            JsonObject row = new JsonObject();
            row.addProperty("name", name);
            row.addProperty("stereotypeId", stereotypes.get(name).getID());
            row.addProperty("qualifiedName", stereotypes.get(name).getQualifiedName());
            definitions.add(row);
        }
        result.add("stereotypes", definitions);
        JsonArray diagrams = new JsonArray();
        for (String type : new TreeSet<>(BpmnContract.DIAGRAMS)) {
            JsonObject row = new JsonObject();
            row.addProperty("type", type);
            row.addProperty("available", DiagramType.isCreatableDiagramType(type));
            diagrams.add(row);
        }
        result.add("diagramTypes", diagrams);
        result.addProperty("dryRunDefault", true);
        result.addProperty("requiresAllowWrite", true);
        result.addProperty("savesProject", false);
        result.addProperty("qualification", "SDK-checked; disposable live-project qualification required");
        result.addProperty("nextAction", "Load/apply BPMN2 Profile in Cameo; preview before authorizing writes");
        return result;
    }

    private static Map<String, Stereotype> profileStereotypes(Profile profile) {
        Map<String, Stereotype> result = new LinkedHashMap<>();
        Deque<Element> queue = new ArrayDeque<>(); queue.add(profile);
        int visited = 0;
        // BPMN2 organizes definitions into nested UML Profiles, not just Packages.
        while (!queue.isEmpty()) {
            Element element = queue.removeFirst();
            if (++visited > 20000) throw new IllegalStateException("BPMN profile exceeds discovery work bound");
            if (element instanceof Stereotype) {
                Stereotype stereotype = (Stereotype) element;
                if (result.put(stereotype.getName(), stereotype) != null)
                    throw new IllegalStateException("Ambiguous BPMN stereotype: " + stereotype.getName());
            } else if (element instanceof Package) queue.addAll(element.getOwnedElement());
        }
        return result;
    }

    private static JsonObject execute(Project project, String operation, JsonObject body, boolean dryRun) throws Exception {
        if (!OptionalCapabilitySupport.classProbe("com.nomagic.magicdraw.cbm.BPMNHelper",
                "com.nomagic.magicdraw.cbm.profiles.BPMN2Profile").get("allFound").getAsBoolean())
            throw new IllegalStateException("Cameo Business Modeler BPMN API is unavailable; inspect BPMN capabilities");
        Profile profile = StereotypesHelper.getProfile(project, BpmnContract.PROFILE);
        if (profile == null) throw new IllegalStateException("Load BPMN2 Profile in the active project first");
        Context context = new Context(project, profile);
        if (operation.equals("query")) return context.query(body);
        if (operation.equals("inspect")) {
            CameoCreationPlans.keys(body, "elementId");
            Element element = context.element(CameoCreationPlans.text(body, "elementId"));
            context.requireBpmn(element);
            return context.serialize(element);
        }
        if (!ProjectIdentity.token(project).equals(CameoCreationPlans.text(body, "projectId")))
            throw new IllegalStateException("Active project changed; discover BPMN capabilities again");
        if (Application.getInstance().getProject() != project)
            throw new IllegalStateException("Active project changed");
        if (dryRun && SessionManager.getInstance().isSessionCreated(project))
            throw new IllegalStateException("Finish the existing model session before previewing");
        switch (operation) {
            case "elements": return context.create(body, dryRun);
            case "flows": return context.flow(body, dryRun);
            case "diagrams": return context.diagram(body, dryRun);
            case "update": return context.update(body, dryRun);
            default: throw new IllegalArgumentException("Unknown BPMN operation");
        }
    }

    private static final class Context {
        private final Project project;
        private final Profile profile;
        private final Map<String, Stereotype> stereotypes;
        Context(Project project, Profile profile) {
            this.project = project; this.profile = profile;
            this.stereotypes = profileStereotypes(profile);
        }

        Element element(String id) {
            Object value = project.getElementByID(id);
            if (!(value instanceof Element)) throw new IllegalArgumentException("Element not found: " + id);
            return (Element) value;
        }
        Stereotype stereotype(String name) {
            Stereotype value = stereotypes.get(name);
            if (value == null) throw new IllegalStateException("BPMN stereotype unavailable: " + name);
            return value;
        }
        boolean is(Element element, String type) {
            Stereotype value = stereotypes.get(type);
            return value != null && StereotypesHelper.hasStereotypeOrDerived(element, value);
        }
        void requireBpmn(Element element) {
            for (Stereotype applied : StereotypesHelper.getStereotypes(element))
                if (stereotypes.containsValue(applied)) return;
            throw new IllegalArgumentException("Element is not from BPMN2 Profile: " + element.getID());
        }
        void primary(Element element) {
            if (ProjectUtilities.getProject((EObject) element) != project.getPrimaryProject())
                throw new IllegalArgumentException("BPMN writes require primary-project references");
        }
        void writable(Element element) {
            primary(element);
            if (!element.isEditable()) throw new IllegalArgumentException("BPMN owner/element is read-only");
            for (Element current = element; current != null; current = current.getOwner())
                if (current instanceof Package && StereotypesHelper.getAppliedProfiles((Package) current).contains(profile))
                    return;
            throw new IllegalStateException("Apply BPMN2 Profile to the owner package or ancestor first");
        }
        void apply(Element element, String type) {
            Stereotype stereotype = stereotype(type);
            if (!StereotypesHelper.canApplyStereotype(element, stereotype))
                throw new IllegalStateException("BPMN stereotype cannot be applied: " + type);
            StereotypesHelper.addStereotype(element, stereotype);
            if (!StereotypesHelper.hasStereotype(element, stereotype))
                throw new IllegalStateException("BPMN stereotype readback failed: " + type);
        }
        Element container(Element element) {
            for (Element current = element.getOwner(); current != null; current = current.getOwner())
                if (current instanceof StructuredActivityNode || current instanceof Activity) return current;
            return null;
        }
        Element process(Element element) {
            for (Element current = element; current != null; current = current.getOwner())
                if (current instanceof Activity && is(current, "BPMNProcess")) return current;
            return null;
        }
        boolean processContainer(Element owner) {
            return owner instanceof Activity && is(owner, "BPMNProcess")
                    || owner instanceof StructuredActivityNode && is(owner, "SubProcess");
        }
        JsonObject response(boolean dryRun, JsonObject body) {
            JsonObject result = new JsonObject();
            result.addProperty("dryRun", dryRun);
            result.addProperty("writePerformed", !dryRun);
            result.addProperty("saved", false);
            result.addProperty("projectId", ProjectIdentity.token(project));
            result.add("request", JsonCompat.copy(body));
            return result;
        }
        JsonObject serialize(Element element) {
            JsonObject result = ElementSerializer.toJson(element);
            JsonArray types = new JsonArray();
            for (String type : BpmnContract.TYPES.keySet())
                if (is(element, type)) types.add(JsonCompat.string(type));
            result.add("bpmnTypes", types);
            Element process = process(element);
            if (process != null) result.addProperty("processId", process.getID());
            if (element instanceof ActivityNode) {
                JsonArray partitions = new JsonArray();
                for (ActivityPartition partition : ((ActivityNode) element).getInPartition())
                    partitions.add(JsonCompat.string(partition.getID()));
                result.add("partitionIds", partitions);
            }
            if (element instanceof ActivityPartition) {
                Element represents = ((ActivityPartition) element).getRepresents();
                if (represents != null) result.addProperty("representsId", represents.getID());
            }
            if (element instanceof ActivityEdge) {
                ActivityEdge edge = (ActivityEdge) element;
                if (edge.getSource() != null) result.addProperty("sourceId", edge.getSource().getID());
                if (edge.getTarget() != null) result.addProperty("targetId", edge.getTarget().getID());
            }
            if (element instanceof InformationFlow) {
                JsonArray sources = new JsonArray(), targets = new JsonArray();
                for (NamedElement source : ((InformationFlow) element).getInformationSource())
                    sources.add(JsonCompat.string(source.getID()));
                for (NamedElement target : ((InformationFlow) element).getInformationTarget())
                    targets.add(JsonCompat.string(target.getID()));
                result.add("sourceIds", sources); result.add("targetIds", targets);
            }
            return result;
        }

        JsonObject query(JsonObject body) {
            CameoCreationPlans.keys(body, "rootId", "type", "limit", "offset");
            String type = body.has("type") ? CameoCreationPlans.text(body, "type") : null;
            if (type != null) stereotype(type);
            int limit = BpmnContract.integer(body, "limit", 100, 1, 500);
            int offset = BpmnContract.integer(body, "offset", 0, 0, 20000);
            Element root = body.has("rootId") ? element(CameoCreationPlans.text(body, "rootId")) : project.getPrimaryModel();
            Deque<Element> queue = new ArrayDeque<>(); queue.add(root);
            Set<Element> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            JsonArray rows = new JsonArray(); int total = 0;
            while (!queue.isEmpty()) {
                Element next = queue.removeFirst();
                if (!seen.add(next)) continue;
                if (seen.size() > 20000) throw new IllegalArgumentException("BPMN query exceeds 20000 objects; choose a smaller rootId");
                boolean match = type == null
                        ? StereotypesHelper.getStereotypes(next).stream().anyMatch(stereotypes::containsValue)
                        : is(next, type);
                if (match) {
                    if (total >= offset && rows.size() < limit) rows.add(serialize(next));
                    total++;
                }
                queue.addAll(next.getOwnedElement());
            }
            JsonObject result = new JsonObject();
            result.add("elements", rows); result.addProperty("totalCount", total);
            result.addProperty("offset", offset); result.addProperty("limit", limit);
            result.addProperty("hasMore", offset + rows.size() < total);
            return result;
        }

        JsonObject create(JsonObject body, boolean dryRun) throws Exception {
            CameoCreationPlans.keys(body, "projectId", "type", "name", "ownerId", "processId",
                    "behaviorId", "partitionIds", "attachedToId", "gatewayDirection", "eventType", "dryRun", "allowWrite");
            String type = CameoCreationPlans.text(body, "type");
            BpmnContract.metaclass(type); stereotype(type);
            String appliedType = BpmnContract.appliedStereotype(type,
                    body.has("eventType") ? CameoCreationPlans.text(body, "eventType") : null);
            if (stereotype(appliedType).isAbstract())
                throw new IllegalArgumentException("Cannot create abstract BPMN stereotype: " + appliedType);
            if (type.endsWith("Flow")) throw new IllegalArgumentException("Use the BPMN flows endpoint");
            String name = CameoCreationPlans.text(body, "name");
            Element owner = element(CameoCreationPlans.text(body, "ownerId"));
            writable(owner);
            if (type.equals("BPMNProcess") || type.equals("Collaboration")) {
                if (!(owner instanceof Package) || owner instanceof Profile)
                    throw new IllegalArgumentException("Processes/collaborations require a package owner");
            } else if (type.equals("Pool") || type.equals("Participant")) {
                if (!(owner instanceof Activity) || !is(owner, "Collaboration"))
                    throw new IllegalArgumentException("Pools/participants require a Collaboration owner");
                stereotype("Participant");
            } else if (type.equals("Lane")) {
                if (!processContainer(owner) && !(owner instanceof ActivityPartition && (is(owner, "Pool") || is(owner, "Lane"))))
                    throw new IllegalArgumentException("Lanes require a process, subprocess, pool or lane owner");
            } else if (!processContainer(owner))
                throw new IllegalArgumentException("Flow nodes require a BPMN process/subprocess owner; use partitionIds for lane membership");
            if (body.has("processId") && !Set.of("Pool", "Participant").contains(type))
                throw new IllegalArgumentException("processId is only supported for pools/participants");
            Element referencedProcess = body.has("processId") ? element(CameoCreationPlans.text(body, "processId")) : null;
            if (referencedProcess != null) {
                primary(referencedProcess);
                if (!(referencedProcess instanceof Activity) || !is(referencedProcess, "BPMNProcess"))
                    throw new IllegalArgumentException("processId must reference a BPMNProcess");
            }
            if (body.has("behaviorId") != type.equals("CallActivity"))
                throw new IllegalArgumentException("CallActivity requires behaviorId; other types do not accept it");
            Element behavior = body.has("behaviorId") ? element(CameoCreationPlans.text(body, "behaviorId")) : null;
            if (behavior != null) {
                primary(behavior);
                if (!(behavior instanceof Activity) || !is(behavior, "BPMNProcess"))
                    throw new IllegalArgumentException("behaviorId must reference a BPMNProcess");
            }
            if (body.has("attachedToId") != type.equals("BoundaryEvent"))
                throw new IllegalArgumentException("BoundaryEvent requires attachedToId; other types do not accept it");
            Element attached = body.has("attachedToId") ? element(CameoCreationPlans.text(body, "attachedToId")) : null;
            if (attached != null) {
                primary(attached);
                if (!(attached instanceof ActivityNode) || !is(attached, "BPMNActivity") || container(attached) != owner)
                    throw new IllegalArgumentException("Boundary event must attach to a BPMN activity in the same container");
            }
            List<ActivityPartition> partitions = partitions(body, owner);
            String direction = body.has("gatewayDirection") ? CameoCreationPlans.text(body, "gatewayDirection") : null;
            Object directionValue = null;
            if (direction != null) {
                if (!type.endsWith("Gateway") || !Set.of("Converging", "Diverging", "Mixed", "Unspecified").contains(direction))
                    throw new IllegalArgumentException("gatewayDirection requires a gateway and Converging, Diverging, Mixed or Unspecified");
                directionValue = TaggedValueCoercion.coerceForTag(project, stereotype("Gateway"), "gatewayDirection", body.get("gatewayDirection"));
            }
            if (body.has("partitionIds") && (type.equals("Pool") || type.equals("Lane")
                    || type.equals("Participant") || type.equals("BPMNProcess") || type.equals("Collaboration")))
                throw new IllegalArgumentException("Only flow nodes accept partitionIds");
            JsonObject result = response(dryRun, body);
            result.addProperty("appliedStereotype", appliedType);
            if (dryRun) return result;
            NamedElement added = "Converging".equals(direction) && Set.of("ParallelGateway", "InclusiveGateway", "ComplexGateway").contains(type)
                    ? project.getElementsFactory().createJoinNodeInstance() : instantiate(type);
            added.setName(name); ModelElementsManager.getInstance().addElement(added, owner); apply(added, appliedType);
            if (added instanceof ActivityPartition && owner instanceof ActivityPartition)
                ((ActivityPartition) added).setSuperPartition((ActivityPartition) owner);
            if (type.equals("Pool")) {
                Property participant = project.getElementsFactory().createPropertyInstance();
                participant.setName(name);
                ModelElementsManager.getInstance().addElement(participant, owner); apply(participant, "Participant");
                if (referencedProcess != null) setProcess(participant, referencedProcess);
                ((ActivityPartition) added).setRepresents(participant);
                if (((ActivityPartition) added).getRepresents() != participant)
                    throw new IllegalStateException("Pool participant readback failed");
                result.add("participant", serialize(participant));
            } else if (type.equals("Participant") && referencedProcess != null) setProcess(added, referencedProcess);
            if (behavior != null) ((CallBehaviorAction) added).setBehavior((Activity) behavior);
            if (attached != null)
                StereotypesHelper.setStereotypePropertyValue(added, stereotype("BoundaryEvent"), "attachedToRef", attached);
            if (directionValue != null)
                StereotypesHelper.setStereotypePropertyValue(added, stereotype("Gateway"), "gatewayDirection", directionValue);
            if (added instanceof ActivityNode) ((ActivityNode) added).getInPartition().addAll(partitions);
            if (added.getOwner() != owner || !name.equals(added.getName()))
                throw new IllegalStateException("BPMN creation readback failed");
            if (behavior != null && ((CallBehaviorAction) added).getBehavior() != behavior)
                throw new IllegalStateException("CallActivity behavior readback failed");
            if (attached != null && StereotypesHelper.getStereotypePropertyFirst(
                    added, stereotype("BoundaryEvent"), "attachedToRef") != attached)
                throw new IllegalStateException("BoundaryEvent attachment readback failed");
            if (directionValue != null && StereotypesHelper.getStereotypePropertyFirst(
                    added, stereotype("Gateway"), "gatewayDirection") != directionValue)
                throw new IllegalStateException("Gateway direction readback failed");
            if (added instanceof ActivityNode) verifyPartitions((ActivityNode) added, partitions);
            result.add("element", serialize(added));
            return result;
        }

        void setProcess(Element participant, Element process) {
            StereotypesHelper.setStereotypePropertyValue(participant, stereotype("Participant"), "processRef", process);
            if (processRef(participant) != process) throw new IllegalStateException("Participant processRef readback failed");
        }
        Element processRef(Element participant) {
            Object value = StereotypesHelper.getStereotypePropertyFirst(participant, stereotype("Participant"), "processRef");
            return value instanceof Element ? (Element) value : null;
        }
        List<ActivityPartition> partitions(JsonObject body, Element owner) {
            List<ActivityPartition> result = new ArrayList<>();
            if (!body.has("partitionIds")) return result;
            if (!body.get("partitionIds").isJsonArray() || body.getAsJsonArray("partitionIds").size() > 20)
                throw new IllegalArgumentException("partitionIds must be an array of at most 20 lane IDs");
            Element process = process(owner);
            for (JsonElement value : body.getAsJsonArray("partitionIds")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
                    throw new IllegalArgumentException("partitionIds must contain strings");
                Element partition = element(value.getAsString()); writable(partition);
                if (!(partition instanceof ActivityPartition) || !is(partition, "Lane") || process == null
                        || partitionProcess(partition) != process)
                    throw new IllegalArgumentException("Lane membership must stay within the same BPMN process");
                if (!result.contains(partition)) result.add((ActivityPartition) partition);
            }
            return result;
        }
        void verifyPartitions(ActivityNode node, List<ActivityPartition> expected) {
            if (!new HashSet<>(node.getInPartition()).equals(new HashSet<>(expected)))
                throw new IllegalStateException("BPMN lane membership readback failed");
        }
        Element partitionProcess(Element partition) {
            for (Element current = partition; current != null; current = current.getOwner()) {
                if (current instanceof ActivityPartition && is(current, "Pool")) {
                    Element participant = ((ActivityPartition) current).getRepresents();
                    return participant != null && is(participant, "Participant") ? processRef(participant) : null;
                }
                if (current instanceof Activity && is(current, "BPMNProcess")) return current;
            }
            return null;
        }

        NamedElement instantiate(String type) {
            var factory = project.getElementsFactory();
            switch (BpmnContract.metaclass(type)) {
                case "Activity": return factory.createActivityInstance();
                case "OpaqueAction": return factory.createOpaqueActionInstance();
                case "CallOperationAction": return factory.createCallOperationActionInstance();
                case "AcceptEventAction": return factory.createAcceptEventActionInstance();
                case "CallBehaviorAction": return factory.createCallBehaviorActionInstance();
                case "StructuredActivityNode": return factory.createStructuredActivityNodeInstance();
                case "InitialNode": return factory.createInitialNodeInstance();
                case "ActivityFinalNode": return factory.createActivityFinalNodeInstance();
                case "SendObjectAction": return factory.createSendObjectActionInstance();
                case "DecisionNode": return factory.createDecisionNodeInstance();
                case "ForkNode": return factory.createForkNodeInstance();
                case "Property": return factory.createPropertyInstance();
                case "ActivityPartition": return factory.createActivityPartitionInstance();
                default: throw new IllegalArgumentException("Use the BPMN flow endpoint");
            }
        }

        JsonObject update(JsonObject body, boolean dryRun) {
            CameoCreationPlans.keys(body, "projectId", "elementId", "name", "partitionIds", "dryRun", "allowWrite");
            Element element = element(CameoCreationPlans.text(body, "elementId"));
            writable(element); requireBpmn(element);
            if (!body.has("name") && !body.has("partitionIds")) throw new IllegalArgumentException("Choose name or partitionIds to update");
            if (body.has("name")) CameoCreationPlans.text(body, "name");
            if (body.has("name") && !(element instanceof NamedElement)) throw new IllegalArgumentException("Element cannot be named");
            if (body.has("partitionIds") && !(element instanceof ActivityNode)) throw new IllegalArgumentException("Only activity nodes have lane membership");
            List<ActivityPartition> partitions = partitions(body, element.getOwner());
            JsonObject result = response(dryRun, body);
            result.add("before", serialize(element));
            if (dryRun) return result;
            if (body.has("name")) ((NamedElement) element).setName(body.get("name").getAsString());
            if (body.has("partitionIds")) {
                ((ActivityNode) element).getInPartition().clear();
                ((ActivityNode) element).getInPartition().addAll(partitions);
                verifyPartitions((ActivityNode) element, partitions);
            }
            if (body.has("name") && !body.get("name").getAsString().equals(((NamedElement) element).getName()))
                throw new IllegalStateException("BPMN name update readback failed");
            result.add("element", serialize(element));
            return result;
        }

        JsonObject flow(JsonObject body, boolean dryRun) throws Exception {
            CameoCreationPlans.keys(body, "projectId", "type", "name", "ownerId", "sourceId", "targetId", "dryRun", "allowWrite");
            String type = CameoCreationPlans.text(body, "type");
            if (!Set.of("SequenceFlow", "MessageFlow").contains(type)) throw new IllegalArgumentException("Choose SequenceFlow or MessageFlow");
            stereotype(type);
            String name = CameoCreationPlans.text(body, "name");
            Element owner = element(CameoCreationPlans.text(body, "ownerId")); writable(owner);
            Element source = element(CameoCreationPlans.text(body, "sourceId"));
            Element target = element(CameoCreationPlans.text(body, "targetId"));
            primary(source); primary(target); requireBpmn(source); requireBpmn(target);
            if (type.equals("SequenceFlow")) {
                if (!processContainer(owner) || !(source instanceof ActivityNode) || !(target instanceof ActivityNode)
                        || container(source) != owner || container(target) != owner)
                    throw new IllegalArgumentException("SequenceFlow endpoints must be flow nodes in the same process/subprocess");
                if (is(source, "EndEvent") || is(target, "StartEvent"))
                    throw new IllegalArgumentException("SequenceFlow cannot leave an end event or enter a start event");
                if (is(target, "BoundaryEvent")) throw new IllegalArgumentException("Boundary events cannot have incoming SequenceFlow");
            } else {
                if (!(owner instanceof Activity) || !is(owner, "Collaboration"))
                    throw new IllegalArgumentException("MessageFlow requires a Collaboration owner");
                source = messageEndpoint(source); target = messageEndpoint(target);
                Element sourceParticipant = participant(source, owner), targetParticipant = participant(target, owner);
                if (sourceParticipant == targetParticipant)
                    throw new IllegalArgumentException("MessageFlow must connect different participants");
            }
            JsonObject result = response(dryRun, body);
            result.addProperty("sourceId", source.getID()); result.addProperty("targetId", target.getID());
            if (dryRun) return result;
            NamedElement added;
            if (type.equals("SequenceFlow")) {
                var edge = project.getElementsFactory().createControlFlowInstance();
                ModelElementsManager.getInstance().addElement(edge, owner);
                edge.setSource((ActivityNode) source); edge.setTarget((ActivityNode) target); added = edge;
                if (edge.getSource() != source || edge.getTarget() != target) throw new IllegalStateException("SequenceFlow readback failed");
            } else {
                var flow = project.getElementsFactory().createInformationFlowInstance();
                ModelElementsManager.getInstance().addElement(flow, owner);
                flow.getInformationSource().add((NamedElement) source);
                flow.getInformationTarget().add((NamedElement) target); added = flow;
                if (!flow.getInformationSource().contains(source) || !flow.getInformationTarget().contains(target))
                    throw new IllegalStateException("MessageFlow readback failed");
            }
            added.setName(name); apply(added, type); result.add("element", serialize(added));
            return result;
        }
        Element messageEndpoint(Element element) {
            if (element instanceof ActivityPartition && is(element, "Pool")) {
                Element participant = ((ActivityPartition) element).getRepresents();
                if (participant == null || !is(participant, "Participant")) throw new IllegalArgumentException("Pool must represent a Participant");
                return participant;
            }
            if (!(element instanceof NamedElement) || !(is(element, "Participant") || is(element, "BPMNActivity") || is(element, "BPMNEvent")))
                throw new IllegalArgumentException("MessageFlow endpoints must be participants, pools, BPMN activities or events");
            return element;
        }
        Element participant(Element endpoint, Element collaboration) {
            if (is(endpoint, "Participant") && endpoint.getOwner() == collaboration) return endpoint;
            Element process = process(endpoint), match = null;
            if (process != null) for (Element child : collaboration.getOwnedElement()) {
                if (is(child, "Participant") && processRef(child) == process) {
                    if (match != null) throw new IllegalArgumentException("Process has multiple participants; use explicit pool/participant endpoints");
                    match = child;
                }
            }
            if (match == null) throw new IllegalArgumentException("Endpoint must belong to a participant in this Collaboration");
            return match;
        }

        JsonObject diagram(JsonObject body, boolean dryRun) throws Exception {
            CameoCreationPlans.keys(body, "projectId", "type", "name", "ownerId", "dryRun", "allowWrite");
            String type = CameoCreationPlans.text(body, "type"), name = CameoCreationPlans.text(body, "name");
            if (!BpmnContract.DIAGRAMS.contains(type) || !DiagramType.isCreatableDiagramType(type))
                throw new IllegalArgumentException("BPMN diagram type is not installed/creatable: " + type);
            Element owner = element(CameoCreationPlans.text(body, "ownerId")); writable(owner);
            if (!(owner instanceof Namespace)) throw new IllegalArgumentException("BPMN diagram requires a Namespace owner");
            if (type.equals("BPMN Process Diagram") && !processContainer(owner))
                throw new IllegalArgumentException("BPMN Process Diagram requires a BPMN process/subprocess owner");
            if (type.equals("BPMN Collaboration Diagram") && !is(owner, "Collaboration"))
                throw new IllegalArgumentException("BPMN Collaboration Diagram requires a Collaboration owner");
            JsonObject result = response(dryRun, body);
            if (!dryRun) {
                Diagram diagram = ModelElementsManager.getInstance().createDiagram(type, (Namespace) owner);
                diagram.setName(name);
                if (diagram.getOwner() != owner || !name.equals(diagram.getName()))
                    throw new IllegalStateException("BPMN diagram readback failed");
                result.add("diagram", ElementSerializer.toJson(diagram));
            }
            return result;
        }
    }
}
