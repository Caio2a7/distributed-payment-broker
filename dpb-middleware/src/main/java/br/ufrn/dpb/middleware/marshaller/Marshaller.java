package br.ufrn.dpb.middleware.marshaller;

import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class Marshaller {
    public record Registration(int leaseMs, Map<String, Integer> ports, List<String> objectIds) {}

    private Marshaller() {}

    public static byte[] marshall(Message message) {
        Objects.requireNonNull(message);
        ByteBuffer buffer = ByteBuffer.allocate(Message.HEADER_SIZE + message.getPayloadLength());
        buffer.put(message.getType().code);
        buffer.putInt(message.getRequestId());
        buffer.putInt(message.getPayloadLength());
        buffer.put(message.getPayload());
        return buffer.array();
    }

    public static Message unmarshall(byte[] data, int length) {
        if (data == null || length < Message.HEADER_SIZE) {
            throw bad("Invalid message length: " + length);
        }
        ByteBuffer buffer = ByteBuffer.wrap(data, 0, length);
        byte typeCode = buffer.get();
        int requestId = buffer.getInt();
        int payloadLength = buffer.getInt();
        if (payloadLength < 0 || buffer.remaining() < payloadLength) {
            throw bad("Invalid payload length");
        }
        byte[] payload = new byte[payloadLength];
        buffer.get(payload);
        return new Message(Message.Type.from(typeCode), requestId, payload);
    }

    public static byte[] encodeInvocation(Invocation inv) {
        if (inv.context().size() > 255) {
            throw bad("Too many context entries");
        }
        return write(out -> {
            BinaryCodec.writeString(out, inv.objectId());
            BinaryCodec.writeString(out, inv.operation());
            out.writeByte(inv.encoding().ordinal());
            out.writeByte(inv.context().size());
            for (Map.Entry<String, String> e : inv.context().entrySet()) {
                BinaryCodec.writeString(out, e.getKey());
                BinaryCodec.writeString(out, e.getValue());
            }
            out.write(inv.body());
        });
    }

    public static Invocation decodeInvocation(byte[] payload) {
        return read(payload, in -> {
            String objectId = BinaryCodec.readString(in);
            String operation = BinaryCodec.readString(in);
            int encoding = in.readUnsignedByte();
            if (encoding >= Invocation.Encoding.values().length) {
                throw bad("Unknown encoding: " + encoding);
            }
            int count = in.readUnsignedByte();
            Map<String, String> context = new HashMap<>();
            for (int i = 0; i < count; i++) {
                context.put(BinaryCodec.readString(in), BinaryCodec.readString(in));
            }
            return new Invocation(objectId, operation, Invocation.Encoding.values()[encoding], context, in.readAllBytes());
        });
    }

    public static byte[] encodeError(RemotingException e) {
        byte[] text = String.valueOf(e.getMessage()).getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(1 + text.length).put((byte) e.kind().ordinal()).put(text).array();
    }

    public static RemotingException decodeError(byte[] payload) {
        RemotingException.Kind[] kinds = RemotingException.Kind.values();
        if (payload.length == 0 || payload[0] < 0 || payload[0] >= kinds.length) {
            return new RemotingException(RemotingException.Kind.UNAVAILABLE, "Malformed error from remote peer");
        }
        return new RemotingException(kinds[payload[0]], new String(payload, 1, payload.length - 1, StandardCharsets.UTF_8));
    }

    public static byte[] encodeRegistration(int leaseMs, Map<String, Integer> ports, Collection<String> objectIds) {
        return write(out -> {
            out.writeInt(leaseMs);
            out.writeByte(ports.size());
            for (Map.Entry<String, Integer> port : ports.entrySet()) {
                BinaryCodec.writeString(out, port.getKey());
                out.writeShort(port.getValue());
            }
            out.writeByte(objectIds.size());
            for (String id : objectIds) {
                BinaryCodec.writeString(out, id);
            }
        });
    }

    public static Registration decodeRegistration(byte[] payload) {
        return read(payload, in -> {
            int leaseMs = in.readInt();
            if (leaseMs < 1_000 || leaseMs > 600_000) {
                throw bad("Lease must be between 1s and 10min");
            }
            int protocols = in.readUnsignedByte();
            Map<String, Integer> ports = new LinkedHashMap<>();
            for (int i = 0; i < protocols; i++) {
                String protocol = BinaryCodec.readString(in);
                int port = in.readUnsignedShort();
                if (port == 0) {
                    throw bad("Invalid port for " + protocol);
                }
                ports.put(protocol, port);
            }
            int count = in.readUnsignedByte();
            List<String> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                ids.add(BinaryCodec.readString(in));
            }
            return new Registration(leaseMs, ports, ids);
        });
    }

    private interface Writer { void write(DataOutputStream out) throws IOException; }

    private interface Reader<T> { T read(DataInputStream in) throws IOException; }

    private static byte[] write(Writer writer) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            writer.write(new DataOutputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static <T> T read(byte[] payload, Reader<T> reader) {
        try {
            return reader.read(new DataInputStream(new ByteArrayInputStream(payload)));
        } catch (EOFException e) {
            throw bad("Truncated payload");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static RemotingException bad(String message) {
        return new RemotingException(RemotingException.Kind.BAD_REQUEST, message);
    }
}
