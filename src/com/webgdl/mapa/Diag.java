package com.webgdl.mapa;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Registro corto de lo que pasa (rutas, búsquedas, GPS, errores) para verlo en Ajustes ▸ Diagnóstico. */
final class Diag {
    private Diag() {}
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static File crashFile;

    static synchronized void log(String s) {
        lines.addLast(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + s);
        while (lines.size() > 120) lines.pollFirst();
    }
    static void log(String what, Throwable t) {
        log(what + ": " + (t == null ? "?" : t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " — " + t.getMessage())));
    }
    static synchronized String dump() {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        return b.toString();
    }
    static String lastCrash() {
        try {
            if (crashFile == null || crashFile.length() == 0) return null;
            java.io.FileInputStream in = new java.io.FileInputStream(crashFile);
            byte[] buf = new byte[(int) Math.min(crashFile.length(), 6000)];
            int n = in.read(buf);
            in.close();
            return new String(buf, 0, Math.max(0, n), "UTF-8");
        } catch (Exception e) { return null; }
    }
    static void clearCrash() { if (crashFile != null) crashFile.delete(); }

    /** Guarda el último cierre inesperado y deja que el sistema siga su curso. */
    static void install(Context c) {
        crashFile = new File(c.getFilesDir(), "ultimo-cierre.txt");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    sw.write(new Date() + " · " + BuildInfo.VERSION + " · hilo " + t.getName() + "\n");
                    e.printStackTrace(new PrintWriter(sw));
                    FileOutputStream out = new FileOutputStream(crashFile);
                    out.write(sw.toString().getBytes("UTF-8"));
                    out.close();
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }
}
