package com.smarthome.tvbridge;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A deliberately tiny HTTP/1.1 server (one request per connection) so the TV side stays
 * light: no libraries, a small fixed thread pool, 64 KB request limit.
 */
final class WebServer implements Runnable {

    interface Handler {
        Response handle(Request r) throws Exception;
    }

    static final class Request {
        String method, path;
        final Map<String, String> query = new HashMap<>();
        final Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];

        JSONObject json() throws Exception {
            String s = new String(body, StandardCharsets.UTF_8).trim();
            return new JSONObject(s.isEmpty() ? "{}" : s);
        }
    }

    static final class Response {
        final int status;
        final String type;
        final byte[] body;

        Response(int status, String type, byte[] body) {
            this.status = status;
            this.type = type;
            this.body = body;
        }

        static Response json(int status, Object json) {
            return new Response(status, "application/json; charset=utf-8",
                    json.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final int MAX_BODY = 64 * 1024;
    private final int port;
    private final Handler handler;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private volatile ServerSocket socket;

    WebServer(int port, Handler handler) {
        this.port = port;
        this.handler = handler;
    }

    void start() {
        Thread t = new Thread(this, "tvbridge-http");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    @Override
    public void run() {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(port));
            socket = s;
            while (!s.isClosed()) {
                final Socket c = s.accept();
                pool.execute(() -> serve(c));
            }
        } catch (IOException ignored) {
            // socket closed on stop()
        }
    }

    private void serve(Socket c) {
        try (Socket client = c) {
            client.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(client.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;

            Request r = new Request();
            r.method = parts[0].toUpperCase(Locale.ROOT);
            String target = parts[1];
            int q = target.indexOf('?');
            r.path = q >= 0 ? target.substring(0, q) : target;
            if (q >= 0) {
                for (String kv : target.substring(q + 1).split("&")) {
                    int eq = kv.indexOf('=');
                    if (eq > 0) r.query.put(decode(kv.substring(0, eq)), decode(kv.substring(eq + 1)));
                }
            }
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) r.headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            int len = 0;
            try { len = Integer.parseInt(r.headers.getOrDefault("content-length", "0")); } catch (NumberFormatException ignored) { }
            if (len > MAX_BODY) { write(client.getOutputStream(), Response.json(413, err("too large"))); return; }
            if (len > 0) {
                byte[] b = new byte[len];
                int off = 0;
                while (off < len) {
                    int n = in.read(b, off, len - off);
                    if (n < 0) break;
                    off += n;
                }
                r.body = b;
            }

            Response resp;
            try {
                resp = handler.handle(r);
            } catch (Exception e) {
                resp = Response.json(500, err(String.valueOf(e.getMessage())));
            }
            write(client.getOutputStream(), resp);
        } catch (IOException ignored) {
        }
    }

    static JSONObject err(String msg) {
        JSONObject o = new JSONObject();
        try { o.put("ok", false).put("error", msg); } catch (Exception ignored) { }
        return o;
    }

    private static void write(OutputStream out, Response r) throws IOException {
        String head = "HTTP/1.1 " + r.status + " " + reason(r.status) + "\r\n"
                + "Content-Type: " + r.type + "\r\n"
                + "Content-Length: " + r.body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(r.body);
        out.flush();
    }

    private static String reason(int s) {
        switch (s) {
            case 200: return "OK";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 413: return "Payload Too Large";
            default: return "Error";
        }
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    /** Reads one CRLF-terminated line (max 8 KB). */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
            if (buf.size() > 8192) throw new IOException("line too long");
        }
        if (b == -1 && buf.size() == 0) return null;
        return buf.toString("UTF-8");
    }
}
