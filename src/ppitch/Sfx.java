package ppitch;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/** Synthesizes all sounds and music at first launch (no audio assets shipped). */
public class Sfx {
    static final int SR = 22050;
    public static final int KICK = 0, PASS = 1, TACKLE = 2, SAVE = 3, GOAL = 4, WHISTLE = 5, POWER = 6, CLICK = 7, HIT = 8, WIN = 9, LOSE = 10, CHEER = 11, OOH = 12, POST = 13;
    SoundPool pool; int[] ids = new int[14]; MediaPlayer music, crowd; int track = -1; Context ctx; public boolean sfxOn = true, musicOn = true;

    public Sfx(Context c) {
        ctx = c;
        try {
            pool = new SoundPool.Builder().setMaxStreams(6).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            File dir = new File(c.getCacheDir(), "snd"); dir.mkdirs();
            short[][] s = new short[14][];
            s[KICK] = kick(); s[PASS] = tone(500, 330, 0.09f, 0.5f); s[TACKLE] = noise(0.12f, 0.6f); s[SAVE] = noise(0.1f, 0.35f);
            s[GOAL] = arp(new float[]{523, 659, 784, 1047, 784, 1047}, 0.11f); s[WHISTLE] = whistle(); s[POWER] = tone(300, 1200, 0.28f, 0.45f);
            s[CLICK] = tone(800, 800, 0.04f, 0.4f); s[HIT] = noise(0.2f, 0.7f); s[WIN] = arp(new float[]{523, 659, 784, 1047, 1319}, 0.13f); s[LOSE] = arp(new float[]{392, 349, 330, 262}, 0.17f);
            s[CHEER] = cheer(2.4f, 0.55f, true); s[OOH] = cheer(1.1f, 0.35f, false); s[POST] = post();
            for (int i = 0; i < 14; i++) { File f = new File(dir, "s" + i + ".wav"); if (!f.exists()) writeWav(f, s[i]); ids[i] = pool.load(f.getAbsolutePath(), 1); }
            for (int k = 0; k < 2; k++) { File mf = new File(dir, "music" + k + ".wav"); if (!mf.exists()) writeWav(mf, music(k)); }
            File cf = new File(dir, "crowd.wav"); if (!cf.exists()) writeWav(cf, crowdLoop());
            crowd = new MediaPlayer(); crowd.setDataSource(cf.getAbsolutePath()); crowd.setLooping(true); crowd.setVolume(0.22f, 0.22f); crowd.prepare();
            setTrack(0);
        } catch (Throwable e) { pool = null; music = null; }
    }

    public void play(int id) { if (sfxOn && pool != null) pool.play(ids[id], 1f, 1f, 1, 0, 1f); }
    public void setTrack(int t) {
        try {
            if (t == track) return; track = t; boolean was = music != null && music.isPlaying(); if (music != null) music.release();
            music = new MediaPlayer(); music.setDataSource(new File(ctx.getCacheDir(), "snd/music" + t + ".wav").getAbsolutePath()); music.setLooping(true); music.setVolume(t == 0 ? 0.3f : 0.28f, t == 0 ? 0.3f : 0.28f); music.prepare();
            if (was || musicOn) { if (musicOn) music.start(); }
        } catch (Throwable e) { music = null; }
    }
    /** Crowd volume multiplier (1 = normal). Used to swell the roar on goals and settle it after. */
    public void setCrowdLevel(float v) { try { if (crowd != null) crowd.setVolume(0.22f * v, 0.22f * v); } catch (Throwable e) {} }
    public void setCrowd(boolean on) { try { if (crowd == null) return; if (on && sfxOn) { if (!crowd.isPlaying()) crowd.start(); } else if (crowd.isPlaying()) crowd.pause(); } catch (Throwable e) {} }
    public void startMusic() { try { if (musicOn && music != null && !music.isPlaying()) music.start(); } catch (Throwable e) {} }
    public void pauseMusic() { try { if (music != null && music.isPlaying()) music.pause(); } catch (Throwable e) {} }
    public void setMusic(boolean on) { musicOn = on; if (on) startMusic(); else pauseMusic(); }
    public void release() { try { if (music != null) music.release(); if (crowd != null) crowd.release(); if (pool != null) pool.release(); } catch (Throwable e) {} }

