// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs commands with root. */
final class RootShell {
    private static final long TIMEOUT_S = 60L;

    enum Status {
        OK,
        /** No answer in time. The script may still be running: killing su does not stop it. */
        TIMEOUT,
        /** There is no su, root was refused, or the command failed. */
        FAILED
    }

    static final class Result {
        final Status status;
        final String output;

        Result(Status status, String output) {
            this.status = status;
            this.output = output;
        }
    }

    private RootShell() {}

    /** Blocks until the command ends or times out, so call it on a worker thread. */
    static Result run(String command) {
        Process process;
        try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        } catch (IOException e) {
            return new Result(Status.FAILED, "");
        }
        // Read while the command runs: a full pipe would block it until the timeout.
        ByteArrayOutputStream collected = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> collect(process, collected), "HyperBackport-RootOutput");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new Result(Status.TIMEOUT, text(collected));
            }
            reader.join(2000L);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            return new Result(Status.TIMEOUT, text(collected));
        }
        String output = text(collected);
        return new Result(process.exitValue() == 0 ? Status.OK : Status.FAILED, output);
    }

    private static void collect(Process process, ByteArrayOutputStream out) {
        byte[] buffer = new byte[4096];
        try (InputStream in = process.getInputStream()) {
            int count;
            while ((count = in.read(buffer)) != -1) {
                synchronized (out) {
                    out.write(buffer, 0, count);
                }
            }
        } catch (IOException ignored) {
            // The process was killed after the timeout.
        }
    }

    private static String text(ByteArrayOutputStream out) {
        synchronized (out) {
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
