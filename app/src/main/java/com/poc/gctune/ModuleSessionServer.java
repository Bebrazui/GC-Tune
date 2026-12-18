package com.poc.gctune;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Localhost TCP bridge between uid 1000 module scripts (toybox nc) and the GC Tune UI.
 *
 * Protocol (one short TCP connection per call):
 *  - "__CHOOSEPORT__" -> blocks until user presses Vol+ / Vol- (or on-screen buttons),
 *                        replies "UP\n" or "DOWN\n" (or "CANCEL\n" on close).
 *  - Any other lines  -> delivered immediately to listener.onLine(...) for live streaming.
 */
public final class ModuleSessionServer {
    public interface Listener {
        void onLine(String line);
        void onWaitingKey(boolean waiting);
    }

    private ServerSocket server;
    private Thread acceptThread;
    private volatile boolean closed = false;
    private final LinkedBlockingQueue<String> keyQueue = new LinkedBlockingQueue<>();
    private final Listener listener;

    public ModuleSessionServer(Listener listener) {
        this.listener = listener;
    }

    public int start() throws Exception {
        server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int port = server.getLocalPort();
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!closed) {
                    Socket s = null;
                    try {
                        s = server.accept();
                        handleClient(s);
                    } catch (Throwable ignored) {
                        if (closed) break;
                    } finally {
                        if (s != null) {
                            try { s.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }
        }, "gct-mod-srv");
        acceptThread.start();
        return port;
    }

    private void handleClient(Socket s) {
        try {
            s.setSoTimeout(3000);
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String first = br.readLine();
            if (first == null) return;
            if ("__CHOOSEPORT__".equals(first.trim())) {
                keyQueue.clear();
                listener.onWaitingKey(true);
                String reply = "CANCEL";
                try {
                    String k = keyQueue.poll(120, TimeUnit.SECONDS);
                    if (k != null) reply = k;
                } catch (InterruptedException ignored) {
                } finally {
                    listener.onWaitingKey(false);
                }
                OutputStream os = s.getOutputStream();
                os.write((reply + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                return;
            }
            listener.onLine(first);
            String line;
            while ((line = br.readLine()) != null) {
                listener.onLine(line);
            }
        } catch (Throwable ignored) {}
    }

    public void sendVolumeKey(boolean up) {
        keyQueue.offer(up ? "UP" : "DOWN");
    }

    public void close() {
        closed = true;
        keyQueue.offer("CANCEL");
        if (server != null) {
            try { server.close(); } catch (Throwable ignored) {}
        }
    }
}
