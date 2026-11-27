package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.invoker.Invoker;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

public class Requestor {
    private static final Logger LOGGER = Logger.getLogger(Requestor.class.getName());
    private final Broker broker;

    public Requestor(Broker broker) {
        this.broker = broker;
    }

    public byte[] invoke(Invocation inv) {
        return await(broker.dispatch(inv, Broker.Mode.TWOWAY));
    }

    public void invoke(Invocation inv, ResultCallback<byte[]> callback) {
        broker.dispatch(inv, Broker.Mode.TWOWAY)
            .whenComplete((result, e) -> callback.onResult(result, e == null ? null : RemotingException.of(e)));
    }

    public PollObject<byte[]> invokeAsync(Invocation inv) {
        return new PollObject<>(broker.dispatch(inv, Broker.Mode.TWOWAY));
    }

    public void fireAndForget(Invocation inv) {
        broker.dispatch(inv, Broker.Mode.ONEWAY).whenComplete((r, e) -> {
            if (e != null) {
                LOGGER.warning(() -> "Fire-and-forget " + inv.objectId() + "/" + inv.operation() + " lost: " + e.getMessage());
            }
        });
    }

    public void syncWithServer(Invocation inv) {
        await(broker.dispatch(inv, Broker.Mode.SYNC));
    }

    public void fireAndForget(String objectId, String operation, Map<String, String> context, Object... args) {
        Type[] types = new Type[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i].getClass();
        }
        fireAndForget(new Invocation(objectId, operation, Invocation.Encoding.BINARY, propagate(context), BinaryCodec.encode(args, types)));
    }

    @SuppressWarnings("unchecked")
    public <T> T proxy(Class<T> iface) {
        RemoteObject remote = iface.getAnnotation(RemoteObject.class);
        if (remote == null) {
            throw new IllegalArgumentException(iface.getName() + " is not annotated with @RemoteObject");
        }
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> "Proxy[" + remote.id() + "]";
                };
            }
            MethodMapping mapping = method.getAnnotation(MethodMapping.class);
            if (mapping == null) {
                throw new IllegalStateException(method + " has no @MethodMapping");
            }
            Object[] values = args != null ? args : new Object[0];
            Map<String, String> context = new HashMap<>();
            List<Object> bodyValues = new ArrayList<>();
            List<Type> bodyTypes = new ArrayList<>();
            Parameter[] params = method.getParameters();
            for (int i = 0; i < params.length; i++) {
                Header header = params[i].getAnnotation(Header.class);
                if (header != null) {
                    context.put(Invocation.header(header.name()), String.valueOf(values[i]));
                } else {
                    bodyValues.add(values[i]);
                    bodyTypes.add(params[i].getParameterizedType());
                }
            }
            byte[] body = BinaryCodec.encode(bodyValues.toArray(), bodyTypes.toArray(Type[]::new));
            byte[] result = invoke(new Invocation(remote.id(), mapping.path(), Invocation.Encoding.BINARY, propagate(context), body));
            if (method.getReturnType() == void.class) {
                return null;
            }
            return BinaryCodec.decode(result, new Type[]{method.getGenericReturnType()})[0];
        });
    }

    private static Map<String, String> propagate(Map<String, String> context) {
        Map<String, String> merged = new HashMap<>(context);
        Invoker.current().map(c -> c.context().get(Invocation.TRACE_ID))
            .ifPresent(trace -> merged.putIfAbsent(Invocation.TRACE_ID, trace));
        return merged;
    }

    private static byte[] await(CompletableFuture<byte[]> future) {
        try {
            return future.join();
        } catch (RuntimeException e) {
            throw RemotingException.of(e);
        }
    }
}
