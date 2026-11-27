package br.ufrn.dpb.middleware.invoker;

import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.lifecycle.InstanceManager;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.marshaller.JsonCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

public class Invoker {
    private static final ThreadLocal<Invocation> CURRENT = new ThreadLocal<>();

    private record Operation(Method method, Parameter[] body, Type[] bodyTypes) {}

    private record Entry(InstanceManager instances, Map<String, Operation> operations, Executor executor) {}

    private final Map<String, Entry> objects = new ConcurrentHashMap<>();
    private final Path passivationDir;

    public Invoker(Path passivationDir) {
        this.passivationDir = passivationDir;
    }

    public static Optional<Invocation> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public <T> void register(Class<T> type, Supplier<? extends T> factory, Executor executor) {
        RemoteObject config = type.getAnnotation(RemoteObject.class);
        if (config == null) {
            throw new IllegalArgumentException(type.getName() + " is not annotated with @RemoteObject");
        }
        Map<String, Operation> operations = new HashMap<>();
        for (Method method : type.getMethods()) {
            MethodMapping mapping = method.getAnnotation(MethodMapping.class);
            if (mapping == null) {
                continue;
            }
            Parameter[] body = bodyParameters(method);
            Type[] bodyTypes = Arrays.stream(body).map(Parameter::getParameterizedType).toArray(Type[]::new);
            if (operations.putIfAbsent(mapping.path(), new Operation(method, body, bodyTypes)) != null) {
                throw new IllegalArgumentException("Duplicate operation '" + mapping.path() + "' in " + type.getName());
            }
        }
        InstanceManager instances = InstanceManager.of(config.id(), type, factory, passivationDir);
        if (objects.putIfAbsent(config.id(), new Entry(instances, operations, executor)) != null) {
            throw new IllegalArgumentException("Object id '" + config.id() + "' already registered");
        }
    }

    public static Parameter[] bodyParameters(Method method) {
        List<Parameter> body = new ArrayList<>();
        for (Parameter p : method.getParameters()) {
            boolean param = p.isAnnotationPresent(Param.class);
            if (param == p.isAnnotationPresent(Header.class)) {
                throw new IllegalArgumentException(method + ": every parameter needs exactly one of @Param or @Header");
            }
            if (param) {
                body.add(p);
            }
        }
        return body.toArray(Parameter[]::new);
    }

    public boolean hosts(String objectId) {
        return objects.containsKey(objectId);
    }

    public Set<String> objectIds() {
        return objects.keySet();
    }

    public Executor executor(String objectId) {
        return objects.get(objectId).executor();
    }

    public byte[] invoke(Invocation inv) {
        Entry entry = objects.get(inv.objectId());
        if (entry == null) {
            throw new RemotingException(RemotingException.Kind.NOT_FOUND, "Unknown object '" + inv.objectId() + "'");
        }
        Operation operation = entry.operations().get(inv.operation());
        if (operation == null) {
            throw new RemotingException(RemotingException.Kind.NOT_FOUND,
                "Unknown operation '" + inv.operation() + "' on '" + inv.objectId() + "'");
        }
        Method method = operation.method();
        String verb = inv.context().get(Invocation.HTTP_METHOD);
        if (verb != null && !verb.equalsIgnoreCase(method.getAnnotation(MethodMapping.class).method().name())) {
            throw new RemotingException(RemotingException.Kind.BAD_REQUEST,
                "HTTP " + verb + " not allowed on " + inv.objectId() + "/" + inv.operation());
        }
        Object[] body = inv.encoding() == Invocation.Encoding.JSON
            ? JsonCodec.decodeArgs(inv.body(), operation.body())
            : BinaryCodec.decode(inv.body(), operation.bodyTypes());
        Object[] args = arguments(method, body, inv.context());

        Object target = entry.instances().acquire(inv.context());
        CURRENT.set(inv);
        try {
            Object result = method.invoke(target, args);
            if (method.getReturnType() == void.class) {
                return new byte[0];
            }
            return inv.encoding() == Invocation.Encoding.JSON
                ? JsonCodec.encode(result)
                : BinaryCodec.encode(new Object[]{result}, new Type[]{method.getGenericReturnType()});
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RemotingException remoting) {
                throw remoting;
            }
            throw new RemotingException(RemotingException.Kind.APPLICATION,
                cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot access " + method, e);
        } finally {
            CURRENT.remove();
            entry.instances().release(target, inv.context());
        }
    }

    private static Object[] arguments(Method method, Object[] body, Map<String, String> context) {
        Parameter[] params = method.getParameters();
        Object[] args = new Object[params.length];
        int next = 0;
        for (int i = 0; i < params.length; i++) {
            Header header = params[i].getAnnotation(Header.class);
            if (header == null) {
                args[i] = body[next++];
                continue;
            }
            String value = context.get(Invocation.header(header.name()));
            if (value == null) {
                throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Missing header '" + header.name() + "'");
            }
            args[i] = JsonCodec.decodeHeader(value, header.name(), params[i].getParameterizedType());
        }
        return args;
    }

    public void sweep() {
        objects.values().forEach(e -> e.instances().sweep());
    }
}
