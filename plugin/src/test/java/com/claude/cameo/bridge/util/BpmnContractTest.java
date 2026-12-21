package com.claude.cameo.bridge.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;
import static org.junit.Assert.*;

public class BpmnContractTest {
    private JsonObject json(String value) { return new JsonParser().parse(value).getAsJsonObject(); }

    @Test public void writesAreOptInAndBooleansAreStrict() {
        assertTrue(BpmnContract.dryRun(new JsonObject()));
        assertTrue(BpmnContract.dryRun(json("{\"allowWrite\":true}")));
        assertTrue(BpmnContract.dryRun(json("{\"dryRun\":true,\"allowWrite\":true}")));
        assertFalse(BpmnContract.dryRun(json("{\"dryRun\":false,\"allowWrite\":true}")));
        for (String value : new String[]{
                "{\"dryRun\":false}", "{\"dryRun\":false,\"allowWrite\":false}",
                "{\"dryRun\":\"false\",\"allowWrite\":true}",
                "{\"dryRun\":false,\"allowWrite\":\"true\"}", "{\"dryRun\":null}"}) {
            assertThrows(IllegalArgumentException.class, () -> BpmnContract.dryRun(json(value)));
        }
    }

    @Test public void coreMappingsUseProfileMetaclassesNotSysmlAliases() {
        assertEquals(27, BpmnContract.catalog().size());
        assertEquals("Activity", BpmnContract.metaclass("BPMNProcess"));
        assertEquals("OpaqueAction", BpmnContract.metaclass("Task"));
        assertEquals("CallOperationAction", BpmnContract.metaclass("ServiceTask"));
        assertEquals("StructuredActivityNode", BpmnContract.metaclass("SubProcess"));
        assertEquals("InitialNode", BpmnContract.metaclass("StartEvent"));
        assertEquals("ActivityFinalNode", BpmnContract.metaclass("EndEvent"));
        assertEquals("ActivityPartition", BpmnContract.metaclass("Pool"));
        assertEquals("Property", BpmnContract.metaclass("Participant"));
        assertEquals("ControlFlow", BpmnContract.metaclass("SequenceFlow"));
        assertEquals("InformationFlow", BpmnContract.metaclass("MessageFlow"));
        assertThrows(IllegalArgumentException.class, () -> BpmnContract.metaclass("Block"));
        assertThrows(UnsupportedOperationException.class, () -> BpmnContract.TYPES.put("Unsafe", "Class"));
    }

    @Test public void paginationRejectsCoercionAndOverflow() {
        assertEquals(100, BpmnContract.integer(new JsonObject(), "limit", 100, 1, 500));
        assertEquals(500, BpmnContract.integer(json("{\"limit\":500}"), "limit", 100, 1, 500));
        for (String value : new String[]{"0", "501", "-1", "1.5", "\"10\"", "true", "null", "99999999999999999999999"})
            assertThrows(IllegalArgumentException.class, () ->
                    BpmnContract.integer(json("{\"limit\":" + value + "}"), "limit", 100, 1, 500));
    }

    @Test public void abstractEventFamiliesResolveOnlyToConcreteVariants() {
        assertEquals("NoneStartEvent", BpmnContract.appliedStereotype("StartEvent", null));
        assertEquals("NoneEndEvent", BpmnContract.appliedStereotype("EndEvent", null));
        assertEquals("NoneIntermediateEvent", BpmnContract.appliedStereotype("IntermediateCatchEvent", null));
        assertEquals("TimerBoundaryEvent", BpmnContract.appliedStereotype("BoundaryEvent", "TimerBoundaryEvent"));
        assertThrows(IllegalArgumentException.class, () -> BpmnContract.appliedStereotype("BoundaryEvent", null));
        assertThrows(IllegalArgumentException.class, () -> BpmnContract.appliedStereotype("IntermediateThrowEvent", null));
        assertThrows(IllegalArgumentException.class, () -> BpmnContract.appliedStereotype("StartEvent", "ErrorEndEvent"));
        assertThrows(IllegalArgumentException.class, () -> BpmnContract.appliedStereotype("Task", "NoneStartEvent"));
    }
}
