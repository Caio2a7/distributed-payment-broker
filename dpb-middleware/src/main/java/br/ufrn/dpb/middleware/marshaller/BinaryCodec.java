package br.ufrn.dpb.middleware.marshaller;

import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Codificacao binaria guiada pela assinatura do metodo: nenhum nome ou tag vai para a rede,
 * os tipos dos parametros (ou do retorno) dizem como ler cada campo.
 * String = [len u8][utf8], int = 4 B, long = 8 B, enum = ordinal 1 B,
 * record = componentes em ordem, List = [size int][elementos]. Big-endian.
 */
public final class BinaryCodec {
    private static final int MAX_LIST = 65_536;

    private BinaryCodec() {}

    public static byte[] encode(Object[] values, Type[] types) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        try {
            for (int i = 0; i < types.length; i++) {
                write(out, values[i], types[i]);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    public static Object[] decode(byte[] data, Type[] types) {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        Object[] values = new Object[types.length];
        try {
            for (int i = 0; i < types.length; i++) {
                values[i] = read(in, types[i]);
            }
        } catch (EOFException e) {
            throw bad("Truncated binary payload");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return values;
    }

    public static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 255) {
            throw bad("String longer than 255 bytes");
        }
        out.writeByte(bytes.length);
        out.write(bytes);
    }

    public static String readString(DataInputStream in) throws IOException {
        byte[] bytes = new byte[in.readUnsignedByte()];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void write(DataOutputStream out, Object value, Type type) throws IOException {
        if (value == null) {
            throw bad("Null values are not supported in binary encoding");
        }
        Class<?> c = raw(type);
        if (c == Object.class) {
            c = value.getClass();
        }
        if (c == String.class) {
            writeString(out, (String) value);
        } else if (c == int.class || c == Integer.class) {
            out.writeInt((Integer) value);
        } else if (c == long.class || c == Long.class) {
            out.writeLong((Long) value);
        } else if (c == boolean.class || c == Boolean.class) {
            out.writeBoolean((Boolean) value);
        } else if (c == double.class || c == Double.class) {
            out.writeDouble((Double) value);
        } else if (c.isEnum()) {
            out.writeByte(((Enum<?>) value).ordinal());
        } else if (c.isRecord()) {
            for (RecordComponent rc : c.getRecordComponents()) {
                write(out, accessor(rc, value), rc.getGenericType());
            }
        } else if (List.class.isAssignableFrom(c)) {
            List<?> list = (List<?>) value;
            out.writeInt(list.size());
            Type element = elementType(type);
            for (Object item : list) {
                write(out, item, element);
            }
        } else {
            throw bad("Unsupported binary type: " + c.getName());
        }
    }

    private static Object read(DataInputStream in, Type type) throws IOException {
        Class<?> c = raw(type);
        if (c == String.class) return readString(in);
        if (c == int.class || c == Integer.class) return in.readInt();
        if (c == long.class || c == Long.class) return in.readLong();
        if (c == boolean.class || c == Boolean.class) return in.readBoolean();
        if (c == double.class || c == Double.class) return in.readDouble();
        if (c.isEnum()) {
            Object[] constants = c.getEnumConstants();
            int ordinal = in.readUnsignedByte();
            if (ordinal >= constants.length) {
                throw bad("Invalid " + c.getSimpleName() + " ordinal: " + ordinal);
            }
            return constants[ordinal];
        }
        if (c.isRecord()) {
            RecordComponent[] components = c.getRecordComponents();
            Object[] values = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                values[i] = read(in, components[i].getGenericType());
                types[i] = components[i].getType();
            }
            try {
                Constructor<?> constructor = c.getDeclaredConstructor(types);
                constructor.setAccessible(true);
                return constructor.newInstance(values);
            } catch (InvocationTargetException e) {
                throw bad("Invalid " + c.getSimpleName() + ": " + e.getCause().getMessage());
            } catch (ReflectiveOperationException e) {
                throw bad("Cannot build " + c.getSimpleName() + ": " + e.getMessage());
            }
        }
        if (List.class.isAssignableFrom(c)) {
            int size = in.readInt();
            if (size < 0 || size > MAX_LIST) {
                throw bad("Invalid list size: " + size);
            }
            Type element = elementType(type);
            List<Object> list = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                list.add(read(in, element));
            }
            return list;
        }
        throw bad("Unsupported binary type: " + c.getName());
    }

    private static Object accessor(RecordComponent rc, Object record) {
        try {
            Method method = rc.getAccessor();
            method.setAccessible(true);
            return method.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot read record component " + rc.getName(), e);
        }
    }

    private static Class<?> raw(Type type) {
        if (type instanceof Class<?> c) return c;
        if (type instanceof ParameterizedType p) return (Class<?>) p.getRawType();
        return Object.class;
    }

    private static Type elementType(Type listType) {
        return listType instanceof ParameterizedType p ? p.getActualTypeArguments()[0] : Object.class;
    }

    private static RemotingException bad(String message) {
        return new RemotingException(RemotingException.Kind.BAD_REQUEST, message);
    }
}
