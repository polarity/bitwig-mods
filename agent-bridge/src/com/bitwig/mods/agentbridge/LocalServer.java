package com.bitwig.mods.agentbridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class LocalServer {
    private static final int MAX_REQUEST = 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).serializeNulls().create();
    private final String token = newToken();

    void listen() {
        // Keep the read-only UI status reachable while a project request waits on Bitwig.
        var clients = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), work -> {
            var thread = new Thread(work, "BML-AgentBridge-Client");
            thread.setDaemon(true);
            return thread;
        });
        try (ServerSocket listener = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            publish(listener.getLocalPort());
            AgentBridge.MOD.log("local agent bridge ready on port " + listener.getLocalPort());
            while (true) {
                Socket socket = listener.accept();
                try {
                    clients.execute(() -> serve(socket));
                } catch (RejectedExecutionException overloaded) {
                    try {
                        socket.close();
                    } catch (IOException failure) {
                        AgentBridge.MOD.log("could not close excess local connection", failure);
                    }
                }
            }
        } catch (Throwable failure) {
            AgentBridge.MOD.log("local agent bridge unavailable", failure);
        } finally {
            clients.shutdown();
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(3000);
            handle(socket);
        } catch (IOException failure) {
            AgentBridge.MOD.log("local client I/O failed: " + failure.getMessage());
        }
    }

    private void handle(Socket socket) throws IOException {
        Object reply;
        try {
            String line = readRequest(socket);
            if (line == null) return;
            var request = new Arguments(JSON.fromJson(line, JsonObject.class));
            byte[] supplied = request.string("token").getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), supplied)) {
                throw new RequestError("unauthorized", "The endpoint token does not match this session.");
            }
            String method = request.string("method");
            JsonObject params = request.has("params") ? request.object("params") : new JsonObject();
            reply = Map.of("result", AgentBridge.dispatch(method, params));
        } catch (Exception failure) {
            Throwable cause = failure;
            while ((cause instanceof ExecutionException || cause instanceof CompletionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof RequestError error) {
                reply = error(error.code, error.getMessage());
            } else if (cause instanceof com.google.gson.JsonParseException) {
                reply = error("invalid_json", "Expected a single JSON object.");
            } else {
                AgentBridge.MOD.log("agent request failed", cause);
                reply = error("bitwig_error", "Bitwig could not complete the request. Check the mod log and re-read the project.");
            }
        }
        socket.getOutputStream().write((JSON.toJson(reply) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String readRequest(Socket socket) throws IOException {
        var input = new BufferedInputStream(socket.getInputStream());
        var line = new ByteArrayOutputStream();
        for (int next; (next = input.read()) != -1;) {
            if (next == '\n') return line.toString(StandardCharsets.UTF_8);
            if (line.size() >= MAX_REQUEST) throw new RequestError("request_too_large", "Request exceeds 1 MiB.");
            line.write(next);
        }
        return null;
    }

    private void publish(int port) throws IOException {
        Path endpoint = AgentBridge.MOD.resource("endpoint");
        Path parent = endpoint.getParent();
        Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, ".endpoint-", ".json");
        try {
            Files.writeString(temp, JSON.toJson(Map.of("port", port, "token", token, "protocol", 1,
                    "pid", ProcessHandle.current().pid())), StandardCharsets.UTF_8);
            try {
                Files.move(temp, endpoint, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException failure) {
                Files.move(temp, endpoint, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static Map<String, Object> error(String code, String message) {
        return Map.of("error", Map.of("code", code, "message", message));
    }
}
