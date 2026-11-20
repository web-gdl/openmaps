package com.webgdl.mapa.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

/** Peticiones GET sencillas con identificación de la app (lo piden los servicios de OpenStreetMap). */
public final class Http {
    private Http() {}
    public static final String UA = "OpenMaps/1.2 (Android car stereo app; https://github.com/web-gdl/openmaps)";

    public static final class StatusException extends IOException {
        public final int code;
        public StatusException(int code) { super("HTTP " + code); this.code = code; }
    }

    public static byte[] get(String url, int maxBytes, int timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Language", "es-MX,es;q=0.9");
            c.setRequestProperty("Accept-Encoding", "gzip");
            int code = c.getResponseCode();
            if (code != 200) throw new StatusException(code);
            InputStream in = c.getInputStream();
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) throw new IOException("respuesta demasiado grande");
                out.write(buf, 0, n);
            }
            in.close();
            return out.toByteArray();
        } catch (IOException e) {
            c.disconnect();
            throw e;
        }
    }
    public static String getText(String url, int maxBytes, int timeoutMs) throws IOException {
        return new String(get(url, maxBytes, timeoutMs), "UTF-8");
    }
    public static String enc(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return s; }
    }
}
