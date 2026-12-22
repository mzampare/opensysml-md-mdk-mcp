package com.claude.cameo.bridge.util;

import com.google.gson.JsonElement;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Element;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.LiteralString;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Property;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.ValueSpecification;
import java.util.function.Supplier;

public final class LiteralStringWrites {
    private LiteralStringWrites() {
    }

    public static boolean set(
            Element element, String propertyName, JsonElement value,
            Supplier<LiteralString> createLiteral) {
        boolean literalValue = "value".equals(propertyName) && element instanceof LiteralString;
        boolean propertyDefault = "defaultValue".equals(propertyName) && element instanceof Property;
        if (!literalValue && !propertyDefault) {
            return false;
        }
        if (value == null || (!value.isJsonNull()
                && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()))) {
            throw new IllegalArgumentException(propertyName + " must be a string or null");
        }
        String text = value.isJsonNull() ? null : value.getAsString();
        if (literalValue) {
            ((LiteralString) element).setValue(text);
            return true;
        }

        Property property = (Property) element;
        ValueSpecification existing = property.getDefaultValue();
        if (existing != null && !(existing instanceof LiteralString)) {
            throw new IllegalArgumentException(
                    "Cannot set defaultValue as a LiteralString: existing default is "
                            + existing.getHumanType());
        }
        if (existing instanceof LiteralString) {
            ((LiteralString) existing).setValue(text);
        } else {
            LiteralString literal = createLiteral.get();
            literal.setValue(text);
            property.setDefaultValue(literal);
        }
        return true;
    }
}
