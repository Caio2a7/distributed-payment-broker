package br.ufrn.dpb.middleware.lifecycle;

import br.ufrn.dpb.middleware.annotation.ClientDependent;
import br.ufrn.dpb.middleware.annotation.PerRequest;
import br.ufrn.dpb.middleware.annotation.Pooled;
import br.ufrn.dpb.middleware.annotation.Static;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public abstract class InstanceManager {
    private static final Logger LOGGER = Logger.getLogger(InstanceManager.class.getName());

    public abstract Object acquire(Map<String, String> context);

    public void release(Object instance, Map<String, String> context) {}

    public void sweep() {}

    public static InstanceManager of(String objectId, Class<?> type, Supplier<?> factory, Path passivationDir) {
        boolean isStatic = type.isAnnotationPresent(Static.class);
        boolean perRequest = type.isAnnotationPresent(PerRequest.class);
        Pooled pooled = type.getAnnotation(Pooled.class);
        ClientDependent clientDependent = type.getAnnotation(ClientDependent.class);
        if ((isStatic ? 1 : 0) + (perRequest ? 1 : 0) + (clientDependent != null ? 1 : 0) > 1) {
            throw new IllegalArgumentException(type.getName() + ": use only one of @Static, @PerRequest, @ClientDependent");
        }
        if (pooled != null && (isStatic || clientDependent != null)) {
            throw new IllegalArgumentException(type.getName() + ": @Pooled only applies to per-request instances");
        }
        if ((pooled != null && pooled.size() < 1) || (clientDependent != null && clientDependent.leaseMillis() < 1)) {
            throw new IllegalArgumentException(type.getName() + ": pool size and lease must be positive");
        }
        if (clientDependent != null && !Serializable.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException(type.getName() + " must be Serializable to support passivation");
        }
        if (pooled != null) {
            return new PooledInstances(objectId, factory, pooled.size());
        }
        if (perRequest) {
            return new PerRequestInstances(factory);
        }
        if (clientDependent != null) {
            return new ClientDependentInstances(objectId, factory, clientDependent.leaseMillis(), passivationDir);
        }
        return new StaticInstance(objectId, factory);
    }

    static final class StaticInstance extends InstanceManager {
        private final String objectId;
        private final Supplier<?> factory;
        private volatile Object instance;

        StaticInstance(String objectId, Supplier<?> factory) {
            this.objectId = objectId;
            this.factory = factory;
        }

        @Override
        public Object acquire(Map<String, String> context) {
            Object current = instance;
            if (current == null) {
                synchronized (this) {
                    current = instance;
                    if (current == null) {
                        instance = current = factory.get();
                        LOGGER.info(() -> "Lazy acquisition: static instance of '" + objectId + "' created on first call");
                    }
                }
            }
            return current;
        }
    }

    static final class PerRequestInstances extends InstanceManager {
        private final Supplier<?> factory;

        PerRequestInstances(Supplier<?> factory) {
            this.factory = factory;
        }

        @Override
        public Object acquire(Map<String, String> context) {
            return factory.get();
        }
    }

    static final class PooledInstances extends InstanceManager {
        private static final long WAIT_SECONDS = 5;
        private final String objectId;
        private final Supplier<?> factory;
        private final int size;
        private final BlockingQueue<Object> idle = new LinkedBlockingQueue<>();
        private final AtomicInteger created = new AtomicInteger();

        PooledInstances(String objectId, Supplier<?> factory, int size) {
            this.objectId = objectId;
            this.factory = factory;
            this.size = size;
        }

        @Override
        public Object acquire(Map<String, String> context) {
            Object instance = idle.poll();
            if (instance != null) {
                return instance;
            }
            int n;
            while ((n = created.get()) < size) {
                if (created.compareAndSet(n, n + 1)) {
                    return factory.get();
                }
            }
            try {
                instance = idle.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (instance == null) {
                throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Pool of '" + objectId + "' exhausted");
            }
            return instance;
        }

        @Override
        public void release(Object instance, Map<String, String> context) {
            idle.offer(instance);
        }
    }

    static final class ClientDependentInstances extends InstanceManager {
        private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
        private static final ObjectInputFilter FILTER =
            ObjectInputFilter.Config.createFilter("br.ufrn.dpb.**;java.util.*;java.lang.*;!*");

        private static final class Lease {
            final Object instance;
            long expiresAt;
            int inUse;

            Lease(Object instance) {
                this.instance = instance;
            }
        }

        private final String objectId;
        private final Supplier<?> factory;
        private final long leaseMillis;
        private final Path dir;
        private final Map<String, Lease> leases = new ConcurrentHashMap<>();

        ClientDependentInstances(String objectId, Supplier<?> factory, long leaseMillis, Path dir) {
            this.objectId = objectId;
            this.factory = factory;
            this.leaseMillis = leaseMillis;
            this.dir = dir;
        }

        @Override
        public Object acquire(Map<String, String> context) {
            String client = context.get(Invocation.CLIENT);
            if (client == null || !CLIENT_ID.matcher(client).matches()) {
                throw new RemotingException(RemotingException.Kind.BAD_REQUEST,
                    "Object '" + objectId + "' is client-dependent: send a valid client id (X-Client-Id)");
            }
            return leases.compute(client, (key, lease) -> {
                Lease l = lease != null ? lease : new Lease(activate(key));
                l.inUse++;
                l.expiresAt = System.currentTimeMillis() + leaseMillis;
                return l;
            }).instance;
        }

        @Override
        public void release(Object instance, Map<String, String> context) {
            leases.computeIfPresent(context.get(Invocation.CLIENT), (key, l) -> {
                l.inUse--;
                l.expiresAt = System.currentTimeMillis() + leaseMillis;
                return l;
            });
        }

        @Override
        public void sweep() {
            long now = System.currentTimeMillis();
            for (String client : leases.keySet()) {
                leases.computeIfPresent(client, (key, l) -> l.inUse == 0 && l.expiresAt < now ? passivate(key, l) : l);
            }
        }

        private Object activate(String client) {
            Path file = file(client);
            if (!Files.exists(file)) {
                LOGGER.info(() -> "Client-dependent instance of '" + objectId + "' created for client " + client);
                return factory.get();
            }
            try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(file))) {
                in.setObjectInputFilter(FILTER);
                Object instance = in.readObject();
                Files.delete(file);
                LOGGER.info(() -> "Passivation: '" + objectId + "' of client " + client + " reactivated from " + file);
                return instance;
            } catch (IOException | ClassNotFoundException e) {
                throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Cannot reactivate '" + objectId + "': " + e.getMessage());
            }
        }

        // mantem o lease se a escrita falhar, para nao perder estado
        private Lease passivate(String client, Lease lease) {
            Path file = file(client);
            try {
                Files.createDirectories(dir);
                try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(file))) {
                    out.writeObject(lease.instance);
                }
                LOGGER.info(() -> "Lease expired: '" + objectId + "' of client " + client + " passivated to " + file);
                return null;
            } catch (IOException e) {
                LOGGER.severe(() -> "Passivation of '" + objectId + "' failed, keeping it in memory: " + e.getMessage());
                return lease;
            }
        }

        private Path file(String client) {
            return dir.resolve(objectId + "-" + client + ".ser");
        }
    }
}
