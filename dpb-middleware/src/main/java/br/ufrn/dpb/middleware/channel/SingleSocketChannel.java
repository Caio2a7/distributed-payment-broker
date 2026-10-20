package br.ufrn.dpb.middleware.channel;

import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Message;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.locks.ReentrantLock;

/** Single-Socket Channel (Joshi): um socket por par de nos, frames [len 4][mensagem]. */
public class SingleSocketChannel implements Closeable {
    private static final int MAX_FRAME = 65536;
    private final Socket socket;
    private final DataInputStream inputStream;
    private final DataOutputStream outputStream;
    // ReentrantLock em vez de synchronized: nao prende (pin) a virtual thread ao carrier
    private final ReentrantLock readLock = new ReentrantLock();
    private final ReentrantLock writeLock = new ReentrantLock();

    public SingleSocketChannel(Socket socket) throws IOException {
        this.socket = socket;
        this.socket.setKeepAlive(true);
        this.socket.setTcpNoDelay(true);
        this.outputStream = new DataOutputStream(socket.getOutputStream());
        this.inputStream = new DataInputStream(socket.getInputStream());
    }

    public SingleSocketChannel(String host, int port) throws IOException {
        this(new Socket(host, port));
    }

    public void writeMessage(Message message) throws IOException {
        byte[] bytes = Marshaller.marshall(message);
        writeLock.lock();
        try {
            outputStream.writeInt(bytes.length);
            outputStream.write(bytes);
            outputStream.flush();
        } finally {
            writeLock.unlock();
        }
    }

    public Message readMessage() throws IOException {
        readLock.lock();
        try {
            int length = inputStream.readInt();
            if (length <= 0 || length > MAX_FRAME) {
                throw new IOException("Invalid frame length: " + length);
            }
            byte[] data = new byte[length];
            inputStream.readFully(data);
            return Marshaller.unmarshall(data, length);
        } finally {
            readLock.unlock();
        }
    }

    public boolean isConnected() {
        return socket.isConnected() && !socket.isClosed();
    }

    public String remoteAddress() {
        return socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
