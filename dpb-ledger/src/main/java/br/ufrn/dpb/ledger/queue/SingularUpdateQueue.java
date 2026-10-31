package br.ufrn.dpb.ledger.queue;

import java.io.Closeable;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Singular Update Queue (Joshi): uma unica thread aplica as atualizacoes em ordem, sem locks no modelo.
 * Exposta como Executor para o Broker rodar nela as invocacoes do objeto "ledger".
 */
public class SingularUpdateQueue implements Executor, Closeable {
    private static final Logger LOGGER = Logger.getLogger(SingularUpdateQueue.class.getName());

    private final BlockingQueue<Runnable> queue;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread workerThread;

    public SingularUpdateQueue(int capacity) {
        this.queue = new ArrayBlockingQueue<>(capacity);
    }

    public SingularUpdateQueue() {
        this(10000);
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            workerThread = new Thread(this::processQueue, "SingularUpdateQueueWorker");
            workerThread.setDaemon(true);
            workerThread.start();
        }
    }

    /** Fila cheia vira RejectedExecutionException (o Broker responde UNAVAILABLE) em vez de descarte silencioso. */
    @Override
    public void execute(Runnable task) {
        if (!queue.offer(task)) {
            throw new RejectedExecutionException("Ledger update queue is full");
        }
    }

    private void processQueue() {
        while (running.get()) {
            try {
                queue.take().run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException e) {
                LOGGER.severe(() -> "Error in SingularUpdateQueue worker: " + e.getMessage());
            }
        }
    }

    @Override
    public void close() {
        running.set(false);
        if (workerThread != null) {
            workerThread.interrupt();
        }
    }
}
