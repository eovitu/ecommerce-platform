package com.ecommerce.order;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** O Jackson truncaria 1.9 e aceitaria "2"; aqui o tipo do JSON precisa ser o do contrato. */
final class StrictDeserializers {

    private StrictDeserializers() {
    }

    static final class Int extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return context.reportInputMismatch(Integer.class, "expected an integer");
            }
            return parser.getIntValue();
        }
    }

    static final class Text extends ValueDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_STRING) {
                return context.reportInputMismatch(String.class, "expected a string");
            }
            return parser.getString();
        }
    }
}
