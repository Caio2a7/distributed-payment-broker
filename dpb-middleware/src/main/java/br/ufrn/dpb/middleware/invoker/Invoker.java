package br.ufrn.dpb.middleware.invoker;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.lifecycle.InstanceManager;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.marshaller.JsonCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.Serializable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Invoker: recebe uma Invocation ja decodificada, acha o objeto pelo Object Id e o metodo
 * pela operacao (@MethodMapping.path), pede a instancia ao gerenciador de ciclo de vida,
 * desempacota os argumentos pela assinatura e chama o metodo via reflexao.
 */
public class Invoker {
    private static final ThreadLocal<Invocation> CURRENT = new ThreadLocal<>();

    private record Entry(InstanceManager instances, Map<String, Method> operations, Executor executor) {}

    private final Map<String, Entry> objects = new ConcurrentHashMap<>();
    private final Path passivationDir;

    public Invoker(Path passivationDir) {
        this.passivationDir = passivationDir;
    }

    /** Invocacao em execucao nesta thread; usada para propagar o Invocation Context em chamadas aninhadas. */
    public static Optional<Invocation> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public <T> void register(Class<T> type, Supplier<? extends T> factory, Executor executor) {
        RemoteObject config = type.getAnnotation(RemoteObject.class);
        if (config == null) {
            throw new IllegalArgumentException(type.getName() + " is not annotated with @RemoteObject");
        }
        if (config.lifecycle() == RemoteObject.Lifecycle.CLIENT_DEPENDENT && !Serializable.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException(type.getName() + " must be Serializable to support passivation");
        }
        Map<String, Method> operations = new HashMap<>();
        for (Method method : type.getMethods()) {
            MethodMapping mapping = method.getAnnotation(MethodMapping.class);
            if (mapping == null) {
                continue;
            }
            for (Parameter p : method.getParameters()) {
                if (!p.isAnnotationPresent(Param.class)) {
                    throw new IllegalArgumentException(method + ": every parameter needs @Param");
                }
            }
            if (operations.putIfAbsent(mapping.path(), method) != null) {
                throw new IllegalArgumentException("Duplicate operation '" + mapping.path() + "' in " + type.getName());
            }
        }
        InstanceManager instances = InstanceManager.of(config.id(), config, factory, passivationDir);
        if (objects.putIfAbsent(config.id(), new Entry(instances, operations, executor)) != null) {
            throw new IllegalArgumentException("Object id '" + config.id() + "' already registered");
        }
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
        Method method = entry.operations().get(inv.operation());
        if (method == null) {
            throw new RemotingException(RemotingException.Kind.NOT_FOUND,
                "Unknown operation '" + inv.operation() + "' on '" + inv.objectId() + "'");
        }
        String verb = inv.context().get(Invocation.HTTP_METHOD);
        if (verb != null && !verb.equalsIgnoreCase(method.getAnnotation(MethodMapping.class).method().name())) {
            throw new RemotingException(RemotingException.Kind.BAD_REQUEST,
                "HTTP " + verb + " not allowed on " + inv.objectId() + "/" + inv.operation());
        }
        Object[] args = inv.encoding() == Invocation.Encoding.JSON
            ? JsonCodec.decodeArgs(inv.body(), method.getParameters())
            : BinaryCodec.decode(inv.body(), method.getGenericParameterTypes());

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

    public void sweep() {
        objects.values().forEach(e -> e.instances().sweep());
    }
}
