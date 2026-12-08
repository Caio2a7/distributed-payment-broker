package br.ufrn.dpb.ledger.repository;

import br.ufrn.dpb.ledger.model.LedgerEvent;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

// Write-Ahead Log (Joshi): todo evento vai pro disco com fsync antes de mudar a memoria, e a subida reaplica o arquivo
// shortcut: a subida rele o log inteiro, sem snapshot, serve ate alguns milhoes de eventos
public class WriteAheadLog implements Closeable {
    private static final Logger LOGGER = Logger.getLogger(WriteAheadLog.class.getName());
    private static final Gson GSON = new Gson();

    private final Path path;
    private final FileChannel channel;
    // um escritor por vez: validar, gravar e aplicar acontecem juntos, sem corrida entre checar saldo e debitar
    private final ReentrantLock lock = new ReentrantLock();
    private final List<Consumer<LedgerEvent>> appliers = new CopyOnWriteArrayList<>();

    public WriteAheadLog(Path path) {
        this.path = path;
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            this.channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException("Nao abriu o log " + path, e);
        }
    }

    public void subscribe(Consumer<LedgerEvent> applier) {
        appliers.add(applier);
    }

    public int replay() {
        lock.lock();
        try {
            byte[] data = Files.readAllBytes(path);
            int end = data.length;
            while (end > 0 && data[end - 1] != '\n') {
                end--;
            }
            if (end < data.length) {
                // queda no meio de uma escrita deixa a ultima linha pela metade: ela nunca foi confirmada, entao sai
                LOGGER.warning("Log com " + (data.length - end) + " bytes de escrita incompleta no fim, descartados");
                channel.truncate(end);
            }
            channel.position(end);
            int count = 0;
            for (String line : new String(data, 0, end, StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                count++;
                try {
                    dispatch(GSON.fromJson(line, LedgerEvent.class));
                } catch (JsonParseException e) {
                    throw new IllegalStateException("Linha " + count + " do log corrompida", e);
                }
            }
            return count;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            lock.unlock();
        }
    }

    public <T> T update(Supplier<T> change) {
        lock.lock();
        try {
            return change.get();
        } finally {
            lock.unlock();
        }
    }

    public void append(LedgerEvent event) {
        if (!lock.isHeldByCurrentThread()) {
            throw new IllegalStateException("append fora do update");
        }
        long start = -1;
        try {
            start = channel.position();
            ByteBuffer line = ByteBuffer.wrap((GSON.toJson(event) + "\n").getBytes(StandardCharsets.UTF_8));
            while (line.hasRemaining()) {
                channel.write(line);
            }
            channel.force(false);
        } catch (IOException e) {
            // tira o pedaco gravado: quem chamou recebe erro, entao o evento nao pode voltar no replay
            if (start >= 0) {
                try {
                    channel.truncate(start);
                } catch (IOException ignored) {
                    LOGGER.severe("Log pode ter linha incompleta no fim, o replay descarta");
                }
            }
            throw new UncheckedIOException("Falha gravando no log", e);
        }
        dispatch(event);
    }

    private void dispatch(LedgerEvent event) {
        appliers.forEach(a -> a.accept(event));
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