    static short[] tone(float f0, float f1, float dur, float vol) {
        int n = (int) (SR * dur); short[] o = new short[n]; double ph = 0;
        for (int i = 0; i < n; i++) { float t = i / (float) n; double f = f0 + (f1 - f0) * t; ph += 2 * Math.PI * f / SR; double env = Math.min(1, t * 20) * (1 - t); o[i] = (short) (Math.sin(ph) * env * vol * 32000); }
        return o;
    }
    static short[] noise(float dur, float vol) {
        int n = (int) (SR * dur); short[] o = new short[n]; Random r = new Random(5); float lp = 0;
        for (int i = 0; i < n; i++) { float t = i / (float) n; lp += (r.nextFloat() * 2 - 1 - lp) * 0.35f; o[i] = (short) (lp * (1 - t) * (1 - t) * vol * 32000); }
        return o;
    }
    static short[] kick() {
        int n = (int) (SR * 0.14f); short[] o = new short[n]; double ph = 0; Random r = new Random(9);
        for (int i = 0; i < n; i++) { float t = i / (float) n; ph += 2 * Math.PI * (160 - 110 * t) / SR; double e = (1 - t) * (1 - t); o[i] = (short) ((Math.sin(ph) * 0.8 + (r.nextFloat() - 0.5) * 0.3 * (1 - t * 3 > 0 ? 1 : 0)) * e * 26000); }
        return o;
    }
    static short[] whistle() {
        int n = (int) (SR * 0.5f); short[] o = new short[n]; double ph = 0;
        for (int i = 0; i < n; i++) { float t = i / (float) n; double trem = 0.6 + 0.4 * Math.sin(2 * Math.PI * 28 * i / SR); ph += 2 * Math.PI * 2700 / SR; o[i] = (short) (Math.sin(ph) * trem * Math.min(1, t * 30) * (1 - t * t) * 0.4 * 32000); }
        return o;
    }
    static short[] arp(float[] notes, float each) {
        int per = (int) (SR * each); short[] o = new short[per * notes.length + per];
        for (int k = 0; k < notes.length; k++) { double ph = 0; for (int i = 0; i < per * 2 && k * per + i < o.length; i++) { float t = i / (float) (per * 2); ph += 2 * Math.PI * notes[k] / SR; int idx = k * per + i; double v = (Math.sin(ph) + 0.4 * Math.sin(ph * 2)) * (1 - t) * 0.25 * 32000; o[idx] = (short) Math.max(-32000, Math.min(32000, o[idx] + v)); } }
        return o;
    }

