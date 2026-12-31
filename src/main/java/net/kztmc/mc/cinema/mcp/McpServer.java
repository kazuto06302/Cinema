package net.kztmc.mc.cinema.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import net.kztmc.mc.cinema.Dev;

/**
 * A small MCP server (Streamable HTTP) that does not depend on Minecraft.
 * It only listens on 127.0.0.1 and refuses requests without the bearer token or from web pages.
 * Supports the 2026-07-28 spec, with a version per request, and the older one starting with initialize.
 */
public final class McpServer {
    /** call runs on the thread of the request */
    public interface Tools {
        JsonArray list();

        /** Returns {content, isError}, or null if there is no such tool */
        JsonObject call(String name, JsonObject arguments);
    }

    static final String MODERN = "2026-07-28";
    static final List<String> LEGACY = List.of("2025-11-25", "2025-06-18", "2025-03-26");
    private static final String META = "io.modelcontextprotocol/";
    private static final int MAX_BODY = 1024 * 1024;
    private static final int MAX_HEAD = 32 * 1024;
    private static final int READ_TIMEOUT_MS = 15_000;

    private record Reply(int status, String body) {}

    private static final class BadRequest extends IOException {
        final int status;

        BadRequest(int status) {
            this.status = status;
        }
    }

    private final Tools tools;
    private final String version;
    private final String instructions;
    private final byte[] authorization;
    private final ServerSocket socket;
    private final Semaphore slots = new Semaphore(16);   // Concurrent requests

