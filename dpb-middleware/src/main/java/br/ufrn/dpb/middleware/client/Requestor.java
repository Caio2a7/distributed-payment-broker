package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.invoker.Invoker;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * Requestor: lado cliente do middleware. Monta a Invocation e a entrega ao Broker
 * nos quatro modos de invocacao assincrona, alem do sincrono e do Client Proxy.
 */
public class Requestor {
    private static final Logger LOGGER = Logger.getLogger(Requestor.class.getName());
    private final Broker broker;

    public Requestor(Broker broker) {
        this.broker = broker;
    }

    /** Sincrono: bloqueia ate o resultado. */
    public byte[] invoke(Invocation inv) {
        return await(broker.dispatch(inv, Broker.Mode.TWOWAY));
    }

    /** Result Callback: nao bloqueia; o callback recebe o resultado quando chegar. */
    public void invoke(Invocation inv, ResultCallback<byte[]> callback) {
        broker.dispatch(inv, Broker.Mode.TWOWAY)
            .whenComplete((result, e) -> callback.onResult(result, e == null ? null : RemotingException.of(e)));
    }

    /** Poll Object: devolve na hora um objeto para consultar o resultado depois. */
    public PollObject<byte[]> invokeAsync(Invocation inv) {
        return new PollObject<>(broker.dispatch(inv, Broker.Mode.TWOWAY));
    }

    /** Fire and Forget: envia e esquece; sem resultado e sem confirmacao. */
    public void fireAndForget(Invocation inv) {
        broker.dispatch(inv, Broker.Mode.ONEWAY).whenComplete((r, e) -> {
            if (e != null) {
                LOGGER.warning(() -> "Fire-and-forget " + inv.objectId() + "/" + inv.operation() + " lost: " + e.getMessage());
            }
        });
    }

    /** Sync with Server: bloqueia so ate o servidor confirmar que recebeu (nao ate executar). */
    public void syncWithServer(Invocation inv) {
        await(broker.dispatch(inv, Broker.Mode.SYNC));
    }

    /** Fire and Forget com argumentos Java, codificados em binario pela classe de cada valor. */
    public void fireAndForget(String objectId, String operation, Map<String, String> context, Object... args) {
        Type[] types = new Type[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i].getClass();
        }
        fireAndForget(new Invocation(objectId, operation, Invocation.Encoding.BINARY, propagate(context), BinaryCodec.encode(args, types)));
    }

    /**
     * Client Proxy: implementa a interface anotada (@RemoteObject + @MethodMapping) e transforma
     * cada chamada local em invocacao remota sincrona, com argumentos e retorno em binario.
     */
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
            byte[] body = BinaryCodec.encode(values, method.getGenericParameterTypes());
            byte[] result = invoke(new Invocation(remote.id(), mapping.path(), Invocation.Encoding.BINARY, propagate(Map.of()), body));
            if (method.getReturnType() == void.class) {
                return null;
            }
            return BinaryCodec.decode(result, new Type[]{method.getGenericReturnType()})[0];
        });
    }

    /** Copia o traceId da invocacao em curso para a nova: o Invocation Context atravessa os nos. */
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
