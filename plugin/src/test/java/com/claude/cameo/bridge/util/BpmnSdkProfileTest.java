package com.claude.cameo.bridge.util;

import org.junit.Test;
import org.junit.Assume;
import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import static org.junit.Assert.*;

/** Verify the optional installed profile contract without starting Cameo. */
public class BpmnSdkProfileTest {
    private static final String XMI = "http://www.omg.org/spec/XMI/20131001";

    @Test public void catalogMatchesInstalledBpmnProfile() throws Exception {
        Path profile = Path.of(System.getProperty("cameoHome"), "profiles", "BPMN2 Profile.mdzip");
        Assume.assumeTrue("Optional BPMN SDK profile not installed", Files.isRegularFile(profile));
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Map<String, Element> stereotypes = new HashMap<>();
        Map<String, Element> ids = new HashMap<>();
        try (ZipFile zip = new ZipFile(profile.toFile());
             var stream = zip.getInputStream(zip.getEntry("com.nomagic.magicdraw.uml_model.shared_model"))) {
            NodeList nodes = factory.newDocumentBuilder().parse(stream).getElementsByTagName("*");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element node = (Element) nodes.item(i);
                ids.put(node.getAttributeNS(XMI, "id"), node);
                if ("uml:Stereotype".equals(node.getAttributeNS(XMI, "type")))
                    assertNull("Duplicate BPMN stereotype name", stereotypes.put(node.getAttribute("name"), node));
            }
        }
        for (Map.Entry<String, String> type : BpmnContract.TYPES.entrySet()) {
            Element stereotype = stereotypes.get(type.getKey());
            assertNotNull(type.getKey(), stereotype);
            Set<String> bases = new HashSet<>();
            collectBases(stereotype, ids, bases, new HashSet<>());
            // Task extends abstract UML Action; its concrete implementation is OpaqueAction.
            assertTrue(type.getKey() + " cannot extend " + type.getValue(),
                    bases.contains(type.getValue()) || type.getKey().equals("Task") && bases.contains("Action"));
            if (!BpmnContract.EVENT_TYPES.containsKey(type.getKey()))
                assertFalse(type.getKey(), "true".equals(stereotype.getAttribute("isAbstract")));
        }
        for (Map.Entry<String, List<String>> family : BpmnContract.EVENT_TYPES.entrySet()) {
            for (String name : family.getValue()) {
                Element variant = stereotypes.get(name);
                assertNotNull(name, variant);
                assertFalse(name, "true".equals(variant.getAttribute("isAbstract")));
                Set<String> bases = new HashSet<>();
                collectBases(variant, ids, bases, new HashSet<>());
                assertTrue(name, bases.contains(BpmnContract.metaclass(family.getKey())));
            }
        }
        Element task = stereotypes.get("Task");
        assertEquals("uml:Profile", ((Element) task.getParentNode()).getAttributeNS(XMI, "type"));
        for (String common : new String[]{"BPMNEvent", "BPMNActivity", "Gateway"})
            assertNotNull(common, stereotypes.get(common));
        assertTrue(hasTag(stereotypes.get("Participant"), "processRef"));
        assertTrue(hasTag(stereotypes.get("BoundaryEvent"), "attachedToRef"));
    }

    private void collectBases(Element stereotype, Map<String, Element> ids, Set<String> bases, Set<Element> seen) {
        if (!seen.add(stereotype)) return;
        NodeList children = stereotype.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element)) continue;
            Element child = (Element) children.item(i);
            if (child.getAttribute("name").startsWith("base_")) bases.add(child.getAttribute("name").substring(5));
            if ("generalization".equals(child.getTagName()) && ids.containsKey(child.getAttribute("general")))
                collectBases(ids.get(child.getAttribute("general")), ids, bases, seen);
        }
    }
    private boolean hasTag(Element stereotype, String name) {
        NodeList children = stereotype.getChildNodes();
        for (int i = 0; i < children.getLength(); i++)
            if (children.item(i) instanceof Element && name.equals(((Element) children.item(i)).getAttribute("name"))) return true;
        return false;
    }
}
