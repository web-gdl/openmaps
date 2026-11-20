package com.webgdl.mapa;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.List;

/**
 * Avisos de voz grabados (el estéreo no trae motor de voz). Pide el audio como guía de
 * navegación para que el sistema atenúe la música mientras habla.
 */
final class Voice {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private final AudioManager am;
    private final AudioAttributes attrs;
    private final AudioFocusRequest focus;
    private MediaPlayer player;
    private boolean speaking, hasFocus;

    Voice(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                    public void onAudioFocusChange(int change) { }
                }, main).build();
    }

    boolean enabled() { return App.self.prefs.getBoolean("voz", true); }
    void setEnabled(boolean on) { App.self.prefs.edit().putBoolean("voz", on).apply(); if (!on) silence(); }

    void say(List<String> clips) { say(clips, false); }
    /** force: reproducir aunque la voz esté apagada (botón «Probar voz»). */
    void say(List<String> clips, boolean force) {
        if (clips == null || clips.isEmpty() || (!force && !enabled())) return;
        // Un aviso nuevo sustituye a lo que quedara en cola; lo que suena termina su frase.
        queue.clear();
        queue.addAll(clips);
        if (!speaking) { speaking = true; main.removeCallbacks(release); next(); }
    }
    void silence() {
        queue.clear();
        stopPlayer();
        speaking = false;
        abandon();
    }

    private void next() {
        stopPlayer();
        final String clip = queue.pollFirst();
        if (clip == null) {
            speaking = false;
            main.postDelayed(release, 400);
            return;
        }
        try {
            File f = file(clip);
            if (f == null) { next(); return; }
            if (!hasFocus && am != null) { am.requestAudioFocus(focus); hasFocus = true; }
            MediaPlayer p = new MediaPlayer();
            player = p;
            p.setAudioAttributes(attrs);
            p.setDataSource(f.getPath());
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) { try { if (mp == player) mp.start(); } catch (RuntimeException e) { next(); } }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer mp) { if (mp == player) next(); }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) { if (mp == player) next(); return true; }
            });
            p.prepareAsync();
        } catch (Exception e) {
            next();
        }
    }
    private final Runnable release = new Runnable() { public void run() { if (!speaking) abandon(); } };
    private void abandon() {
        if (hasFocus && am != null) { try { am.abandonAudioFocusRequest(focus); } catch (RuntimeException ignored) { } }
        hasFocus = false;
    }
    private void stopPlayer() {
        MediaPlayer p = player;
        player = null;
        if (p != null) { try { p.reset(); p.release(); } catch (RuntimeException ignored) { } }
    }

    /** Copia el clip de assets a la caché la primera vez (MediaPlayer necesita un archivo real). */
    private File file(String clip) {
        File dir = new File(ctx.getCacheDir(), "voz-" + BuildInfo.VERSION_CODE);
        File f = new File(dir, clip + ".ogg");
        if (f.length() > 0) return f;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            InputStream in = ctx.getAssets().open("voz/" + clip + ".ogg");
            File tmp = new File(dir, clip + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close(); in.close();
            return tmp.renameTo(f) ? f : null;
        } catch (Exception e) {
            return null;
        }
    }
}
