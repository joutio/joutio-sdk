package com.joutio.microservice.autoconfigure.jackson;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.introspect.AnnotatedMember;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import org.jmolecules.ddd.types.Identifier;
import org.jmolecules.ddd.types.ValueObject;
import org.jmolecules.jackson.JMoleculesModule;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;

/**
 * Le module de jmolecules-jackson, dont la (dé)sérialisation d'un value object ou d'un identifiant à un seul attribut
 * (écrit et lu comme cet attribut) est corrigée : jmolecules-jackson 0.34 prend le (dé)sérialiseur de l'attribut sans
 * le contextualiser, et une {@code Map} (ex. {@code QuestionContents}) échoue faute de (dé)sérialiseur de clé ou de
 * valeur. Le value object est construit par sa fabrique statique {@code of(attribut)}, sinon par son constructeur.
 * Un attribut {@code @Nullable} d'un record s'écrit {@code null} et se relit en value object (ex. la période
 * « depuis toujours » de leaderboard) ; sinon un {@code null} reste {@code null}.
 */
public class JoutioJMoleculesModule extends JMoleculesModule {

    public JoutioJMoleculesModule() {
        setSerializerModifier(new SingleValueSerializerModifier());
        setDeserializerModifier(new SingleValueDeserializerModifier());
    }

    private static boolean isSingleValueWrapper(BeanDescription description) {
        Class<?> type = description.getBeanClass();
        boolean singleValue = description.findProperties().size() == 1;
        boolean wrapper = ValueObject.class.isAssignableFrom(type) || Identifier.class.isAssignableFrom(type);
        return singleValue && wrapper;
    }

    private static final class SingleValueSerializerModifier extends BeanSerializerModifier {

        @Override
        public JsonSerializer<?> modifySerializer(SerializationConfig config,
                                                  BeanDescription description,
                                                  JsonSerializer<?> serializer) {
            if (isSingleValueWrapper(description)) {
                return new SingleValueSerializer(description.findProperties().getFirst().getAccessor());
            }
            return serializer;
        }
    }

    private static final class SingleValueSerializer extends StdSerializer<Object> {

        private final AnnotatedMember accessor;

        private SingleValueSerializer(AnnotatedMember accessor) {
            super(Object.class);
            this.accessor = accessor;
        }

        @Override
        public void serialize(Object value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            Object attribute = accessor.getValue(value);
            provider.defaultSerializeValue(attribute, generator);
        }
    }

    private static final class SingleValueDeserializerModifier extends BeanDeserializerModifier {

        @Override
        public JsonDeserializer<?> modifyDeserializer(DeserializationConfig config,
                                                      BeanDescription description,
                                                      JsonDeserializer<?> deserializer) {
            if (!isSingleValueWrapper(description)) {
                return deserializer;
            }
            BeanPropertyDefinition attribute = description.findProperties().getFirst();
            Executable instantiator = instantiator(description.getBeanClass(), attribute.getRawPrimaryType());
            if (instantiator == null) {
                return deserializer;
            }
            instantiator.setAccessible(true);
            boolean nullable = acceptsNull(description.getBeanClass());
            return new SingleValueDeserializer(description.getType(), attribute.getPrimaryType(), instantiator, nullable);
        }

        /** L'attribut unique d'un record est-il annoté {@code @Nullable} ? */
        private static boolean acceptsNull(Class<?> type) {
            if (!type.isRecord()) {
                return false;
            }
            RecordComponent attribute = type.getRecordComponents()[0];
            return attribute.getAnnotatedType().isAnnotationPresent(Nullable.class);
        }

        /** La fabrique statique {@code of(attribut)} du type, sinon son constructeur à un argument. */
        private static @Nullable Executable instantiator(Class<?> type, Class<?> attributeType) {
            try {
                Method factory = type.getDeclaredMethod("of", attributeType);
                if (Modifier.isStatic(factory.getModifiers())) {
                    return factory;
                }
            } catch (NoSuchMethodException noFactory) {
                // pas de fabrique : le constructeur
            }
            try {
                return type.getDeclaredConstructor(attributeType);
            } catch (NoSuchMethodException noConstructor) {
                return null;
            }
        }
    }

    private static final class SingleValueDeserializer extends StdDeserializer<Object> {

        private final JavaType attributeType;
        private final Executable instantiator;
        private final boolean nullable;

        private SingleValueDeserializer(JavaType type,
                                        JavaType attributeType,
                                        Executable instantiator,
                                        boolean nullable) {
            super(type);
            this.attributeType = attributeType;
            this.instantiator = instantiator;
            this.nullable = nullable;
        }

        @Override
        public Object deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            Object attribute = context.readValue(parser, attributeType);
            return instantiate(parser, attribute);
        }

        @Override
        public @Nullable Object getNullValue(DeserializationContext context) throws JsonMappingException {
            if (!nullable) {
                return null;
            }
            return instantiate(context.getParser(), null);
        }

        private Object instantiate(JsonParser parser, @Nullable Object attribute) throws JsonMappingException {
            try {
                if (instantiator instanceof Method factory) {
                    return factory.invoke(null, attribute);
                }
                return ((Constructor<?>) instantiator).newInstance(attribute);
            } catch (InvocationTargetException refused) {
                throw JsonMappingException.from(parser, "Invalid " + handledType().getSimpleName(), refused.getCause());
            } catch (ReflectiveOperationException unusable) {
                throw JsonMappingException.from(parser, "Cannot build " + handledType().getSimpleName(), unusable);
            }
        }
    }
}
