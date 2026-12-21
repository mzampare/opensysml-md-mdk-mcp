package com.claude.cameo.bridge.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** BPMN2 Profile metaclass mappings, independent of the optional CBM runtime. */
public final class BpmnContract {
    public static final String PROFILE = "BPMN2 Profile";
    public static final Map<String, String> TYPES;
    public static final Map<String, List<String>> EVENT_TYPES = Map.of(
            "StartEvent", List.of("NoneStartEvent", "MessageStartEvent", "TimerStartEvent",
                    "ConditionalStartEvent", "SignalStartEvent", "MultipleStartEvent",
                    "ParallelMultipleStartEvent", "ErrorStartEvent", "EscalationStartEvent", "CompensationStartEvent"),
            "EndEvent", List.of("NoneEndEvent", "MessageEndEvent", "SignalEndEvent", "ErrorEndEvent",
                    "EscalationEndEvent", "CancelEndEvent", "CompensationEndEvent", "TerminateEndEvent", "MultipleEndEvent"),
            "IntermediateCatchEvent", List.of("NoneIntermediateEvent", "MessageCatchIntermediateEvent",
                    "TimerCatchIntermediateEvent", "ConditionalCatchIntermediateEvent", "SignalCatchIntermediateEvent",
                    "LinkCatchIntermediateEvent", "MultipleCatchIntermediateEvent", "ParallelMultipleCatchIntermediateEvent"),
            "IntermediateThrowEvent", List.of("MessageThrowIntermediateEvent", "SignalThrowIntermediateEvent",
                    "EscalationThrowIntermediateEvent", "LinkThrowIntermediateEvent",
                    "CompensationThrowIntermediateEvent", "MultipleThrowIntermediateEvent"),
            "BoundaryEvent", List.of("MessageBoundaryEvent", "TimerBoundaryEvent", "ConditionalBoundaryEvent",
                    "SignalBoundaryEvent", "ErrorBoundaryEvent", "EscalationBoundaryEvent",
                    "CancelBoundaryEvent", "CompensationBoundaryEvent", "MultipleBoundaryEvent", "ParallelMultipleBoundaryEvent"));
    public static final Set<String> DIAGRAMS = Set.of(
            "BPMN Process Diagram", "BPMN Collaboration Diagram",
            "BPMN Choreography Diagram", "BPMN Conversation Diagram");
    static {
        Map<String, String> types = new LinkedHashMap<>();
        types.put("BPMNProcess", "Activity");
        types.put("Collaboration", "Activity");
        for (String type : new String[]{"Task", "UserTask", "ManualTask", "ScriptTask", "BusinessRuleTask"})
            types.put(type, "OpaqueAction");
        types.put("ServiceTask", "CallOperationAction");
        types.put("SendTask", "CallOperationAction");
        types.put("ReceiveTask", "AcceptEventAction");
        types.put("CallActivity", "CallBehaviorAction");
        types.put("SubProcess", "StructuredActivityNode");
        types.put("StartEvent", "InitialNode");
        types.put("EndEvent", "ActivityFinalNode");
        types.put("IntermediateCatchEvent", "AcceptEventAction");
        types.put("IntermediateThrowEvent", "SendObjectAction");
        types.put("BoundaryEvent", "AcceptEventAction");
        types.put("ExclusiveGateway", "DecisionNode");
        types.put("ParallelGateway", "ForkNode");
        types.put("InclusiveGateway", "ForkNode");
        types.put("ComplexGateway", "ForkNode");
        types.put("EventBasedGateway", "ForkNode");
        types.put("Participant", "Property");
        types.put("Pool", "ActivityPartition");
        types.put("Lane", "ActivityPartition");
        types.put("SequenceFlow", "ControlFlow");
        types.put("MessageFlow", "InformationFlow");
        TYPES = java.util.Collections.unmodifiableMap(types);
    }

    private BpmnContract() {}

    public static String metaclass(String type) {
        String result = TYPES.get(type);
        if (result == null) throw new IllegalArgumentException("Unsupported BPMN type: " + type);
        return result;
    }

    public static String appliedStereotype(String type, String eventType) {
        metaclass(type);
        List<String> variants = EVENT_TYPES.get(type);
        if (variants == null) {
            if (eventType != null) throw new IllegalArgumentException("Only events accept eventType");
            return type;
        }
        if (eventType == null) {
            switch (type) {
                case "StartEvent": return "NoneStartEvent";
                case "EndEvent": return "NoneEndEvent";
                case "IntermediateCatchEvent": return "NoneIntermediateEvent";
                default: throw new IllegalArgumentException(type + " requires a concrete eventType from BPMN capabilities");
            }
        }
        if (!variants.contains(eventType)) throw new IllegalArgumentException("Unsupported " + type + " variant: " + eventType);
        return eventType;
    }

    public static boolean flag(JsonObject body, String key, boolean fallback) {
        if (!body.has(key)) return fallback;
        JsonElement value = body.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Expected boolean: " + key);
        return value.getAsBoolean();
    }

    public static boolean dryRun(JsonObject body) {
        boolean dryRun = flag(body, "dryRun", true);
        boolean allowWrite = flag(body, "allowWrite", false);
        if (!dryRun && !allowWrite)
            throw new IllegalArgumentException("dryRun=false requires allowWrite=true");
        return dryRun;
    }

    public static int integer(JsonObject body, String key, int fallback, int min, int max) {
        if (!body.has(key)) return fallback;
        JsonElement value = body.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !value.toString().matches("[0-9]+"))
            throw new IllegalArgumentException("Expected integer: " + key);
        int result;
        try { result = value.getAsBigInteger().intValueExact(); }
        catch (ArithmeticException error) { throw new IllegalArgumentException("Out of range: " + key); }
        if (result < min || result > max) throw new IllegalArgumentException("Out of range: " + key);
        return result;
    }

    public static JsonArray catalog() {
        JsonArray result = new JsonArray();
        TYPES.forEach((type, metaclass) -> {
            JsonObject row = new JsonObject();
            row.addProperty("type", type);
            row.addProperty("metaclass", metaclass);
            row.addProperty("operation", type.endsWith("Flow") ? "flows" : "elements");
            if (EVENT_TYPES.containsKey(type)) {
                JsonArray variants = new JsonArray();
                for (String name : EVENT_TYPES.get(type)) variants.add(JsonCompat.string(name));
                row.add("eventTypes", variants);
                boolean required = type.equals("BoundaryEvent") || type.equals("IntermediateThrowEvent");
                row.addProperty("eventTypeRequired", required);
                if (!required) row.addProperty("defaultEventType", appliedStereotype(type, null));
            }
            result.add(row);
        });
        return result;
    }
}
