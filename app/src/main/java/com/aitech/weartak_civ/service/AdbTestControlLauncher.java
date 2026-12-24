package com.aitech.weartak_civ.service;

import android.app.BroadcastOptions;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import com.aitech.weartak_civ.presentation.HomeGridTransfer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Shell-side launcher; the receiver independently authenticates the broadcast sender. */
public final class AdbTestControlLauncher {
    private static final String ACTION = "com.aitech.weartak_civ.action.ADB_TEST_CONTROL";

    public static void main(String[] args) {
        String requestId = UUID.randomUUID().toString();
        try {
            run(args, requestId);
        } catch (Exception error) {
            Log.w("WearTAK-AdbTest", "request=" + requestId + " rejected=launcher");
            if (error instanceof GridUnresolvedException) {
                System.err.println("Grid import rejected: plugin packages unavailable; grid unchanged.");
            } else {
                System.err.println("Request " + requestId + " rejected: " + error.getClass().getSimpleName());
            }
            System.exit(1);
        }
    }

    private static void run(String[] args, String requestId) throws Exception {
        if (Process.myUid() != Process.SHELL_UID || args.length < 2 || args.length > 18) {
            throw new IllegalArgumentException("Invalid caller or arguments");
        }
        String target = args[0];
        if (!target.equals("com.weartak.wearos") && !target.equals("com.weartak.wearos.dev")) {
            throw new IllegalArgumentException("Invalid package");
        }
        String command = args[1];
        if (!isSupportedCommand(command)) {
            throw new IllegalArgumentException("Invalid command");
        }
        Intent intent = new Intent(ACTION).setClassName(target,
                "com.aitech.weartak_civ.service.AdbTestControlReceiver");
        intent.putExtra("command", command);
        intent.putExtra("request_id", requestId);
        Set<String> expected = command.equals("pli") ? Set.of("route")
                : command.equals("chat") ? Set.of("destination", "title", "message", "route")
                : command.equals("chat-received") ? Set.of("id")
                : command.equals("alert") ? Set.of("description", "route")
                : command.equals("cancel-alert") ? Set.of("uid", "route")
                : command.equals("point-drop") ? Set.of("type", "title", "latitude", "longitude", "route")
                : command.equals("point-remove") ? Set.of("uid", "route")
                : command.equals("server-remove") ? Set.of("name", "address", "port")
                : command.equals("server-edit-stage") ? Set.of("name", "address", "port", "new_address", "new_port")
                : command.equals("server-enroll") ? Set.of("name", "address", "port")
                : Set.of();
        Set<String> seen = new HashSet<>();
        for (int i = 2; i < args.length; i++) {
            int separator = args[i].indexOf('=');
            if (separator <= 0 || args[i].length() > 2048) throw new IllegalArgumentException("Invalid argument");
            String key = args[i].substring(0, separator);
            String value = args[i].substring(separator + 1);
            if (!expected.contains(key) || !seen.add(key)) throw new IllegalArgumentException("Invalid argument");
            if (key.equals("route") && !isSupportedRoute(value)) {
                throw new IllegalArgumentException("Invalid route");
            }
            intent.putExtra(key, value);
        }
        if (command.equals("point-drop")) {
            if (!seen.containsAll(Set.of("type", "title", "route"))
                    || seen.contains("latitude") != seen.contains("longitude")) {
                throw new IllegalArgumentException("Missing argument");
            }
        } else if (!seen.equals(expected)) throw new IllegalArgumentException("Missing argument");
        if (command.equals("server-enroll")) {
            JSONObject credentials = readCredentials(new InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
            intent.putExtra("username", credentials.getString("username"));
            intent.putExtra("password", credentials.getString("password"));
        } else if (command.equals("ca-stage")) {
            intent.putExtra("certificate", Base64.getEncoder().encodeToString(readCertificate(System.in)));
        } else if (command.equals("profile-set") || command.equals("profile-check")) {
            intent.putExtra("profile", Base64.getEncoder().encodeToString(readProfile(System.in)));
        } else if (command.equals("grid-import")) {
            intent.putExtra("grid", Base64.getEncoder().encodeToString(readGrid(System.in)));
        }
        String exportToken = command.equals("grid-export") ? UUID.randomUUID().toString() : null;
        if (exportToken != null) intent.putExtra("token", exportToken);
        Object manager = Class.forName("android.app.ActivityManager")
                .getMethod("getService").invoke(null);
        Method broadcast = null;
        for (Method candidate : Class.forName("android.app.IActivityManager").getMethods()) {
            if (candidate.getName().equals("broadcastIntentWithFeature")
                    && candidate.getParameterCount() == 16) {
                broadcast = candidate;
                break;
            }
        }
        if (broadcast == null) throw new IllegalStateException("Unsupported broadcast API");
        int result = (Integer) broadcast.invoke(manager, null, null, intent, null, null, 0,
                null, null, null, null, null, -1,
                BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle(),
                false, false, -2);
        if (result != 0) throw new IllegalStateException("Broadcast enqueue failed");
        Log.i("WearTAK-AdbTest", "request=" + requestId + " result=broadcast_enqueued");
        String response = awaitResult(requestId, command);
        if (exportToken != null) {
            if (!response.endsWith("result=grid_ready")) throw new IllegalStateException("Grid export not ready");
            System.out.write(readGridExport(target, exportToken));
            System.out.flush();
        } else {
            System.out.println(response);
        }
    }

    static boolean isSupportedRoute(String route) {
        return Set.of("tak", "multicast", "companion").contains(route);
    }

    static boolean isSupportedCommand(String command) {
        return Set.of("status", "companion-status", "companion-policy-status", "companion-enable", "companion-disable",
                "tak-endpoint-status", "server-status", "pli-status", "pli", "chat",
                "alert", "cancel-alert", "server-remove", "server-enroll", "server-edit-stage", "point-drop", "point-remove",
                "ca-stage", "ca-stage-clear", "chat-received", "profile-set", "profile-check",
                "grid-import", "grid-export").contains(command);
    }

    static byte[] readGridExport(String target, String token) throws Exception {
        String uri = "content://" + target + ".adb-grid/grid?token=" + token;
        java.lang.Process content = new ProcessBuilder("/system/bin/content", "read", "--uri", uri)
                .redirectErrorStream(true).start();
        ExecutorService reader = Executors.newSingleThreadExecutor();
        try {
            Future<byte[]> output = reader.submit(() -> content.getInputStream().readNBytes(16 * 1024 + 1));
            if (!content.waitFor(10, TimeUnit.SECONDS)) throw new IllegalStateException("Grid export timed out");
            byte[] bytes = output.get(2, TimeUnit.SECONDS);
            if (content.exitValue() != 0) throw new IllegalStateException("Grid export failed");
            return validateGridExport(bytes);
        } finally {
            content.destroyForcibly();
            try {
                content.getInputStream().close();
            } finally {
                reader.shutdownNow();
            }
        }
    }

    static byte[] validateGridExport(byte[] bytes) {
        if (bytes.length > 16 * 1024 || HomeGridTransfer.INSTANCE.parse(bytes) == null) {
            throw new IllegalStateException("Grid export incomplete");
        }
        return bytes;
    }

    static byte[] readGrid(InputStream input) throws Exception {
        byte[] bytes = input.readNBytes(16 * 1024 + 1);
        if (bytes.length == 0 || bytes.length > 16 * 1024) throw new IllegalArgumentException("Invalid grid size");
        return bytes;
    }

    static byte[] readProfile(InputStream input) throws Exception {
        byte[] bytes = input.readNBytes(2049);
        if (bytes.length == 0 || bytes.length > 2048) {
            throw new IllegalArgumentException("Invalid profile size");
        }
        return bytes;
    }

    static byte[] readCertificate(InputStream input) throws Exception {
        byte[] bytes = input.readNBytes(64 * 1024 + 1);
        if (bytes.length == 0 || bytes.length > 64 * 1024) {
            throw new IllegalArgumentException("Invalid certificate size");
        }
        return bytes;
    }

    static JSONObject readCredentials(Reader reader) throws Exception {
        StringBuilder input = new StringBuilder();
        int c;
        while ((c = reader.read()) != -1 && c != '\n') {
            if (input.length() >= 1024) throw new IllegalArgumentException("Credentials too long");
            input.append((char) c);
        }
        JSONObject credentials = new JSONObject(input.toString());
        if (credentials.length() != 2 || !(credentials.opt("username") instanceof String)
                || !(credentials.opt("password") instanceof String)) {
            throw new IllegalArgumentException("Invalid credentials");
        }
        return credentials;
    }

    private static String awaitResult(String requestId, String command) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            java.lang.Process logcat = new ProcessBuilder("/system/bin/logcat", "-d", "-t", "1000",
                    "-v", "raw", "-s", "WearTAK-AdbTest:I", "*:S").start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(logcat.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String result = matchingResult(requestId, command, line);
                    if (result != null) return result;
                }
            } finally {
                logcat.destroy();
            }
            if (logcat.waitFor() != 0) throw new IllegalStateException("Unable to read logcat");
            Thread.sleep(250);
        }
        throw new IllegalStateException("No result; check opt-in and logcat");
    }

    static final class GridUnresolvedException extends IllegalStateException {}

    static String matchingResult(String requestId, String command, String line) throws Exception {
        if (command.equals("grid-import")
                && line.startsWith("request=" + requestId + " rejected=grid_unresolved_plugins ")) {
            throw new GridUnresolvedException();
        }
        if (line.startsWith("request=" + requestId + " rejected=")
                || line.startsWith("request=" + requestId + " result=error")) {
            throw new IllegalStateException("Request rejected or failed");
        }
        boolean jsonDiagnostic = Set.of("companion-status", "companion-policy-status", "companion-enable", "companion-disable", "tak-endpoint-status",
                "server-status", "chat-received", "profile-check").contains(command);
        if (!jsonDiagnostic
                && line.startsWith("request=" + requestId + " result=")
                && !line.endsWith("result=broadcast_enqueued")) {
            if (Set.of("pli", "chat", "alert", "cancel-alert", "point-drop", "point-remove").contains(command)
                    && !line.contains("result=route_offered")) {
                throw new IllegalStateException("Message was not offered");
            }
            if (command.equals("server-remove") && !line.contains("result=removed")) {
                throw new IllegalStateException("Server was not removed");
            }
            if (command.equals("server-edit-stage") && !line.contains("result=edit_staged")) {
                throw new IllegalStateException("Server edit was not staged");
            }
            if (command.equals("server-enroll") && !line.contains("result=saved")) {
                throw new IllegalStateException("Server was not saved");
            }
            if (command.equals("ca-stage") && !line.contains("result=staged")) {
                throw new IllegalStateException("Certificate was not staged");
            }
            if (command.equals("ca-stage-clear") && !line.contains("result=cleared")) {
                throw new IllegalStateException("Staged certificate was not cleared");
            }
            if (command.equals("profile-set") && !line.contains("result=applied")) {
                throw new IllegalStateException("Profile was not applied");
            }
            if (command.equals("grid-import") && !line.contains("result=applied")) {
                throw new IllegalStateException("Grid was not applied");
            }
            if (command.equals("grid-export") && !line.contains("result=grid_ready")) {
                throw new IllegalStateException("Grid export was not authorized");
            }
            return line;
        }
        if (jsonDiagnostic
                && line.contains("\"requestId\":\"" + requestId + "\"")) {
            JSONObject result = new JSONObject(line);
            if (requestId.equals(result.optString("requestId"))
                    && command.equals(result.optString("command"))) return result.toString();
        }
        return null;
    }

    private AdbTestControlLauncher() {}
}