    static short[] cheer(float dur, float vol, boolean roar) {
        int n = (int) (SR * dur); short[] o = new short[n]; Random r = new Random(roar ? 21 : 22); float lp = 0, lp2 = 0;
        for (int i = 0; i < n; i++) { float t = i / (float) n; float env = roar ? (float) Math.min(1, t * 6) * (float) Math.pow(1 - t, 1.3) : (float) Math.sin(Math.PI * t);
            lp += (r.nextFloat() * 2 - 1 - lp) * 0.18f; lp2 += (lp - lp2) * 0.5f; float shim = 0.75f + 0.25f * (float) Math.sin(2 * Math.PI * (5 + 3 * t) * i / SR);
            o[i] = (short) Math.max(-32000, Math.min(32000, lp2 * 3.2f * env * shim * vol * 32000)); }
        return o;
    }
    static short[] post() { int n = (int) (SR * 0.35f); short[] o = new short[n]; double ph = 0; for (int i = 0; i < n; i++) { float t = i / (float) n; ph += 2 * Math.PI * (880 - 120 * t) / SR; o[i] = (short) ((Math.sin(ph) + 0.5 * Math.sin(ph * 2.76)) * Math.exp(-t * 7) * 0.4 * 32000); } return o; }
    static short[] crowdLoop() {
        int n = SR * 6, fade = SR / 2; float[] raw = new float[n + fade]; Random r = new Random(77); float lp = 0, lp2 = 0;
        for (int i = 0; i < raw.length; i++) { lp += (r.nextFloat() * 2 - 1 - lp) * 0.12f; lp2 += (lp - lp2) * 0.4f; raw[i] = lp2; }
        short[] o = new short[n];
        for (int i = 0; i < n; i++) { float v = raw[i]; if (i < fade) { float a = i / (float) fade; v = raw[i] * a + raw[n + i] * (1 - a); }
            float swell = 0.7f + 0.3f * (float) Math.sin(2 * Math.PI * i / n * 2); o[i] = (short) Math.max(-32000, Math.min(32000, v * 3.0f * swell * 0.5f * 32000)); }
        return o;
    }
    static short[] music(int kind) {
        float bpm = kind == 0 ? 92 : 128; float beat = 60f / bpm; int bars = 8; int total = (int) (SR * beat * 4 * bars); float[] mix = new float[total];
        int[][] prog = kind == 0 ? new int[][]{{60, 64, 67}, {57, 60, 64}, {53, 57, 60}, {55, 59, 62}} : new int[][]{{57, 60, 64}, {53, 57, 60}, {48, 52, 55}, {55, 59, 62}};
        for (int bar = 0; bar < bars; bar++) {
            int[] ch = prog[bar % 4];
            for (int b = 0; b < 8; b++) { // eighth notes arpeggio
                int note = ch[b % 3] + (b >= 6 ? 12 : 0); int start = (int) (SR * beat * (bar * 4 + b * 0.5f)); addNote(mix, start, midi(note + 12), beat * 0.45f, 0.11f, 1);
            }
            addNote(mix, (int) (SR * beat * bar * 4), midi(ch[0] - 12), beat * 1.8f, 0.2f, 0);
            addNote(mix, (int) (SR * beat * (bar * 4 + 2)), midi(ch[0] - 12), beat * 1.8f, 0.2f, 0);
            if (kind == 1) { for (int k = 0; k < 4; k++) { int st = (int) (SR * beat * (bar * 4 + k)); addKick(mix, st); addHat(mix, st + (int) (SR * beat * 0.5f)); if (k % 2 == 1) addHat(mix, st); }
                int[] mel = {0, 2, 4, 2, 0, 4, 5, 4}; for (int b = 0; b < 8; b++) { if ((bar + b) % 3 == 2) continue; int st = (int) (SR * beat * (bar * 4 + b * 0.5f)); addNote(mix, st, midi(ch[0] + 24 + new int[]{0, 2, 4, 5, 7, 9}[mel[b] % 6]), beat * 0.4f, 0.08f, 1); } }
            else { addKick(mix, (int) (SR * beat * bar * 4)); }
        }
        short[] o = new short[total]; for (int i = 0; i < total; i++) o[i] = (short) Math.max(-30000, Math.min(30000, mix[i] * 32000)); return o;
    }
    static float midi(int n) { return (float) (440 * Math.pow(2, (n - 69) / 12.0)); }
    static void addNote(float[] m, int start, float f, float dur, float vol, int wave) {
        int n = (int) (SR * dur); double ph = 0;
        for (int i = 0; i < n && start + i < m.length; i++) { float t = i / (float) n; ph += 2 * Math.PI * f / SR; double s = wave == 0 ? Math.sin(ph) : Math.signum(Math.sin(ph)) * 0.5 + Math.sin(ph) * 0.5; m[start + i] += (float) (s * vol * Math.min(1, t * 40) * (1 - t)); }
    }
    static void addKick(float[] m, int start) { int n = (int) (SR * 0.18f); double ph = 0; for (int i = 0; i < n && start + i < m.length; i++) { float t = i / (float) n; ph += 2 * Math.PI * (120 - 80 * t) / SR; m[start + i] += (float) (Math.sin(ph) * (1 - t) * 0.35); } }
    static void addHat(float[] m, int start) { int n = (int) (SR * 0.05f); Random r = new Random(start); for (int i = 0; i < n && start + i < m.length; i++) { float t = i / (float) n; m[start + i] += (float) ((r.nextFloat() - 0.5) * (1 - t) * 0.12); } }

    static void writeWav(File f, short[] d) throws Exception {
        FileOutputStream o = new FileOutputStream(f); int len = d.length * 2;
        byte[] h = new byte[44]; put(h, 0, "RIFF"); le(h, 4, 36 + len, 4); put(h, 8, "WAVE"); put(h, 12, "fmt "); le(h, 16, 16, 4); le(h, 20, 1, 2); le(h, 22, 1, 2); le(h, 24, SR, 4); le(h, 28, SR * 2, 4); le(h, 32, 2, 2); le(h, 34, 16, 2); put(h, 36, "data"); le(h, 40, len, 4);
        o.write(h); byte[] b = new byte[len]; for (int i = 0; i < d.length; i++) { b[2 * i] = (byte) (d[i] & 255); b[2 * i + 1] = (byte) ((d[i] >> 8) & 255); } o.write(b); o.close();
    }
    static void put(byte[] h, int off, String s) { for (int i = 0; i < s.length(); i++) h[off + i] = (byte) s.charAt(i); }
    static void le(byte[] h, int off, int v, int n) { for (int i = 0; i < n; i++) h[off + i] = (byte) ((v >> (8 * i)) & 255); }
}

