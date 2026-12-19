package jp.consoleshare.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Bound only to the hotspot IP. HTTP/1.1 and HTTPS CONNECT; no UDP. */
final class HttpProxy implements AutoCloseable {
    interface Connector { Socket connect(String host, int port) throws IOException; }
    private final ServerSocket listener;
    private final Connector connector;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Semaphore slots = new Semaphore(24);
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    HttpProxy(InetAddress ip, int port, Connector connector) throws IOException {
        this.connector = connector;
        listener = new ServerSocket();
        try { listener.bind(new InetSocketAddress(ip, port)); }
        catch (IOException e) { listener.close(); throw e; }
        pool.execute(this::accept);
    }
    int port() { return listener.getLocalPort(); }
    private void accept() {
        while (!closed) {
            try {
                Socket client = listener.accept();
                if (!slots.tryAcquire()) { client.close(); continue; }
                sockets.add(client);
                try { pool.execute(() -> { try { handle(client); } finally { slots.release(); } }); }
                catch (RejectedExecutionException e) { dispose(client); slots.release(); }
            } catch (IOException e) { if (!closed) close(); return; }
        }
    }
    private void handle(Socket client) {
        Socket upstream = null;
        boolean responseStarted = false;
        try {
            client.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(client.getInputStream());
            OutputStream out = client.getOutputStream();
            String request = line(in);
            if (request == null) return;
            String[] parts = request.split(" ", 3);
            if (parts.length != 3 || !parts[0].matches("[A-Z]{1,20}") || !parts[2].matches("HTTP/1\\.[01]")) throw new IllegalArgumentException("Invalid request");
            boolean tunnel = parts[0].equals("CONNECT");
            Map<String,String> headers = new LinkedHashMap<>();
            int total = request.length();
            for (;;) {
                String header = line(in);
                if (header == null) throw new EOFException();
                if (header.isEmpty()) break;
                total += header.length();
                if (total > 32768) throw new IllegalArgumentException("Headers too large");
                int colon = header.indexOf(':');
                if (colon < 1) throw new IllegalArgumentException("Invalid header");
                String name = header.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = header.substring(colon+1).trim();
                if (!name.matches("[!#$%&'*+.^_`|~0-9a-z-]+") || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) throw new IllegalArgumentException("Invalid header");
                if (headers.containsKey(name)) {
                    if (name.equals("content-length") || name.equals("host")) throw new IllegalArgumentException("Duplicate header");
                    value = headers.get(name) + ", " + value;
                }
                headers.put(name,value);
            }
            URI uri = URI.create(tunnel ? "https://" + parts[1] : parts[1]);
            String host = uri.getHost();
            int port = uri.getPort() == -1 ? (tunnel ? 443 : 80) : uri.getPort();
            if (host == null || uri.getUserInfo() != null || (tunnel ? port != 443 : !"http".equalsIgnoreCase(uri.getScheme()) || port != 80)) throw new IllegalArgumentException("Only HTTP 80 and CONNECT 443 supported");
            if (tunnel && (uri.getRawPath() != null && !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null)) throw new IllegalArgumentException("Invalid authority");
            if (!tunnel && headers.getOrDefault("connection", "").toLowerCase(Locale.ROOT).contains("content-length")) throw new IllegalArgumentException("Invalid connection header");
            if (!tunnel && headers.containsKey("transfer-encoding")) throw new IllegalArgumentException("Chunked requests not supported");
            long length = tunnel ? 0 : Long.parseLong(headers.getOrDefault("content-length", "0"));
            if (length < 0) throw new IllegalArgumentException("Invalid content length");
            upstream = connector.connect(host, port);
            sockets.add(upstream);
            upstream.setSoTimeout(90_000);
            client.setSoTimeout(90_000);
            if (tunnel) {
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); out.flush(); responseStarted = true;
                final Socket peer = upstream;
                Future<?> upload = pool.submit(() -> { try { in.transferTo(peer.getOutputStream()); peer.shutdownOutput(); } catch(IOException ignored) {} });
                try { peer.getInputStream().transferTo(out); out.flush(); } finally { dispose(peer); dispose(client); upload.cancel(true); }
            } else {
                String path = uri.getRawPath(); if (path == null || path.isEmpty()) path = "/";
                if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
                StringBuilder forwarded = new StringBuilder(parts[0] + " " + path + " HTTP/1.1\r\nHost: " + uri.getRawAuthority() + "\r\nConnection: close\r\n");
                Set<String> skip = new HashSet<>(Arrays.asList("host","connection","proxy-connection","proxy-authorization","keep-alive","upgrade","te","trailer","expect"));
                for (String n : headers.getOrDefault("connection", "").split(",")) skip.add(n.trim().toLowerCase(Locale.ROOT));
                for (Map.Entry<String,String> h : headers.entrySet()) if (!skip.contains(h.getKey())) forwarded.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
                OutputStream target = upstream.getOutputStream();
                target.write(forwarded.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
                if (length > 0 && "100-continue".equalsIgnoreCase(headers.get("expect"))) { out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); out.flush(); }
                byte[] buf = new byte[8192];
                while (length > 0) { int n = in.read(buf, 0, (int)Math.min(buf.length, length)); if (n < 0) throw new EOFException(); target.write(buf,0,n); length -= n; }
                target.flush(); responseStarted = true; upstream.getInputStream().transferTo(out); out.flush();
            }
        } catch (Exception e) {
            if (!responseStarted) try { client.getOutputStream().write((e instanceof IllegalArgumentException ? "HTTP/1.1 400 Bad Request" : "HTTP/1.1 502 Bad Gateway").concat("\r\nConnection: close\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII)); } catch (IOException ignored) {}
        } finally { dispose(upstream); dispose(client); }
    }
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int n;
        while ((n = in.read()) != -1) {
            if (n == '\n') { String s = b.toString("ISO-8859-1"); return s.endsWith("\r") ? s.substring(0,s.length()-1) : s; }
            if (b.size() >= 8192) throw new IllegalArgumentException("Line too long");
            b.write(n);
        }
        if (b.size() == 0) return null;
        throw new EOFException();
    }
    private void dispose(Socket s) { if (s != null) { sockets.remove(s); try { s.close(); } catch (IOException ignored) {} } }
    @Override public void close() { closed = true; try { listener.close(); } catch (IOException ignored) {} for (Socket s : sockets) dispose(s); pool.shutdownNow(); }
}