    /** Throws if the port cannot be used */
    public McpServer(int port, String token, String version, String instructions, Tools tools) throws IOException {
        this.tools = tools;
        this.version = version;
        this.instructions = instructions;
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        socket = new ServerSocket();
        try {
            socket.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port), 16);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
        Thread.ofPlatform().daemon().name("Cinema-MCP").start(this::accept);
    }

    public int port() {
        return socket.getLocalPort();
    }

    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Already closed
        }
    }

    private void accept() {
        while (!socket.isClosed()) {
            Socket client;
            try {
                client = socket.accept();
            } catch (IOException e) {
                if (socket.isClosed()) return;
                continue;
            }
            if (!slots.tryAcquire()) {
                closeQuietly(client);
                continue;
            }
            Thread.ofVirtual().name("Cinema-MCP-request").start(() -> {
                try (client) {
                    client.setSoTimeout(READ_TIMEOUT_MS);
                    serve(client);
                } catch (IOException ignored) {
                    // The client disconnected
                } finally {
                    slots.release();
                }
            });
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Nothing to do
        }
    }

    private void serve(Socket client) throws IOException {
        InputStream in = new BufferedInputStream(client.getInputStream());
        OutputStream out = client.getOutputStream();
        Reply reply;
        try {
            reply = answer(in, out);
        } catch (BadRequest e) {
            reply = new Reply(e.status, "");
        }
        if (reply.status() >= 400) Dev.log("MCP", "request refused with HTTP {}", reply.status());
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        StringBuilder head = new StringBuilder("HTTP/1.1 ").append(reply.status()).append(' ').append(reason(reply.status())).append("\r\n");
        if (body.length > 0) head.append("Content-Type: application/json\r\n");
        if (reply.status() == 405) head.append("Allow: POST\r\n");
        if (reply.status() == 401) head.append("WWW-Authenticate: Bearer\r\n");
        head.append("Content-Length: ").append(body.length).append("\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
        // Closing right after refusing a request can lose the reply, so read a little of the rest first
        client.shutdownOutput();
        client.setSoTimeout(500);
        byte[] rest = new byte[8192];
        long left = MAX_BODY * 2L;
        while (left > 0) {
            int n = in.read(rest);
            if (n < 0) break;
            left -= n;
        }
    }

    private Reply answer(InputStream in, OutputStream out) throws IOException {
        int[] room = {MAX_HEAD};
        String[] request = line(in, room).split(" ");
        if (request.length != 3 || !request[2].startsWith("HTTP/1.")) return new Reply(400, "");
        Map<String, String> headers = new HashMap<>();
        for (String s = line(in, room); !s.isEmpty(); s = line(in, room)) {
            int colon = s.indexOf(':');
            if (colon <= 0) return new Reply(400, "");
            headers.put(s.substring(0, colon).toLowerCase(Locale.ROOT), s.substring(colon + 1).strip());
        }
        // Keeps web pages from controlling this server (DNS rebinding)
        if (!local(headers.get("host")) || headers.containsKey("origin") && !localOrigin(headers.get("origin"))) return new Reply(403, "");
        byte[] given = headers.getOrDefault("authorization", "").getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(given, authorization)) return new Reply(401, "");
        String path = request[1].split("\\?", 2)[0];
        if (!path.equals("/mcp")) return new Reply(404, "");
        if (!request[0].equals("POST")) return new Reply(405, "");
        return message(new String(body(in, out, headers), StandardCharsets.UTF_8), headers);
    }

    private static String line(InputStream in, int[] room) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        while (true) {
            int b = in.read();
            if (b < 0) throw new IOException("closed");
            if (--room[0] < 0) throw new BadRequest(431);
            if (b == '\n') break;
            buffer.write(b);
        }
        String s = buffer.toString(StandardCharsets.UTF_8);
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    private static byte[] body(InputStream in, OutputStream out, Map<String, String> headers) throws IOException {
        boolean chunked = headers.getOrDefault("transfer-encoding", "").equalsIgnoreCase("chunked");
        int length = 0;
        if (!chunked) {
            try {
                length = Integer.parseInt(headers.getOrDefault("content-length", ""));
            } catch (NumberFormatException e) {
                throw new BadRequest(411);
            }
            if (length < 0) throw new BadRequest(400);
            if (length > MAX_BODY) throw new BadRequest(413);
        }
        if (headers.getOrDefault("expect", "").equalsIgnoreCase("100-continue")) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
        }
        if (!chunked) {
            byte[] data = in.readNBytes(length);
            if (data.length < length) throw new IOException("closed");
            return data;
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] room = {MAX_HEAD};
        while (true) {
            int size;
            try {
                size = Integer.parseInt(line(in, room).split(";", 2)[0].strip(), 16);
            } catch (NumberFormatException e) {
                throw new BadRequest(400);
            }
            if (size < 0) throw new BadRequest(400);
            if (size == 0) break;
            if (size > MAX_BODY - data.size()) throw new BadRequest(413);
            data.write(in.readNBytes(size));
            line(in, room);
        }
        while (!line(in, room).isEmpty()) { }   // Trailers are not used
        return data.toByteArray();
    }

    private static boolean local(String host) {
        if (host == null) return false;
        String name = host.replaceFirst(":\\d+$", "");
        return name.equals("127.0.0.1") || name.equalsIgnoreCase("localhost");
    }

    private static boolean localOrigin(String origin) {
        return origin.startsWith("http://") && local(origin.substring("http://".length()));
    }

    private static String reason(int status) {
        return switch (status) {
            case 200 -> "OK";
            case 202 -> "Accepted";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 411 -> "Length Required";
            case 413 -> "Content Too Large";
            case 431 -> "Request Header Fields Too Large";
            default -> "Error";
        };
    }

    private Reply message(String text, Map<String, String> headers) {
        JsonObject m;
        try {
            m = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException | StackOverflowError e) {
            return error(400, null, -32700, "Parse error", null);
        }
        String method = string(m.get("method"));
        if (method == null) return error(400, null, -32600, "Invalid request", null);
        JsonElement id = m.get("id");
        if (id == null) return new Reply(202, "");   // Notifications such as initialized get no reply
        if (!(id instanceof JsonPrimitive)) return error(400, null, -32600, "Invalid request", null);
        JsonObject params = m.get("params") instanceof JsonObject o ? o : new JsonObject();

        String sent = headers.get("mcp-protocol-version");
        String declared = params.get("_meta") instanceof JsonObject meta ? string(meta.get(META + "protocolVersion")) : null;
        boolean modern = declared != null || MODERN.equals(sent);
        if (modern) {
            if (sent == null || !sent.equals(declared)) return mismatch(id, "MCP-Protocol-Version");
            if (!declared.equals(MODERN)) return unsupported(id, declared);
            if (!method.equals(headers.get("mcp-method"))) return mismatch(id, "Mcp-Method");
            if (method.equals("tools/call")) {
                String name = string(params.get("name"));
                if (name == null || !name.equals(decode(headers.get("mcp-name")))) return mismatch(id, "Mcp-Name");
            }
        } else if (sent != null && !LEGACY.contains(sent) && !method.equals("initialize")) {
            return unsupported(id, sent);
        }

        JsonObject result;
        switch (method) {
            case "initialize" -> {
                if (modern) return unknown(id, method, true);
                String wanted = string(params.get("protocolVersion"));
                result = new JsonObject();
                result.addProperty("protocolVersion", LEGACY.contains(wanted) ? wanted : LEGACY.getFirst());
                result.add("capabilities", capabilities());
                result.add("serverInfo", info());
                result.addProperty("instructions", instructions);
            }
            case "server/discover" -> {
                if (!modern) return unknown(id, method, false);
                result = new JsonObject();
                JsonArray versions = new JsonArray();
                versions.add(MODERN);
                LEGACY.forEach(versions::add);
                result.add("supportedVersions", versions);
                result.add("capabilities", capabilities());
                result.addProperty("instructions", instructions);
            }
            case "ping" -> result = new JsonObject();
            case "tools/list" -> {
                result = new JsonObject();
                result.add("tools", tools.list());
            }
            case "tools/call" -> {
                String name = string(params.get("name"));
                JsonObject arguments = params.get("arguments") instanceof JsonObject a ? a : new JsonObject();
                result = name == null ? null : tools.call(name, arguments);
                if (result == null) return error(modern ? 400 : 200, id, -32602, "Unknown tool: " + name, null);
            }
            default -> {
                return unknown(id, method, modern);
            }
        }
        if (modern) {
            result.addProperty("resultType", "complete");
            JsonObject meta = new JsonObject();
            meta.add(META + "serverInfo", info());
            result.add("_meta", meta);
            if (!method.equals("tools/call")) {   // How long the result may be cached
                result.addProperty("ttlMs", 300_000);
                result.addProperty("cacheScope", "private");
            }
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("jsonrpc", "2.0");
        reply.add("id", id);
        reply.add("result", result);
        return new Reply(200, reply.toString());
    }

    private JsonObject info() {
        JsonObject o = new JsonObject();
        o.addProperty("name", "cinema");
        o.addProperty("version", version);
        return o;
    }

    private static JsonObject capabilities() {
        JsonObject o = new JsonObject();
        o.add("tools", new JsonObject());
        return o;
    }

    private static String string(JsonElement e) {
        return e instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    /** Decodes values in the =?base64?...?= form */
    private static String decode(String s) {
        if (s == null || !s.startsWith("=?base64?") || !s.endsWith("?=") || s.length() < 11) return s;
        try {
            return new String(Base64.getDecoder().decode(s.substring(9, s.length() - 2)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Reply unknown(JsonElement id, String method, boolean modern) {
        return error(modern ? 404 : 200, id, -32601, "Method not found: " + method, null);
    }

    private static Reply mismatch(JsonElement id, String header) {
        return error(400, id, -32020, "Header mismatch: " + header, null);
    }

    private static Reply unsupported(JsonElement id, String requested) {
        JsonObject data = new JsonObject();
        JsonArray versions = new JsonArray();
        versions.add(MODERN);
        LEGACY.forEach(versions::add);
        data.add("supported", versions);
        data.addProperty("requested", requested);
        return error(400, id, -32022, "Unsupported protocol version", data);
    }

    private static Reply error(int status, JsonElement id, int code, String message, JsonObject data) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        if (data != null) error.add("data", data);
        JsonObject reply = new JsonObject();
        reply.addProperty("jsonrpc", "2.0");
        if (id != null) reply.add("id", id);
        reply.add("error", error);
        return new Reply(status, reply.toString());
    }
}
