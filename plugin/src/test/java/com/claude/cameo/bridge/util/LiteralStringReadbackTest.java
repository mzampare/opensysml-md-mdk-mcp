package com.claude.cameo.bridge.util;

import com.claude.cameo.bridge.handlers.SpecificationHandler;
import com.google.gson.JsonObject;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Element;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.LiteralString;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.OpaqueExpression;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Property;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiteralStringReadbackTest {
    private <T> T mock(Class<T> type, String value, Object defaultValue) {
        Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            switch (method.getName()) {
                case "getID": return "literal-1";
                case "getHumanType": return type.getSimpleName();
                case "getValue": return value;
                case "getDefaultValue": return defaultValue;
                case "getOwnedElement":
                case "getOwnedComment": return Collections.emptyList();
                default:
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    return null;
            }
        });
        return type.cast(proxy);
    }

    private JsonObject specificationProperties(Element element) throws Exception {
        Method method = SpecificationHandler.class.getDeclaredMethod("readStandardProperties", Element.class);
        method.setAccessible(true);
        return (JsonObject) method.invoke(new SpecificationHandler(), element);
    }

    @Test public void literalValuesAreReturnedByBothReadPaths() throws Exception {
        for (String value : new String[]{"Report text\nSecond line", "", null}) {
            LiteralString literal = mock(LiteralString.class, value, null);
            JsonObject element = new JsonObject();
            ElementSerializer.appendLiteralStringValues(element, literal);
            JsonObject properties = specificationProperties(literal);
            for (JsonObject result : new JsonObject[]{element, properties}) {
                assertTrue(result.has("value"));
                if (value == null) {
                    assertTrue(result.get("value").isJsonNull());
                } else {
                    assertEquals(value, result.get("value").getAsString());
                }
            }
        }
    }

    @Test public void onlyLiteralStringPropertyDefaultsAreIncluded() {
        for (String value : new String[]{"Default text", "", null}) {
            LiteralString literal = mock(LiteralString.class, value, null);
            Property property = mock(Property.class, null, literal);
            JsonObject result = new JsonObject();
            ElementSerializer.appendLiteralStringValues(result, property);
            JsonObject defaultValue = result.getAsJsonObject("defaultValue");
            assertEquals("literal-1", defaultValue.get("id").getAsString());
            assertEquals("LiteralString", defaultValue.get("type").getAsString());
            if (value == null) {
                assertTrue(defaultValue.get("value").isJsonNull());
            } else {
                assertEquals(value, defaultValue.get("value").getAsString());
            }
        }

        for (Object value : new Object[]{null, mock(OpaqueExpression.class, null, null)}) {
            JsonObject other = new JsonObject();
            ElementSerializer.appendLiteralStringValues(other, mock(Property.class, null, value));
            assertFalse(other.has("defaultValue"));
        }
    }
}
