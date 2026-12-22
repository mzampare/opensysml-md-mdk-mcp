package com.claude.cameo.bridge.util;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.LiteralString;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.OpaqueExpression;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Property;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.ValueSpecification;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiteralStringWritesTest {
    private LiteralString literal(AtomicReference<String> text) {
        return (LiteralString) Proxy.newProxyInstance(LiteralString.class.getClassLoader(),
                new Class<?>[]{LiteralString.class}, (proxy, method, args) -> {
                    if ("getValue".equals(method.getName())) return text.get();
                    if ("setValue".equals(method.getName())) { text.set((String) args[0]); return null; }
                    return null;
                });
    }

    private Property property(AtomicReference<ValueSpecification> current) {
        return (Property) Proxy.newProxyInstance(Property.class.getClassLoader(),
                new Class<?>[]{Property.class}, (proxy, method, args) -> {
                    if ("getDefaultValue".equals(method.getName())) return current.get();
                    if ("setDefaultValue".equals(method.getName())) {
                        current.set((ValueSpecification) args[0]);
                    }
                    return null;
                });
    }

    @Test public void updatesExistingLiteralAndSupportsEmptyAndNull() {
        AtomicReference<String> text = new AtomicReference<>("before");
        LiteralString literal = literal(text);
        AtomicReference<ValueSpecification> current = new AtomicReference<>(literal);
        Property property = property(current);
        Supplier<LiteralString> unexpected = () -> { throw new AssertionError("Unexpected creation"); };
        assertTrue(LiteralStringWrites.set(literal, "value", new JsonPrimitive("new\ntext"), unexpected));
        assertEquals("new\ntext", text.get());
        assertTrue(LiteralStringWrites.set(property, "defaultValue", new JsonPrimitive(""), unexpected));
        assertEquals("", text.get());
        assertTrue(LiteralStringWrites.set(property, "defaultValue", JsonNull.INSTANCE, unexpected));
        assertNull(text.get());
        assertSame(literal, current.get());
        assertFalse(LiteralStringWrites.set(property, "name", new JsonPrimitive("name"), unexpected));
    }

    @Test public void createsMissingDefaultAndKeepsExistingNonLiteral() {
        AtomicReference<String> text = new AtomicReference<>();
        LiteralString literal = literal(text);
        AtomicReference<ValueSpecification> current = new AtomicReference<>();
        Property property = property(current);
        AtomicInteger created = new AtomicInteger();
        Supplier<LiteralString> factory = () -> { created.incrementAndGet(); return literal; };
        assertTrue(LiteralStringWrites.set(property, "defaultValue", new JsonPrimitive("created"), factory));
        assertEquals(1, created.get());
        assertSame(literal, current.get());
        assertEquals("created", text.get());

        OpaqueExpression other = (OpaqueExpression) Proxy.newProxyInstance(
                OpaqueExpression.class.getClassLoader(), new Class<?>[]{OpaqueExpression.class},
                (proxy, method, args) -> "getHumanType".equals(method.getName()) ? "Opaque Expression" : null);
        current.set(other);
        assertThrows(IllegalArgumentException.class,
                () -> LiteralStringWrites.set(property, "defaultValue", new JsonPrimitive("replacement"), factory));
        assertSame(other, current.get());
        assertEquals(1, created.get());
    }

    @Test public void rejectsNonStringInputsBeforeMutation() {
        AtomicReference<String> text = new AtomicReference<>("before");
        LiteralString literal = literal(text);
        AtomicReference<ValueSpecification> current = new AtomicReference<>(literal);
        Property property = property(current);
        Supplier<LiteralString> unexpected = () -> { throw new AssertionError("Unexpected creation"); };
        for (com.google.gson.JsonElement invalid : new com.google.gson.JsonElement[]{
                new JsonPrimitive(123), new JsonPrimitive(true), new JsonObject()}) {
            assertThrows(IllegalArgumentException.class,
                    () -> LiteralStringWrites.set(literal, "value", invalid, unexpected));
            assertThrows(IllegalArgumentException.class,
                    () -> LiteralStringWrites.set(property, "defaultValue", invalid, unexpected));
        }
        assertEquals("before", text.get());
        assertSame(literal, current.get());
    }
}
