package com.claude.cameo.bridge.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BridgeCapabilitiesTest {

    @Test
    public void buildStatusIncludesVersionAndCompatibilityMetadata() {
        JsonObject status = BridgeCapabilities.buildStatus(18740);

        assertEquals("ok", status.get("status").getAsString());
        assertEquals("CameoMCPBridge", status.get("plugin").getAsString());
        assertEquals("Cameo MCP Bridge", status.get("pluginName").getAsString());
        assertEquals("com.claude.cameo.bridge", status.get("pluginId").getAsString());
        assertEquals("3.4.0", status.get("version").getAsString());
        assertEquals("3.4.0", status.get("pluginVersion").getAsString());
        assertEquals(status.get("pluginVersion").getAsString(), BridgeCapabilities.pluginVersion());
        assertEquals("v1", status.get("apiVersion").getAsString());
        assertEquals("1", status.get("handshakeVersion").getAsString());
        assertEquals("deny-direct-v1", status.get("browserRequestPolicy").getAsString());
        assertEquals(BridgePlatform.target(), status.get("cameoTarget").getAsString());
        assertEquals(BridgePlatform.javaRelease(), status.get("targetJavaRelease").getAsInt());
        assertEquals(!"2022x".equals(BridgePlatform.target()),
                status.getAsJsonObject("platformLimitations").get("genericTableCellLoadWaitAvailable").getAsBoolean());
        assertTrue(status.get("healthy").getAsBoolean());

        JsonObject compatibility = status.getAsJsonObject("compatibility");
        assertNotNull(compatibility);
        assertTrue(compatibility.get("requiresExactPluginVersionMatch").getAsBoolean());
        assertEquals("3.4.0", compatibility.get("expectedPluginVersion").getAsString());

        JsonObject capabilities = status.getAsJsonObject("capabilities");
        assertNotNull(capabilities);
        assertTrue(capabilities.get("count").getAsInt() > 0);
        JsonArray endpoints = capabilities.getAsJsonArray("endpoints");
        assertNotNull(endpoints);
        assertTrue(endpoints.size() >= 10);
    }

    @Test
    public void buildCapabilitiesExposesKnownEndpointGroups() {
        JsonObject capabilities = BridgeCapabilities.buildCapabilities(18740);

        assertEquals("/api/v1/status", capabilities.get("statusEndpoint").getAsString());
        assertEquals("/api/v1/capabilities", capabilities.get("capabilitiesEndpoint").getAsString());
        JsonArray statusAliases = capabilities.getAsJsonArray("statusAliases");
        assertNotNull(statusAliases);
        assertTrue(statusAliases.toString().contains("/status"));
        JsonArray capabilitiesAliases = capabilities.getAsJsonArray("capabilitiesAliases");
        assertNotNull(capabilitiesAliases);
        assertTrue(capabilitiesAliases.toString().contains("/capabilities"));

        JsonObject groups = capabilities.getAsJsonObject("capabilities").getAsJsonObject("groups");
        assertNotNull(groups);
        assertTrue(groups.has("health"));
        assertTrue(groups.has("diagrams"));
        assertTrue(groups.has("elements"));
        assertEquals(7, groups.getAsJsonArray("bpmn").size());
        JsonArray endpoints = capabilities.getAsJsonObject("capabilities").getAsJsonArray("endpoints");
        assertTrue(
                endpoints.toString().contains("cameo_get_shape_properties")
                        && endpoints.toString().contains("cameo_set_transition_label_presentation")
                        && endpoints.toString().contains("cameo_set_item_flow_label_presentation")
                        && endpoints.toString().contains("cameo_set_allocation_compartment_presentation")
                        && endpoints.toString().contains("cameo_prune_path_decorations")
                        && endpoints.toString().contains("cameo_repair_hidden_labels")
                        && endpoints.toString().contains("cameo_repair_label_positions")
                        && endpoints.toString().contains("cameo_repair_conveyed_item_labels")
                        && endpoints.toString().contains("cameo_normalize_compartment_presets")
                        && endpoints.toString().contains("cameo_prune_diagram_presentations")
                        && endpoints.toString().contains("cameo_route_paths")
                        && endpoints.toString().contains("cameo_reparent_shapes")
                        && endpoints.toString().contains("cameo_set_usecase_subject"));
    }

    @Test
    public void scriptEngineDiagnosticIsAdvertisedAsReadOnly() {
        JsonArray endpoints = BridgeCapabilities.buildCapabilities(18740)
                .getAsJsonObject("capabilities").getAsJsonArray("endpoints");
        JsonObject diagnostic = null;
        for (var entry : endpoints) {
            JsonObject endpoint = entry.getAsJsonObject();
            if ("cameo_get_script_engine_diagnostics".equals(endpoint.get("name").getAsString())) {
                diagnostic = endpoint;
            }
        }
        assertNotNull(diagnostic);
        assertEquals("/api/v1/macros/diagnostics", diagnostic.get("path").getAsString());
        assertEquals("GET", diagnostic.get("method").getAsString());
        assertEquals("read", diagnostic.get("mode").getAsString());
    }

    @Test
    public void buildCapabilitiesDoesNotAdvertiseDuplicateToolNames() {
        JsonObject capabilities = BridgeCapabilities.buildCapabilities(18740);
        JsonArray endpoints = capabilities.getAsJsonObject("capabilities").getAsJsonArray("endpoints");
        Set<String> toolNames = new HashSet<>();

        for (int i = 0; i < endpoints.size(); i++) {
            JsonObject endpoint = endpoints.get(i).getAsJsonObject();
            String toolName = endpoint.get("name").getAsString();
            assertTrue("Duplicate capability tool: " + toolName, toolNames.add(toolName));
        }
    }
}
