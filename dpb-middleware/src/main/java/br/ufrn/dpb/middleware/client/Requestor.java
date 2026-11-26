package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.OneWay;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.annotation.SyncWithServer;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.invoker.Invoker;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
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

    @SuppressWarnings("unchecked")
    public <T> T proxy(Class<T> iface) {
        RemoteObject remote = iface.getAnnotation(RemoteObject.class);
        if (remote == null) {
            throw new IllegalArgumentException(iface.getName() + " is not annotated with @RemoteObject");
        }
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (proxy, method, args) ->
            method.getDeclaringClass() == Object.class
                ? objectMethod(proxy, method, args, remote.id())
                : remoteCall(remote.id(), method, args != null ? args : new Object[0]));
    }

    // o modo sai da assinatura: anotacao nos void, PollObject no retorno ou ResultCallback no parametro
    @SuppressWarnings("unchecked")
    private Object remoteCall(String objectId, Method method, Object[] args) {
        MethodMapping mapping = method.getAnnotation(MethodMapping.class);
        if (mapping == null) {
            throw new IllegalStateException(method + " has no @MethodMapping");
        }
        Invocation inv = toInvocation(objectId, mapping.path(), method, args);
        boolean oneWay = method.isAnnotationPresent(OneWay.class);
        int callback = callbackIndex(method);
        if ((oneWay || method.isAnnotationPresent(SyncWithServer.class) || callback >= 0) && method.getReturnType() != void.class) {
            throw new IllegalStateException(method + " must return void");
        }
        if (oneWay) {
            fireAndForget(inv);
            return null;
        }
        if (method.isAnnotationPresent(SyncWithServer.class)) {
            syncWithServer(inv);
            return null;
        }
        if (callback >= 0) {
            ResultCallback<Object> cb = (ResultCallback<Object>) args[callback];
            decoded(inv, typeArgument(method.getGenericParameterTypes()[callback]))
                .whenComplete((result, e) -> cb.onResult(result, e == null ? null : RemotingException.of(e)));
            return null;
        }
        if (method.getReturnType() == PollObject.class) {
            return new PollObject<>(decoded(inv, typeArgument(method.getGenericReturnType())));
        }
        if (method.getReturnType() == void.class) {
            invoke(inv);
            return null;
        }
        return await(decoded(inv, method.getGenericReturnType()));
    }

    private CompletableFuture<Object> decoded(Invocation inv, Type type) {
        return broker.dispatch(inv, Broker.Mode.TWOWAY).thenApply(bytes -> BinaryCodec.decode(bytes, new Type[]{type})[0]);
    }

    private static int callbackIndex(Method method) {
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (types[i] == ResultCallback.class) {
                return i;
            }
        }
        return -1;
    }

    private static Type typeArgument(Type type) {
        if (!(type instanceof ParameterizedType p)) {
            throw new IllegalStateException(type + " needs a type argument, like PollObject<Integer>");
        }
        return p.getActualTypeArguments()[0];
    }

    // @Header vai pro contexto, o callback fica de fora e o resto vai no corpo binario na ordem do metodo
    private static Invocation toInvocation(String objectId, String operation, Method method, Object[] args) {
        Map<String, String> context = new HashMap<>();
        List<Object> bodyValues = new ArrayList<>();
        List<Type> bodyTypes = new ArrayList<>();
        Parameter[] params = method.getParameters();
        for (int i = 0; i < params.length; i++) {
            if (params[i].getType() == ResultCallback.class) {
                continue;
            }
            Header header = params[i].getAnnotation(Header.class);
            if (header != null) {
                context.put(Invocation.header(header.name()), String.valueOf(args[i]));
            } else {
                bodyValues.add(args[i]);
                bodyTypes.add(params[i].getParameterizedType());
            }
        }
        byte[] body = BinaryCodec.encode(bodyValues.toArray(), bodyTypes.toArray(Type[]::new));
        return new Invocation(objectId, operation, Invocation.Encoding.BINARY, propagate(context), body);
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args, String objectId) {
        return switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> "Proxy[" + objectId + "]";
        };
    }

    private static Map<String, String> propagate(Map<String, String> context) {
        Map<String, String> merged = new HashMap<>(context);
        Invoker.current().map(c -> c.context().get(Invocation.TRACE_ID))
            .ifPresent(trace -> merged.putIfAbsent(Invocation.TRACE_ID, trace));
        return merged;
    }

    private static <T> T await(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (RuntimeException e) {
            throw RemotingException.of(e);
        }
    }
}
