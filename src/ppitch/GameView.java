package ppitch;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class GameView extends View {
    static final int S_SPLASH = -1, S_MENU = 0, S_LADDER = 1, S_SQUAD = 2, S_MISSIONS = 3, S_SETTINGS = 4, S_MATCH = 5, S_RESULT = 6, S_CHALS = 7, S_TUT = 8, S_CUP = 9, S_LEAGUE = 10, S_STATS = 11, S_WELCOME = 12, S_PRE = 13, S_AD = 14, S_ONLINE = 18, S_BOARD = 19, S_WEEK = 20;

    // the weekly league: null means the request is still out
    League.Week week;
    int weekPage;
    long weekSeenStart = -1, weekFetchedAt;
    boolean weekRolled;

    // the online table: null rows means the request is still out
    java.util.List<Board.Row> boardRows;
    Board.Row boardMe;
    String boardProblem = "";
    int boardPage;
    boolean boardAsked;

    final Meta meta; final Sfx sfx; final Vibrator vib;
    int screen = S_SPLASH, tab = 0, selChar = 0; int oppIdx = 0;
    int mode = 0, chalIdx = 0; // 0 = ladder match, 1 = challenge
    Sim sim; Meta.Result result; long lastNs; float acc; float anim;
    boolean paused, tutorial; int tutPage; String toast = ""; float toastT;
    // frames-per-second readout: a rolling average plus the worst stretch of the last ten seconds
    float fpsAcc, fpsAvg, fpsMin, fpsMinT; int fpsFrames;
    float fpsWinAcc; int fpsWinN; int autoDrops; // automatic frame-rate fallback bookkeeping
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    Typeface tNum, tHead, tBody;
    final RectF rf = new RectF(); final Path path = new Path();
    static class Btn { RectF r; Runnable a; Btn(RectF r, Runnable a) { this.r = r; this.a = a; } }
    List<Btn> btns = new ArrayList<Btn>(), liveBtns = new ArrayList<Btn>();
    List<Pill> pills = new ArrayList<Pill>(), livePills = new ArrayList<Pill>();
    /** Every piece of text drawn in the last frame, for the overlap check. Off in the game. */
    static boolean textAudit = false;
    static final class TextBox { final String s; final RectF r; TextBox(String s, RectF r) { this.s = s; this.r = r; } }
    final List<TextBox> liveText = new ArrayList<TextBox>();
    boolean trophyOpensBoard;
    static class Part { float x, y, vx, vy, life, max, size; int c, kind; }
    List<Part> parts = new ArrayList<Part>(); Random rnd = new Random(3);
    float W, H;
    /** Short edge: every control and font is a fraction of this so landscape phones and tablets both hold. */
    float S() { return Math.min(W, H); }
    float S2W() { return Math.min(W, H); }
    // input: floating joystick (left half of screen) + charge-to-shoot big button
    int joyId = -1, chargeId = -1; float joyOx, joyOy, joyX, joyY; boolean charging, chargeLob; float chargeT;
    Sim pendingSim; // match waiting behind the pre-match guide
    // match presentation state
    final float[][] trail = new float[12][4]; int trailN;
    final Render3D r3 = new Render3D(); final float[] PJ = new float[3];
    float shakeT, shakeAmp, bannerT, matchT; String bannerText, bannerSub; int bannerCol; boolean bigBanner;
    String comm = ""; float commT; boolean halfDone; float commIn;
    float introT; String introComp = "";
    // stadium crowd
    final float[] crowdX = new float[1050], crowdY = new float[1050], crowdP = new float[1050]; final int[] crowdC = new int[1050]; int crowdN, crowdW;
    boolean resultPlayed;

    /** Ask the window for the frame rate the player picked; harmless when the phone refuses. */
    void applyFrameTarget() {
        Context c = getContext();
        if (c instanceof MainActivity) ((MainActivity) c).applyFrameRate(meta.frameTarget());
    }

    public GameView(Context c, Meta m, Sfx s) {
        super(c); meta = m; sfx = s; vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        try {
            tNum = Typeface.createFromAsset(c.getAssets(), "fonts/Cairo.ttf");
            tHead = Typeface.createFromAsset(c.getAssets(), "fonts/Lalezar.ttf");
            tBody = Typeface.createFromAsset(c.getAssets(), "fonts/Almarai-Regular.ttf");
        } catch (Throwable e) { tNum = Typeface.DEFAULT_BOLD; tHead = Typeface.DEFAULT_BOLD; tBody = Typeface.DEFAULT; }
        tp.setTypeface(tBody); lastNs = System.nanoTime(); setKeepScreenOn(true);
        screen = meta.onboarded() ? S_MENU : S_WELCOME;
    }

    void say(String s) { toast = s; toastT = 2.2f; }
    void commentary(String s) { comm = s; commT = 3.6f; commIn = 0f; }
    void click(Runnable r) { sfx.play(Sfx.CLICK); r.run(); }
    void buzz(int ms) { try { if (meta.vib() && vib != null) vib.vibrate(ms); } catch (Throwable e) {} }

    // ---------------- drawing helpers ----------------
    // ---- identity: pitch green field, chalk lines, warm neutral panels, crimson accent ----
    // ---- "sticker album" skin: paper stickers on a purple sunburst, ink outlines, hard shadows ----
    static final int PITCH = 0xFF6B34A0, PITCH_L = 0xFF7C41B4, PITCH_D = 0xFF3E1A63;
    static final int SAND = 0xFFFFF6E3, SAND2 = 0xFFF6E7C8, CRIMSON = 0xFFFF4D7E;
    static final int CHALK = 0xFFFFF6E3, CHALK_D = 0xE6FFF6E3, CHALK_X = 0x66FFF6E3;
    static final int INK = 0xFF2A1B3D, CARD = SAND, CARD2 = SAND2, EDGE = 0x552A1B3D, MUTED = 0xFF7B6B93, TEXT = 0xFF2A1B3D;
    static final int ACCENT = CRIMSON, ACCENT_SOFT = 0x33FF4D7E, DANGER = 0xFFE0405E, COIN = 0xFFFFC53D;
    static final int GREEN = 0xFF2FC9A8, GREEN_HI = 0xFF2FC9A8, GOLD = 0xFFFFC53D, BLUE = 0xFF4C8DFF, ORANGE = 0xFFFF9F43, PURPLE = 0xFFB07CE8, RED = DANGER;
    static final int PAPER = 0xFFFFF6E3, PAPER2 = 0xFFF6E7C8, SKY = 0xFF6B34A0, SKY_L = 0xFF7C41B4, SKY_D = 0xFF3E1A63;
    static final int GRASS = 0xFF35B77A, GRASS_L = 0xFF46C98A, TEAL = 0xFF2FC9A8, LILAC = 0xFFB07CE8, CANDY = 0xFFFF4D7E, SHADOW = 0x332A1B3D;
    static final float RAD = 12f;
    int inkOn(int col) { int lum = (((col >> 16) & 255) * 30 + ((col >> 8) & 255) * 59 + (col & 255) * 11) / 100; return lum > 145 ? INK : 0xFFFFF6E3; }
    void sticker(float x, float y, float w, float h, int col, float r) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(SHADOW); rf.set(x + S() * 0.0035f, y + S() * 0.010f, x + w + S() * 0.0035f, y + h + S() * 0.010f); c.drawRoundRect(rf, r, r, p);
        p.setColor(col); rf.set(x, y, x + w, y + h); c.drawRoundRect(rf, r, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2.5f, S() * 0.0042f)); p.setColor(INK); c.drawRoundRect(rf, r, r, p); p.setStyle(Paint.Style.FILL);
    }
    void disc(float x, float y, float r, int col) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(SHADOW); c.drawCircle(x + S() * 0.0035f, y + S() * 0.010f, r, p);
        p.setColor(col); c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2.5f, r * 0.09f)); p.setColor(INK); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
    }
    void card(float x, float y, float w, float h) { card(x, y, w, h, CARD); }
    void card(float x, float y, float w, float h, int col) {
        float r = Math.min(h * 0.30f, S() * 0.034f);
        sticker(x, y, w, h, col, r);
    }
    /** One line of text, shrunk to fit maxW so it can never spill out of its box. */
    void line(String t2, float x, float y, float maxW, float size, int col, Paint.Align al) {
        tp.setShader(null); tp.setTextSize(size); float w = tp.measureText(t2); if (w > maxW && w > 0) size = size * maxW / w;
        text(t2, x, y, size, col, al);
    }
    void text(String s, float x, float y, float size, int color, Paint.Align al) {
        tp.setTextSize(size); tp.setColor(color); tp.setTextAlign(al); tp.setShader(null); c.drawText(s, x, y, tp);
        if (textAudit && s != null && !s.isEmpty()) {
            float w = tp.measureText(s);
            float l = al == Paint.Align.CENTER ? x - w / 2 : al == Paint.Align.RIGHT ? x - w : x;
            liveText.add(new TextBox(s, new RectF(l, y + tp.ascent(), l + w, y + tp.descent())));
        }
    }
    /** Scoreboard numerals: condensed heavy, for scores, minutes and standings. */
    void num(String s, float x, float y, float size, int color, Paint.Align al) {
        tp.setTypeface(tNum); tp.setFakeBoldText(true); text(s, x, y, size, color, al); tp.setFakeBoldText(false); tp.setTypeface(tBody);
    }
    void numLine(String s, float x, float y, float maxW, float size, int color, Paint.Align al) { tp.setTypeface(tNum); line(s, x, y, maxW, size, color, al); tp.setTypeface(tBody); }
    /** Display headings. */
    void head(String s, float x, float y, float maxW, float size, int color, Paint.Align al) { tp.setTypeface(tHead); line(s, x, y, maxW, size, color, al); tp.setTypeface(tBody); }
    Canvas c;
    float fit(String s, float maxW, float size) { tp.setTextSize(size); float w = tp.measureText(s); return w > maxW ? size * maxW / w : size; }
    void button(String label, float x, float y, float w, float h, int col, Runnable a) {
        float r = Math.min(h * 0.5f, S() * 0.070f);
        sticker(x, y, w, h, col, r);
        int tcol = inkOn(col);
        if (label.length() > 0) {
            tp.setTypeface(tHead); tp.setShader(null); tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(fit(label, w * 0.84f, h * 0.54f)); tp.setColor(tcol);
            c.drawText(label, x + w / 2, y + h * 0.68f, tp);
            tp.setTypeface(tBody);
        }
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
    }
    int lighten(int col, float f) { int r = Math.min(255, (int) (((col >> 16) & 255) * f)), g = Math.min(255, (int) (((col >> 8) & 255) * f)), b = Math.min(255, (int) ((col & 255) * f)); return 0xFF000000 | r << 16 | g << 8 | b; }
    int dark(int col, float f) { return 0xFF000000 | ((int) (((col >> 16) & 255) * f) << 16) | ((int) (((col >> 8) & 255) * f) << 8) | (int) ((col & 255) * f); }
    void panel(float x, float y, float w, float h, int col) {
        sticker(x, y, w, h, col, Math.min(h * 0.32f, S() * 0.030f));
    }
    void bg() {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(SKY); c.drawRect(0, 0, W, H, p);
        float ox = W * 0.5f, oy = H * 0.66f, R = Math.max(W, H) * 1.5f;
        p.setColor(SKY_L);
        int nr = 30;
        for (int i = 0; i < nr; i += 2) {
            double a0 = i * 2 * Math.PI / nr - 0.06, a1 = (i + 1) * 2 * Math.PI / nr + 0.06;
            path.reset(); path.moveTo(ox, oy);
            path.lineTo(ox + (float) Math.cos(a0) * R, oy + (float) Math.sin(a0) * R);
            path.lineTo(ox + (float) Math.cos(a1) * R, oy + (float) Math.sin(a1) * R);
            path.close(); c.drawPath(path, p);
        }
        p.setShader(new RadialGradient(ox, oy, Math.max(W, H) * 1.05f, 0x00000000, 0x55100521, Shader.TileMode.CLAMP));
        p.setColor(0xFFFFFFFF); c.drawRect(0, 0, W, H, p); p.setShader(null);
        // pitch hill at the bottom, so every screen still feels like a football album
        path.reset(); path.moveTo(0, H + 4);
        path.lineTo(0, H * 0.905f);
        path.quadTo(W * 0.5f, H * 0.760f, W, H * 0.885f);
        path.lineTo(W, H + 4); path.close();
        p.setColor(GRASS); c.drawPath(path, p);
        path.reset(); path.moveTo(0, H + 4);
        path.lineTo(0, H * 0.955f);
        path.quadTo(W * 0.5f, H * 0.845f, W, H * 0.940f);
        path.lineTo(W, H + 4); path.close();
        p.setColor(GRASS_L); c.drawPath(path, p);
        // confetti
        int[] cc = {0xFFFF4D7E, 0xFFFFC53D, 0xFF2FC9A8, 0xFFB07CE8, 0xFF7C41B4};
        float cw = S() * 0.018f, chh = S() * 0.011f;
        for (int i = 0; i < 34; i++) {
            // kept below the header band: a light flake behind the cream title text hid the word
            float cx2 = ((i * 137) % 100) / 100f * W, cy2 = H * (0.30f + ((i * 53) % 100) / 100f * 0.50f);
            p.setColor(cc[i % 5]); c.save(); c.rotate((i * 41) % 90 - 45, cx2, cy2);
            rf.set(cx2, cy2, cx2 + cw, cy2 + chh); c.drawRect(rf, p); c.restore();
        }
    }
    void header(String title) { header(title, new Runnable() { public void run() { screen = S_MENU; } }); }
    void header(String title, final Runnable back) {
        float S2 = S(), bh = S2 * 0.105f, by = S2 * 0.040f;
        sticker(S2 * 0.035f, by, bh, bh, PAPER, bh * 0.34f);
        float bcx = S2 * 0.035f + bh * 0.5f, bcy = by + bh * 0.5f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S2 * 0.008f)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(INK);
        c.drawLine(bcx + bh * 0.16f, bcy - bh * 0.20f, bcx - bh * 0.10f, bcy, p);
        c.drawLine(bcx - bh * 0.10f, bcy, bcx + bh * 0.16f, bcy + bh * 0.20f, p);
        p.setStrokeCap(Paint.Cap.BUTT); p.setStyle(Paint.Style.FILL);
        btns.add(new Btn(new RectF(S2 * 0.035f, by, S2 * 0.035f + bh, by + bh), new Runnable() { public void run() { click(back); } }));
        head(title, W - S2 * 0.045f, by + bh * 0.72f, S2 * 0.62f, S2 * 0.062f, PAPER, Paint.Align.RIGHT);
        currencyAt(S2 * 0.035f + bh + S2 * 0.022f, by, bh);
    }
    /** One header pill: an icon, then a number that is measured, never squeezed into a fixed box. */
    static class Pill { RectF r = new RectF(); float textW; String label = ""; }

    /**
     * The two header pills, sized by what they hold: an icon plus a measured number, a minimum
     * width, and a padding on both ends. Nothing is clipped and nothing is a stretched box.
     */
    void currencyAt(float x, float y, float bh) {
        float ph = bh * 0.74f, py = y + (bh - ph) / 2f;
        float pad = ph * 0.34f, iconR = ph * 0.25f, gap = ph * 0.26f;

        // the coins: a coin, then the count
        String coins = String.valueOf(meta.coins());
        tp.setTypeface(tNum); tp.setFakeBoldText(true); tp.setTextSize(ph * 0.50f); tp.setTextAlign(Paint.Align.LEFT);
        float tw = tp.measureText(coins);
        float pw = Math.max(ph * 1.95f, pad + iconR * 2f + gap + tw + pad);
        sticker(x, py, pw, ph, GOLD, ph * 0.48f);
        float ccx = x + pad + iconR;
        // a coin, not a dot: a filled disc, a dark rim and an inner ring
        p.setColor(0xFFFFE9A8); c.drawCircle(ccx, py + ph * 0.5f, iconR, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, ph * 0.055f)); p.setColor(0xFF9A6B00);
        c.drawCircle(ccx, py + ph * 0.5f, iconR, p);
        p.setStrokeWidth(Math.max(1.5f, ph * 0.030f)); c.drawCircle(ccx, py + ph * 0.5f, iconR * 0.58f, p);
        p.setStyle(Paint.Style.FILL);
        tp.setColor(INK); c.drawText(coins, ccx + iconR + gap, py + ph * 0.5f + ph * 0.18f, tp);
        tp.setFakeBoldText(false); tp.setTypeface(tBody);
        Pill coinPill = new Pill(); coinPill.r.set(x, py, x + pw, py + ph); coinPill.textW = tw; coinPill.label = coins;
        pills.add(coinPill);

        // the cup: the way into the online table, with the player's rank once it is known
        String rank = (trophyOpensBoard && boardMe != null && boardMe.rank > 0) ? String.valueOf(boardMe.rank) : "";
        tp.setTypeface(tNum); tp.setFakeBoldText(true); tp.setTextSize(ph * 0.50f); tp.setTextAlign(Paint.Align.LEFT);
        float rw = rank.isEmpty() ? 0f : tp.measureText(rank);
        float pw2 = Math.max(ph * 1.30f, pad + iconR * 2f + (rank.isEmpty() ? 0f : gap + rw) + pad);
        float x2 = x + pw + bh * 0.12f;
        sticker(x2, py, pw2, ph, CANDY, ph * 0.48f);
        icon(5, x2 + pad + iconR, py + ph * 0.5f, iconR, 0xFFFFF6E3);
        if (!rank.isEmpty()) { tp.setColor(0xFFFFF6E3); c.drawText(rank, x2 + pad + iconR * 2f + gap, py + ph * 0.5f + ph * 0.18f, tp); }
        tp.setFakeBoldText(false); tp.setTypeface(tBody);
        Pill cupPill = new Pill(); cupPill.r.set(x2, py, x2 + pw2, py + ph); cupPill.textW = rw; cupPill.label = rank;
        pills.add(cupPill);
        if (trophyOpensBoard) {
            btns.add(new Btn(new RectF(cupPill.r), new Runnable() { public void run() { click(new Runnable() { public void run() { openBoard(); } }); } }));
        }
    }
    void currency() {
        float S2 = S();
        currencyAt(W - S2 * 0.045f - S2 * 0.105f * 1.30f * 2f - S2 * 0.014f, S2 * 0.040f, S2 * 0.105f);
    }
    @Override protected void onDraw(Canvas canvas) {
        if (textAudit) liveText.clear();
        c = canvas; W = getWidth(); H = getHeight();
        long now = System.nanoTime(); float rawDt = (now - lastNs) / 1e9f; float dt = Math.min(0.05f, rawDt); lastNs = now; anim += dt;
        if (rawDt > 0f && rawDt < 1f) {
            fpsAcc += rawDt; fpsFrames++;
            if (fpsAcc >= 0.25f) {
                float f = fpsFrames / fpsAcc;
                fpsAvg = fpsAvg <= 0 ? f : fpsAvg * 0.55f + f * 0.45f;
                if (fpsMin <= 0 || f < fpsMin) fpsMin = f;
                fpsAcc = 0; fpsFrames = 0; fpsMinT += 0.25f;
                if (fpsMinT >= 10f) { fpsMinT = 0; fpsMin = fpsAvg; }
            }
            // automatic mode: a phone that cannot hold 120 for two seconds in a row gets 60 instead
            fpsWinAcc += rawDt; fpsWinN++;
            if (fpsWinAcc >= 1f) {
                float win = fpsWinN / fpsWinAcc;
                fpsWinAcc = 0; fpsWinN = 0;
                if (meta.frameMode() == 2 && meta.autoTarget() == 120 && win < 50f) {
                    if (++autoDrops >= 2) { meta.setAutoTarget(60); autoDrops = 0; applyFrameTarget(); }
                } else autoDrops = 0;
            }
        }
        btns = new ArrayList<Btn>();
        pills = new ArrayList<Pill>();
        if (toastT > 0) toastT -= dt;
        for (int i = parts.size() - 1; i >= 0; i--) { Part q = parts.get(i); q.life -= dt; q.x += q.vx * dt; q.y += q.vy * dt; q.vy += (q.kind == 2 ? 500 : 120) * dt; if (q.life <= 0) parts.remove(i); }
        switch (screen) {
            case S_SPLASH: drawSplash(); break;
            case S_MENU: drawMenu(); break; case S_LADDER: drawLadder(); break; case S_SQUAD: drawSquad(); break;
            case S_MISSIONS: drawMissions(); break; case S_SETTINGS: drawSettings(); break; case S_CHALS: drawChals(); break;
            case S_TUT: drawTutScreen(); break; case S_CUP: drawCup(); break;
            case S_LEAGUE: drawLeague(); break;
            case S_WEEK: if (weekFetchedAt > 0 && System.currentTimeMillis() - weekFetchedAt > 60000) refreshWeek(); drawWeek(); break; case S_STATS: drawStats(); break; case S_BOARD: drawBoard(); break; case S_WELCOME: drawWelcome(); break; case S_ONLINE: if (net != null) net.tick(dt); if (screen == S_ONLINE) drawOnlineLobby(); break;
            case S_MATCH: updateMatch(dt); drawMatch(); break; case S_RESULT: drawResult(); break; case S_PRE: drawPre(); break; case S_AD: adTick(dt); drawAd(); break;
        }
        if (toastT > 0) { float sz = fit(toast, W * 0.6f, S() * 0.075f); tp.setTextSize(sz); float tw = tp.measureText(toast) + 40; panel(W / 2 - tw / 2, H * 0.80f, tw, sz * 1.9f, 0xF2F1EADA); text(toast, W / 2, H * 0.80f + sz * 1.35f, sz, TEXT, Paint.Align.CENTER); }
        boolean inMatch = screen == S_MATCH; sfx.setTrack(inMatch ? 1 : 0); boolean cw = inMatch && !paused && !tutorial; if (cw != crowdOn) { crowdOn = cw; sfx.setCrowd(cw); }
        liveBtns = btns; livePills = pills; invalidate();
    }

    // ---------------- MENU ----------------
    Sim menuSim; float menuAcc; boolean crowdOn;
    void menuWorld(float dt) {
        if (menuSim == null || menuSim.over || menuSim.time > 90f) { int o = rnd.nextInt(12); menuSim = meta.buildMatch(o, System.nanoTime()); menuSim.matchLen = 600f; menuSim.t[0].aiLevel = 6f; oppIdx = o; menuSim.moveX = menuSim.moveY = 0; }
        menuAcc += dt; int g2 = 0; while (menuAcc >= 1f / 60f && g2++ < 3) { menuAcc -= 1f / 60f; menuSim.step(1f / 60f); menuSim.events.clear(); }
        Sim keep = sim; sim = menuSim; try { drawWorld(menuSim); } finally { sim = keep; }
    }
    void drawMenu() {
        bg();
        float S2 = S(), M = S2 * 0.045f;
        // title, centred, with stars
        float ty = S2 * 0.115f;
        tp.setTypeface(tHead); tp.setTextAlign(Paint.Align.CENTER); tp.setShader(null);
        tp.setTextSize(S2 * 0.090f);
        tp.setColor(0x33100521); c.drawText("هاتريك", W / 2 + S2 * 0.004f, ty + S2 * 0.006f, tp);
        tp.setColor(PAPER); c.drawText("هاتريك", W / 2, ty, tp); tp.setTypeface(tBody);
        for (int i = 0; i < 2; i++) {
            float sx = W / 2 + (i == 0 ? -1 : 1) * (S2 * 0.152f);
            star(sx, ty - S2 * 0.026f, S2 * 0.021f, GOLD);
        }
        // team identity, top right
        float cr = S2 * 0.048f;
        crest(W - M - cr, S2 * 0.070f, cr, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        head(meta.teamName(), W - M - cr * 2.30f, S2 * 0.062f, S2 * 0.30f, S2 * 0.040f, PAPER, Paint.Align.RIGHT);
        line("القسم الأول · الموسم الأول", W - M - cr * 2.30f, S2 * 0.100f, S2 * 0.30f, S2 * 0.022f, CHALK_D, Paint.Align.RIGHT);
        // currency, top left
        currencyAt(M, S2 * 0.026f, S2 * 0.105f);

        // ---- featured match, right half ----
        float fw = W * 0.44f, fx = W - M - fw, fy = S2 * 0.200f, fh = S2 * 0.430f;
        final int nxt = Math.min(meta.ladderOpen(), Meta.LADDER.length - 1); Meta.Opp op = Meta.LADDER[nxt];
        sticker(fx, fy, fw, fh, PAPER, S2 * 0.038f);
        float ribW = S2 * 0.230f, ribH = S2 * 0.052f;
        sticker(fx + fw - ribW - S2 * 0.018f, fy - ribH * 0.42f, ribW, ribH, CANDY, ribH * 0.46f);
        head("المباراة القادمة", fx + fw - S2 * 0.018f - ribW / 2, fy + ribH * 0.18f, ribW * 0.86f, ribH * 0.62f, 0xFFFFF6E3, Paint.Align.CENTER);
        float cy2 = fy + fh * 0.34f, ccx = S2 * 0.052f;
        crest(fx + fw * 0.78f, cy2, ccx, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(fx + fw * 0.22f, cy2, ccx, nxt % 6, op.color);
        disc(fx + fw * 0.50f, cy2, S2 * 0.058f, GOLD);
        num("VS", fx + fw * 0.50f, cy2 + S2 * 0.020f, S2 * 0.050f, INK, Paint.Align.CENTER);
        head("أنت", fx + fw * 0.78f, cy2 + ccx + S2 * 0.052f, fw * 0.30f, S2 * 0.032f, INK, Paint.Align.CENTER);
        head(op.name.replace(" (زعيم)", ""), fx + fw * 0.22f, cy2 + ccx + S2 * 0.052f, fw * 0.34f, S2 * 0.032f, INK, Paint.Align.CENTER);
        line("الموسم " + meta.season() + " · المرحلة " + (nxt + 1) + " من " + Meta.LADDER.length, fx + fw * 0.50f, cy2 + ccx + S2 * 0.098f, fw * 0.56f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
        float bh2 = S2 * 0.098f, by2 = fy + fh - bh2 - S2 * 0.030f;
        button("العب", fx + fw * 0.44f, by2, fw * 0.50f, bh2, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(nxt); } }); } });
        button("التشكيلة", fx + fw * 0.06f, by2, fw * 0.34f, bh2, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_SQUAD; } }); } });

        // ---- six modes, left half, 2 columns x 3 rows ----
        String[] names = {"الدوري", "المسيرة", "الكأس", "التحديات", "الفريق", "الإحصاءات"};
        String[] subs = {"دوري النجوم · 8 فرق · 7 جولات", "سلّم الخصوم · 12 مرحلة", "كأس القوى · خروج المغلوب", "تحديات قصيرة بجوائز", "الاسم والطقم والشعار", "حصيلة مسيرتك"};
        String[] acts2 = {"ابدأ", "ابدأ", "ابدأ", "ابدأ", "افتح", "افتح"};
        int[] ncol = {GOLD, BLUE, CANDY, TEAL, ORANGE, LILAC};
        Runnable[] acts = {go(S_LEAGUE), go(S_LADDER), go(S_CUP), go(S_CHALS), go(S_SQUAD), go(S_STATS)};
        int[] badges = {meta.lgOn() > 0 ? 1 : 0, 0, meta.cupStage() >= 0 ? 1 : 0, 0, 0, 0};
        float leftW = W - 2 * M - fw - S2 * 0.045f;
        float gapX = S2 * 0.022f, gapY = S2 * 0.022f;
        float tw2 = (leftW - gapX) / 2f, th2 = (fh - 2 * gapY) / 3f;
        for (int i = 0; i < 6; i++) {
            int col2 = i % 2, row2 = i / 2;
            float tx2 = M + leftW - tw2 - col2 * (tw2 + gapX);
            float ty2 = fy + row2 * (th2 + gapY);
            sticker(tx2, ty2, tw2, th2, PAPER, S2 * 0.030f);
            float dr = th2 * 0.24f;
            disc(tx2 + dr * 1.35f, ty2 + th2 * 0.36f, dr, ncol[i]);
            num(String.format("%02d", i + 1), tx2 + dr * 1.35f, ty2 + th2 * 0.36f + dr * 0.36f, dr * 0.92f, inkOn(ncol[i]), Paint.Align.CENTER);
            head(names[i], tx2 + tw2 - S2 * 0.020f, ty2 + th2 * 0.40f, tw2 * 0.70f, th2 * 0.30f, INK, Paint.Align.RIGHT);
            line(subs[i], tx2 + tw2 - S2 * 0.020f, ty2 + th2 * 0.62f, tw2 * 0.66f, th2 * 0.14f, MUTED, Paint.Align.RIGHT);
            float pw2 = tw2 * 0.32f, ph2 = th2 * 0.26f, pyp = ty2 + th2 - ph2 - S2 * 0.014f;
            sticker(tx2 + S2 * 0.018f, pyp, pw2, ph2, PAPER2, ph2 * 0.46f);
            line(acts2[i], tx2 + S2 * 0.018f + pw2 / 2, pyp + ph2 * 0.70f, pw2 * 0.80f, ph2 * 0.54f, INK, Paint.Align.CENTER);
            if (badges[i] > 0) disc(tx2 + tw2 - S2 * 0.030f, ty2 + S2 * 0.030f, S2 * 0.016f, CANDY);
            btns.add(new Btn(new RectF(tx2, ty2, tx2 + tw2, ty2 + th2), acts[i]));
        }

        drawAdBanner();
        // ---- bottom bar ----
        float nbH = S2 * 0.108f, nbY = H - M - nbH, nw = (W - 2 * M) / 4f;
        int open = 0; for (int i = 0; i < 3; i++) if (meta.missionDone(i) && !meta.missionClaimed(i)) open++;
        navItem("المهام", W - M - nw, nbY, nw, nbH, 7, open, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.ensureDay(Meta.today()); screen = S_MISSIONS; } }); } });
        navItem("أونلاين 🌐", W - M - 2 * nw, nbY, nw, nbH, 9, 0, new Runnable() { public void run() { click(new Runnable() { public void run() { session(); screen = S_ONLINE; } }); } });
        navItem("هدية اليوم", W - M - 3 * nw, nbY, nw, nbH, 12, meta.giftReady() ? 1 : 0, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.claimGift()) { say("+" + meta.giftAmount() + " عملة"); sfx.play(Sfx.WIN); } else say("استلمت هدية اليوم"); } }); } });
        navItem("الإعدادات", M, nbY, nw, nbH, 8, 0, go(S_SETTINGS));
    }
    void star(float x, float y, float r, int col) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(col);
        path.reset();
        for (int i = 0; i < 10; i++) {
            float a = (float) (-Math.PI / 2 + i * Math.PI / 5), rr = (i % 2 == 0 ? r : r * 0.45f);
            if (i == 0) path.moveTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr);
            else path.lineTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr);
        }
        path.close(); c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, r * 0.16f)); p.setColor(INK); c.drawPath(path, p); p.setStyle(Paint.Style.FILL);
    }
    void navItem(String label, float x, float y, float w, float h, int ic, int badge, Runnable a) {
        float pad = h * 0.11f, iw = w - 2 * pad;
        sticker(x + pad, y + pad, iw, h - 2 * pad, PAPER, (h - 2 * pad) * 0.46f);
        float cy2 = y + h * 0.5f;
        icon(ic, x + pad + iw * 0.14f, cy2, h * 0.15f, INK);
        head(label, x + pad + iw * 0.76f, cy2 + h * 0.09f, iw * 0.62f, h * 0.26f, INK, Paint.Align.RIGHT);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) disc(x + pad + iw * 0.86f, y + h * 0.30f, h * 0.11f, CANDY);
    }
    void tile(String label, float x, float y, float w, float h, int col, int ic, Runnable a, int badge) {
        sticker(x, y, w, h, PAPER, Math.min(h * 0.34f, S() * 0.030f));
        float ir = h * 0.20f;
        disc(x + w - h * 0.42f, y + h * 0.5f, ir, col);
        icon(ic, x + w - h * 0.42f, y + h * 0.5f, ir * 0.52f, inkOn(col));
        head(label, x + w - h * 0.82f, y + h * 0.62f, w - h * 1.15f, h * 0.30f, INK, Paint.Align.RIGHT);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) { disc(x + h * 0.24f, y + h * 0.26f, h * 0.10f, CANDY); }
    }
    void pill(String label, float x, float y, float w, float h, int col, int ic, Runnable a, int badge) {
        sticker(x, y, w, h, col, h * 0.48f);
        icon(ic, x + h * 0.44f, y + h * 0.5f, h * 0.20f, inkOn(col));
        head(label, x + w - h * 0.24f, y + h * 0.66f, w - h * 0.95f, h * 0.34f, inkOn(col), Paint.Align.RIGHT);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) { disc(x + w * 0.88f, y + h * 0.22f, h * 0.16f, CANDY); num(String.valueOf(badge), x + w * 0.88f, y + h * 0.30f, h * 0.20f, 0xFFFFF6E3, Paint.Align.CENTER); }
    }
    /** Simple vector icons: 1 cup, 2 path, 3 bolt, 4 shirt, 5 trophy-small, 6 ball, 7 checklist, 8 gear, 9 play. */
    void icon(int t, float x, float y, float r, int col) {
        p.setColor(col); p.setStyle(Paint.Style.FILL);
        switch (t) {
            case 1: case 5: { path.reset(); path.moveTo(x - r * 0.7f, y - r * 0.8f); path.lineTo(x + r * 0.7f, y - r * 0.8f); path.lineTo(x + r * 0.45f, y + r * 0.1f); path.lineTo(x - r * 0.45f, y + r * 0.1f); path.close(); c.drawPath(path, p);
                c.drawRect(x - r * 0.12f, y + r * 0.1f, x + r * 0.12f, y + r * 0.55f, p); c.drawRect(x - r * 0.5f, y + r * 0.55f, x + r * 0.5f, y + r * 0.8f, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.16f); c.drawArc(x - r * 1.1f, y - r * 0.7f, x - r * 0.45f, y - r * 0.05f, 90, 180, false, p); c.drawArc(x + r * 0.45f, y - r * 0.7f, x + r * 1.1f, y - r * 0.05f, -90, 180, false, p); p.setStyle(Paint.Style.FILL); break; }
            case 2: { for (int i = 0; i < 4; i++) { float bh = r * (0.5f + 0.4f * i); c.drawRect(x - r * 0.95f + i * r * 0.5f, y + r * 0.8f - bh, x - r * 0.95f + i * r * 0.5f + r * 0.4f, y + r * 0.8f, p); } break; }
            case 3: { path.reset(); path.moveTo(x + r * 0.2f, y - r); path.lineTo(x - r * 0.6f, y + r * 0.15f); path.lineTo(x - r * 0.05f, y + r * 0.15f); path.lineTo(x - r * 0.25f, y + r); path.lineTo(x + r * 0.6f, y - r * 0.25f); path.lineTo(x + r * 0.05f, y - r * 0.25f); path.close(); c.drawPath(path, p); break; }
            case 4: { path.reset(); path.moveTo(x - r * 0.4f, y - r * 0.8f); path.lineTo(x - r * 1.0f, y - r * 0.35f); path.lineTo(x - r * 0.7f, y + r * 0.0f); path.lineTo(x - r * 0.5f, y - r * 0.15f); path.lineTo(x - r * 0.5f, y + r * 0.85f); path.lineTo(x + r * 0.5f, y + r * 0.85f); path.lineTo(x + r * 0.5f, y - r * 0.15f); path.lineTo(x + r * 0.7f, y); path.lineTo(x + r * 1.0f, y - r * 0.35f); path.lineTo(x + r * 0.4f, y - r * 0.8f); path.quadTo(x, y - r * 0.4f, x - r * 0.4f, y - r * 0.8f); path.close(); c.drawPath(path, p); break; }
            case 6: { c.drawCircle(x, y, r, p); p.setColor(0xFF263238); path.reset(); for (int i = 0; i < 5; i++) { double a = -Math.PI / 2 + i * 2 * Math.PI / 5; float px = x + (float) Math.cos(a) * r * 0.42f, py = y + (float) Math.sin(a) * r * 0.42f; if (i == 0) path.moveTo(px, py); else path.lineTo(px, py); } path.close(); c.drawPath(path, p); break; }
            case 7: { for (int i = 0; i < 3; i++) { float yy = y - r * 0.6f + i * r * 0.6f; c.drawCircle(x - r * 0.7f, yy, r * 0.14f, p); c.drawRect(x - r * 0.4f, yy - r * 0.08f, x + r * 0.9f, yy + r * 0.08f, p); } break; }
            case 8: { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.35f); c.drawCircle(x, y, r * 0.55f, p); p.setStrokeWidth(r * 0.28f); for (int i = 0; i < 8; i++) { double a = i * Math.PI / 4; c.drawLine(x + (float) Math.cos(a) * r * 0.7f, y + (float) Math.sin(a) * r * 0.7f, x + (float) Math.cos(a) * r * 1.0f, y + (float) Math.sin(a) * r * 1.0f, p); } p.setStyle(Paint.Style.FILL); break; }
            case 9: { path.reset(); path.moveTo(x - r * 0.6f, y - r * 0.8f); path.lineTo(x + r * 0.9f, y); path.lineTo(x - r * 0.6f, y + r * 0.8f); path.close(); c.drawPath(path, p); break; }
            case 12: { c.drawRect(x - r * 0.9f, y - r * 0.35f, x + r * 0.9f, y + r * 0.15f, p); c.drawRect(x - r * 0.75f, y + r * 0.15f, x + r * 0.75f, y + r * 0.85f, p); p.setColor(0xFF0A0F17); c.drawRect(x - r * 0.1f, y - r * 0.35f, x + r * 0.1f, y + r * 0.85f, p); break; }
            case 10: { c.drawRect(x - r, y - r * 0.9f, x + r, y - r * 0.68f, p); for (int i = 0; i < 3; i++) { float yy = y - r * 0.42f + i * r * 0.52f; c.drawRect(x - r, yy, x + r, yy + r * 0.16f, p); } break; }
        }
    }
    // ---- team crest ----
    void crest(float x, float y, float r, int style, int col) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(SHADOW); c.drawCircle(x + S() * 0.0035f, y + S() * 0.009f, r * 1.18f, p);
        p.setColor(PAPER); c.drawCircle(x, y, r * 1.18f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2.5f, r * 0.14f)); p.setColor(INK); c.drawCircle(x, y, r * 1.18f, p); p.setStyle(Paint.Style.FILL);
        crestShape(x, y, r, style, col);
    }
    void crestShape(float x, float y, float r, int style, int col) {
        int dk = dark(col, 0.5f); style = ((style % 6) + 6) % 6; p.setStyle(Paint.Style.FILL);
        for (int pass = 0; pass < 2; pass++) {
            float k = pass == 0 ? 1f : 0.82f; p.setColor(pass == 0 ? dk : col); path.rewind();
            switch (style) {
                case 1: path.moveTo(x - r * .85f * k, y - r * .9f * k); path.lineTo(x + r * .85f * k, y - r * .9f * k); path.lineTo(x + r * .85f * k, y + r * .1f * k); path.quadTo(x + r * .85f * k, y + r * .8f * k, x, y + r * k); path.quadTo(x - r * .85f * k, y + r * .8f * k, x - r * .85f * k, y + r * .1f * k); path.close(); c.drawPath(path, p); break;
                case 2: for (int i = 0; i < 10; i++) { float a = (float) (-Math.PI / 2 + i * Math.PI / 5), rr = (i % 2 == 0 ? 1.05f : 0.45f) * r * k; if (i == 0) path.moveTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr); else path.lineTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr); } path.close(); c.drawPath(path, p); break;
                case 3: path.moveTo(x, y - r * k); path.lineTo(x + r * .8f * k, y); path.lineTo(x, y + r * k); path.lineTo(x - r * .8f * k, y); path.close(); c.drawPath(path, p); break;
                case 5: for (int i = 0; i < 6; i++) { float a = (float) (i * Math.PI / 3), rr = r * k; if (i == 0) path.moveTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr); else path.lineTo(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr); } path.close(); c.drawPath(path, p); break;
                default: c.drawCircle(x, y, r * k, p);
            }
        }
        p.setColor(0xFFFFFFFF);
        switch (style) {
            case 4: rf.set(x - r * .8f, y - r * .16f, x + r * .8f, y + r * .16f); c.drawRect(rf, p); break;
            case 1: c.drawCircle(x, y - r * .05f, r * .26f, p); break;
            case 3: c.drawCircle(x, y, r * .24f, p); break;
            case 2: break;
            default: p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, r * .10f)); c.drawCircle(x, y, r * .34f, p); p.setStyle(Paint.Style.FILL); break;
        }
    }
    Runnable go(final int sc) { return new Runnable() { public void run() { click(new Runnable() { public void run() { screen = sc; } }); } }; }
    void heroPlayer(float x, float y, float u, int col, int dir, float ph) {
        c.save(); c.translate(x, y); c.scale(u * 2.2f / 1f, u * 2.2f / 1f);
        drawHuman(0, 0, 1f, col, 0xFFFFFFFF, 0xFF1A237E, dir, anim * 4 + ph, 0f, 7, false, 0, false, false, false, 1f);
        c.restore();
    }

    // ---------------- CHALLENGES ----------------
    void wrapR(String s, float xr, float y, float maxW, float size, int col, float lh) {
        tp.setShader(null); tp.setTextSize(size); String[] ws = s.split(" "); StringBuilder ln = new StringBuilder(); float ly = y;
        for (String word : ws) { String t = ln.length() == 0 ? word : ln + " " + word; if (tp.measureText(t) > maxW && ln.length() > 0) { text(ln.toString(), xr, ly, size, col, Paint.Align.RIGHT); ly += lh; ln = new StringBuilder(word); } else { ln = new StringBuilder(t); } }
        if (ln.length() > 0) text(ln.toString(), xr, ly, size, col, Paint.Align.RIGHT);
    }
    void wrapCap(String s, float xr, float y, float maxW, float size, int col, float lh, int maxLines) {
        tp.setShader(null); tp.setTextSize(size); String[] ws = s.split(" "); StringBuilder ln = new StringBuilder(); float ly = y; int line = 0;
        for (int i = 0; i < ws.length; i++) {
            String t = ln.length() == 0 ? ws[i] : ln + " " + ws[i];
            if (tp.measureText(t) > maxW && ln.length() > 0) {
                if (line == maxLines - 1) { String last = ln + " …"; text(last, xr, ly, fit(last, maxW, size), col, Paint.Align.RIGHT); return; }
                text(ln.toString(), xr, ly, size, col, Paint.Align.RIGHT); ly += lh; line++; ln = new StringBuilder(ws[i]);
            } else ln = new StringBuilder(t);
        }
        if (ln.length() > 0 && line < maxLines) text(ln.toString(), xr, ly, size, col, Paint.Align.RIGHT);
    }
    void drawChals() {
        bg(); header("التحديات");
        float S2 = S(), M = S2 * 0.045f, fw = W - 2 * M;
        int n = Meta.CHALS.length;
        float listY = S2 * 0.185f, botY = H - S2 * 0.075f, gap = S2 * 0.012f;
        float rowH = Math.min(S2 * 0.076f, (botY - listY - (n - 1) * gap) / n);
        int doneCount = 0;
        for (int i = 0; i < n; i++) {
            final int ci = i; Meta.Chal k = Meta.CHALS[i]; boolean done = meta.chalDone(i); if (done) doneCount++;
            float ry = listY + i * (rowH + gap), base = ry + rowH * 0.58f;
            sticker(M, ry, fw, rowH, done ? 0xFFE9FBF4 : PAPER, S2 * 0.026f);
            float rr = rowH * 0.28f, rcx = M + fw - S2 * 0.048f;
            disc(rcx, ry + rowH * 0.5f, rr, done ? TEAL : GOLD);
            if (done) star(rcx, ry + rowH * 0.5f, rr * 0.52f, 0xFFFFF6E3);
            else num(String.valueOf(i + 1), rcx, ry + rowH * 0.5f + rr * 0.36f, rr * 1.05f, INK, Paint.Align.CENTER);
            float nameRight = rcx - rr - S2 * 0.026f;
            head(k.name, nameRight, base, fw * 0.30f, S2 * 0.030f, INK, Paint.Align.RIGHT);
            tp.setTextSize(S2 * 0.030f); tp.setFakeBoldText(true); float nw = tp.measureText(k.name); tp.setFakeBoldText(false);
            float subRight = nameRight - nw - S2 * 0.022f;
            line(k.desc, subRight, base, Math.max(fw * 0.20f, subRight - (M + S2 * 0.170f)), S2 * 0.020f, MUTED, Paint.Align.RIGHT);
            float pw3 = S2 * 0.130f, ph3 = rowH * 0.56f, px3 = M + S2 * 0.020f;
            sticker(px3, ry + (rowH - ph3) / 2, pw3, ph3, done ? TEAL : PAPER2, ph3 * 0.46f);
            num("+" + k.coins, px3 + pw3 / 2, ry + (rowH - ph3) / 2 + ph3 * 0.68f, ph3 * 0.52f, done ? 0xFFFFF6E3 : INK, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(M, ry, M + fw, ry + rowH), new Runnable() { public void run() { click(new Runnable() { public void run() { startChallenge(ci); } }); } }));
        }
        line("أنجزت " + doneCount + " من " + n, W / 2, H - S2 * 0.038f, W * 0.6f, S2 * 0.026f, CHALK_D, Paint.Align.CENTER);
    }
    void wrap(String s, float cx, float y, float maxW, float size, int col) {
        tp.setTextSize(size); String[] w = s.split(" "); StringBuilder line = new StringBuilder(); float ly = y;
        for (String word : w) { String t = line.length() == 0 ? word : line + " " + word; if (tp.measureText(t) > maxW && line.length() > 0) { text(line.toString(), cx, ly, size, col, Paint.Align.CENTER); ly += size * 1.25f; line = new StringBuilder(word); } else { line = new StringBuilder(t); } }
        if (line.length() > 0) text(line.toString(), cx, ly, size, col, Paint.Align.CENTER);
    }
    // ---------------- LADDER ----------------
    void drawLadder() {
        bg(); header("المسيرة");
        int open = meta.ladderOpen();
        float S2 = S(), M = S2 * 0.045f;
        int n = Meta.LADDER.length;
        float r = S2 * 0.045f;
        float step = (W - 2 * M - 2 * r) / 3f;
        float[] nx = new float[n], ny = new float[n];
        for (int i = 0; i < n; i++) {
            int row = i / 4, col = i % 4;
            nx[i] = (row % 2 == 0) ? (W - M - r - col * step) : (M + r + col * step);
            ny[i] = H * (0.268f + row * 0.228f);
        }
        // connectors
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S2 * 0.006f));
        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{S2 * 0.018f, S2 * 0.014f}, 0));
        for (int i = 0; i < n - 1; i++) { p.setColor(i < open ? 0xCCFFF6E3 : 0x55FFF6E3); c.drawLine(nx[i], ny[i], nx[i + 1], ny[i + 1], p); }
        p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
        // nodes
        for (int i = 0; i < n; i++) {
            final int idx = i; Meta.Opp o = Meta.LADDER[i];
            boolean done = i < open, cur = i == open, boss = o.boss > 0;
            if (cur) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S2 * 0.006f)); p.setColor(GOLD);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{S2 * 0.014f, S2 * 0.011f}, 0));
                c.drawCircle(nx[i], ny[i], r * 1.28f, p); p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
            }
            int fill = done ? TEAL : cur ? GOLD : (boss ? CANDY : PAPER2);
            disc(nx[i], ny[i], r, fill);
            if (done) { star(nx[i], ny[i], r * 0.46f, 0xFFFFF6E3); }
            else if (boss) { star(nx[i], ny[i], r * 0.48f, 0xFFFFF6E3); }
            else num(String.valueOf(i + 1), nx[i], ny[i] + r * 0.34f, r * 0.92f, inkOn(fill), Paint.Align.CENTER);
            String nm = o.name.replace(" (زعيم)", "");
            head(nm, nx[i], ny[i] + r * 1.70f, step * 0.96f, S2 * 0.028f, cur || done ? PAPER : CHALK_D, Paint.Align.CENTER);
            line(Meta.STYLE_NAMES[o.style] + " · " + Sim.Arena.of(i).name, nx[i], ny[i] + r * 2.14f, step * 0.94f, S2 * 0.019f, CHALK_D, Paint.Align.CENTER);
            if (i <= open) btns.add(new Btn(new RectF(nx[i] - r, ny[i] - r, nx[i] + r, ny[i] + r), new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(idx); } }); } }));
        }
        // bottom bar
        float bh2 = S2 * 0.105f, by2 = H - M - bh2;
        final int nx2 = Math.min(open, n - 1); Meta.Opp op = Meta.LADDER[nx2];
        float lw = W * 0.44f;
        sticker(M, by2 + bh2 * 0.12f, lw, bh2 * 0.76f, 0x55FFF6E3, bh2 * 0.38f);
        line("المرحلة " + (nx2 + 1) + " من " + n + " · ضد " + op.name.replace(" (زعيم)", ""), M + lw - S2 * 0.030f, by2 + bh2 * 0.60f, lw - S2 * 0.06f, S2 * 0.030f, PAPER, Paint.Align.RIGHT);
        button("العب", W - M - W * 0.20f, by2, W * 0.20f, bh2, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(nx2); } }); } });
    }

    // ---------------- CUP ----------------
    void teamBox(float x, float y, float w, float h, int ladderIdx, boolean you, boolean alive, boolean hl, String ph) {
        sticker(x, y, w, h, PAPER, h * 0.30f);
        if (hl) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.006f)); p.setColor(GOLD); rf.set(x - S() * 0.003f, y - S() * 0.003f, x + w + S() * 0.003f, y + h + S() * 0.003f); c.drawRoundRect(rf, h * 0.30f, h * 0.30f, p); p.setStyle(Paint.Style.FILL); }
        if (ph != null) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, S() * 0.0018f)); p.setColor(0xFFB6ACC0);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{S() * 0.007f, S() * 0.006f}, 0));
            c.drawCircle(x + h * 0.5f, y + h / 2, h * 0.25f, p);
            p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
            line(ph, x + w - h * 0.25f, y + h * 0.64f, w - h * 1.05f, S() * 0.019f, MUTED, Paint.Align.RIGHT);
            return;
        }
        int col = you ? Meta.KIT_COLOR[meta.kit()] : (ladderIdx >= 0 ? Meta.LADDER[ladderIdx].color : 0xFFD8CEE4);
        if (you) crest(x + h * 0.5f, y + h / 2, h * 0.26f, meta.crest(), alive ? col : 0xFFD8CEE4);
        else { disc(x + h * 0.5f, y + h / 2, h * 0.26f, alive ? col : 0xFFD8CEE4); }
        String nm = you ? meta.teamName() : (ladderIdx >= 0 ? Meta.LADDER[ladderIdx].name.replace(" (زعيم)", "") : "؟");
        head(nm, x + w - h * 0.25f, y + h * 0.64f, w - h * 1.05f, S() * 0.021f, alive ? INK : MUTED, Paint.Align.RIGHT);
    }
    void cupPending(float x, float w, float yTop, float yBot) {
        line("لم تُلعب بعد", x + w / 2f, yTop - S() * 0.018f, w * 0.9f, S() * 0.022f, CHALK_X, Paint.Align.CENTER);
    }

    void cupPair(float x, float yc, float bw, float bh, int top, boolean topYou, boolean topAlive, boolean topHl, String topPh,
                 int bot, boolean botYou, boolean botAlive, boolean botHl, String botPh) {
        float y1 = yc - bh - S() * 0.004f, y2 = yc + S() * 0.004f;
        teamBox(x, y1, bw, bh, top, topYou, topAlive, topHl, topPh);
        teamBox(x, y2, bw, bh, bot, botYou, botAlive, botHl, botPh);
    }
    void cupLink(float x1, float yc1, float x2, float yc2, boolean pending) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4f);
        p.setColor(pending ? CHALK_X : CHALK_D);
        p.setPathEffect(pending ? new android.graphics.DashPathEffect(new float[]{S() * 0.012f, S() * 0.010f}, 0) : null);
        float xm = (x1 + x2) / 2f;
        c.drawLine(x1, yc1, xm, yc1, p); c.drawLine(x1, yc2, xm, yc2, p); c.drawLine(xm, yc1, xm, yc2, p); c.drawLine(xm, yc2, x2, yc2, p);
        p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
    }
    void drawCup() {
        bg(); header("كأس القوى");
        int st = meta.cupStage();
        if (st < 0) {
            float w = W * 0.62f, x = (W - w) / 2f;
            float y0c = S() * 0.165f, hc = S() * 0.545f;
            card(x, y0c, w, hc, CARD);
            line("بطولة خروج المغلوب · 8 فرق", W / 2, y0c + S() * 0.072f, w * 0.88f, S() * 0.033f, TEXT, Paint.Align.CENTER);
            String[] cl = {"ثلاثة أدوار: ربع النهائي، نصف النهائي، النهائي", "الخسارة تُخرجك، والفوز يوصلك للدور التالي", "الفائز بالنهائي يحصل على كأس وصندوق ذهبي"};
            for (int i = 0; i < cl.length; i++) line(cl[i], W / 2, y0c + S() * (0.155f + i * 0.058f), w * 0.84f, S() * 0.026f, MUTED, Paint.Align.CENTER);
            int cups = meta.kv.get("cups", 0);
            line(cups > 0 ? "كؤوسك: " + cups : "لم تفز بكأس بعد", W / 2, y0c + hc - S() * 0.075f, w * 0.8f, S() * 0.028f, cups > 0 ? ACCENT : MUTED, Paint.Align.CENTER);
            button("ابدأ الكأس", (W - w * 0.50f) / 2f, y0c + hc + S() * 0.04f, w * 0.50f, S() * 0.105f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cupStart(); } }); } });
            return;
        }
        int[] b = meta.cupBracket();
        float bw = W * 0.27f, bh = S() * 0.060f;
        float cx0 = W * 0.685f, cx1 = W * 0.365f, cx2 = W * 0.045f;
        String[] rn = Meta.CUP_ROUNDS;
        float[] cxs = {cx0, cx1, cx2};
        for (int k = 0; k < 3; k++) head(rn[k], cxs[k] + bw / 2f, S() * 0.190f, bw * 0.95f, S() * 0.026f, st == k ? CRIMSON : CHALK_D, Paint.Align.CENTER);
        int[][] qf = {{-2, b[0]}, {b[1], b[2]}, {b[3], b[4]}, {b[5], b[6]}};
        float[] qc = new float[4];
        for (int k = 0; k < 4; k++) {
            float yc = S() * 0.29f + k * S() * 0.165f; qc[k] = yc;
            boolean yourRound = st == 0 && k == 0;
            cupPair(cx0, yc, bw, bh, qf[k][0], qf[k][0] == -2, qf[k][0] != -2 || !(st == 4 && meta.cupOut() == 0), yourRound, null, qf[k][1], false, true, yourRound, null);
        }
        int semiOpp = Math.min(b[7], meta.ladderOpen() + 2), finOpp = Math.min(b[10], meta.ladderOpen() + 3);
        int out = meta.cupOut();
        // One rule for every slot: a name shows only once the tie that feeds it is finished.
        boolean qfDone = st >= 1 || st == 4;                             // every quarter-final has a result
        boolean semiDone = st == 2 || st == 3 || (st == 4 && out >= 1);  // every semi-final has a result
        boolean wonQf = (st >= 1 && st <= 3) || (st == 4 && out >= 1);   // you came through the quarter-final
        boolean wonSemi = st == 2 || st == 3;                            // you came through the semi-final
        boolean inSemi = st >= 1 && st <= 3, inFinal = st == 2 || st == 3;
        String phQ1 = "الفائز من ربع النهائي 1", phQ2 = "الفائز من ربع النهائي 2", phQ3 = "الفائز من ربع النهائي 3", phQ4 = "الفائز من ربع النهائي 4";
        String phS1 = "الفائز من نصف النهائي 1", phS2 = "الفائز من نصف النهائي 2";
        float s1 = (qc[0] + qc[1]) / 2f, s2 = (qc[2] + qc[3]) / 2f;
        boolean semiPending = !qfDone, finPending = !semiDone;
        cupLink(cx0 + bw, qc[0], cx1, s1, semiPending); cupLink(cx0 + bw, qc[1], cx1, s1, semiPending);
        cupLink(cx0 + bw, qc[2], cx1, s2, semiPending); cupLink(cx0 + bw, qc[3], cx1, s2, semiPending);
        // semi-final 1: the winner of your quarter-final (you, or the side that beat you) against the winner of QF2
        cupPair(cx1, s1, bw, bh, wonQf ? -1 : b[0], wonQf, wonQf ? inSemi : true, st == 1,
                qfDone ? null : phQ1,
                b[7], false, true, st == 1, qfDone ? null : phQ2);
        cupPair(cx1, s2, bw, bh, b[8], false, true, false, qfDone ? null : phQ3,
                b[9], false, true, false, qfDone ? null : phQ4);
        float yf = (s1 + s2) / 2f;
        cupLink(cx1 + bw, s1, cx2, yf, finPending); cupLink(cx1 + bw, s2, cx2, yf, finPending);
        // final: the winner of semi-final 1 (you, or the side that beat you there) against the winner of semi-final 2
        cupPair(cx2, yf, bw, bh, wonSemi ? -1 : b[7], wonSemi, wonSemi ? inFinal : true, st == 2,
                semiDone ? null : phS1,
                b[10], false, true, st == 2, semiDone ? null : phS2);
        if (semiPending) cupPending(cx1, bw, S() * 0.235f, qc[3] + bh);
        if (finPending) cupPending(cx2, bw, S() * 0.235f, yf + bh);
        float fy = S() * 0.855f, fh = S() * 0.105f, M2 = S() * 0.045f;
        card(M2, fy, W - 2 * M2, fh);
        if (st <= 2) {
            line("الدور القادم: " + Meta.CUP_ROUNDS[st], W - M2 - S() * 0.04f, fy + fh * 0.44f, (W - 2 * M2) * 0.55f, S() * 0.028f, TEXT, Paint.Align.RIGHT);
            line("الفوز يوصلك للدور التالي", W - M2 - S() * 0.04f, fy + fh * 0.76f, (W - 2 * M2) * 0.55f, S() * 0.022f, MUTED, Paint.Align.RIGHT);
            button("العب", M2 + S() * 0.03f, fy + fh * 0.18f, S() * 0.36f, fh * 0.64f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { startCupMatch(); } }); } });
        } else {
            line(st == 3 ? "أنت بطل الكأس" : "خرجت من الكأس", W - M2 - S() * 0.04f, fy + fh * 0.44f, (W - 2 * M2) * 0.55f, S() * 0.030f, st == 3 ? COIN : DANGER, Paint.Align.RIGHT);
            line("كؤوسك: " + meta.kv.get("cups", 0), W - M2 - S() * 0.04f, fy + fh * 0.76f, (W - 2 * M2) * 0.55f, S() * 0.022f, MUTED, Paint.Align.RIGHT);
            button("كأس جديد", M2 + S() * 0.03f, fy + fh * 0.18f, S() * 0.40f, fh * 0.64f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cupStart(); } }); } });
        }
    }
    void startCupMatch() { openPre(2, 0, S_CUP); }

    // ---------------- SQUAD ----------------
    void drawSquad() {
        bg(); header("الفريق والقوى");
        String[] tabs = {"اللاعبون", "التشكيل", "القوى", "المظهر", "الهوية"};
        float S2 = S(), M = S2 * 0.045f, g = S2 * 0.016f, tw = (W - 2 * M - 4 * g) / 5f, th = S2 * 0.082f, ty = S2 * 0.168f;
        for (int i = 0; i < 5; i++) {
            final int ti = i;
            button(tabs[i], W - M - (i + 1) * tw - i * g, ty, tw, th, tab == i ? GOLD : PAPER, new Runnable() { public void run() { click(new Runnable() { public void run() { tab = ti; } }); } });
        }
        if (tab == 0) squadPlayers(); else if (tab == 1) squadFormations(); else if (tab == 2) squadPowers(); else if (tab == 3) squadLook(); else squadIdentity();
    }
    boolean inLineup(int ch) { for (int i = 0; i < 5; i++) if (meta.lineup(i) == ch) return true; return false; }
    void squadPlayers() {
        float S2 = S(), M = S2 * 0.045f, g = S2 * 0.014f;
        float panelW = S2 * 0.34f, areaW = W - 2 * M - panelW - S2 * 0.028f;
        float cw = (areaW - 4 * g) / 5f, chh = S2 * 0.150f, y0 = S2 * 0.262f;
        for (int i = 0; i < Meta.CHARS.length; i++) {
            int col = i % 5, row = i / 5;
            float x = W - M - cw - col * (cw + g), y = y0 + row * (chh + g); final int ci = i;
            boolean own = meta.owned(i);
            sticker(x, y, cw, chh, PAPER, S2 * 0.026f);
            if (inLineup(i)) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S2 * 0.006f)); p.setColor(GOLD); rf.set(x - S2 * 0.004f, y - S2 * 0.004f, x + cw + S2 * 0.004f, y + chh + S2 * 0.004f); c.drawRoundRect(rf, S2 * 0.030f, S2 * 0.030f, p); p.setStyle(Paint.Style.FILL); }
            crest(x + cw - chh * 0.38f, y + chh * 0.44f, chh * 0.225f, i % 6, own ? Meta.KIT_COLOR[meta.kit()] : 0xFFD8CEE4);
            num(String.valueOf(meta.level(i)), x + S2 * 0.018f, y + chh * 0.33f, chh * 0.21f, own ? CANDY : MUTED, Paint.Align.LEFT);
            head(Meta.CHARS[i].name, x + cw - chh * 0.70f, y + chh * 0.38f, cw * 0.54f, chh * 0.175f, own ? INK : MUTED, Paint.Align.RIGHT);
            line(Meta.ROLE_NAMES[Meta.CHARS[i].role], x + cw - chh * 0.70f, y + chh * 0.60f, cw * 0.54f, chh * 0.125f, MUTED, Paint.Align.RIGHT);
            if (own) { for (int s2 = 0; s2 < 3; s2++) star(x + S2 * 0.024f + s2 * S2 * 0.017f, y + chh * 0.80f, S2 * 0.0072f, s2 < Math.min(3, 1 + meta.level(i) / 2) ? GOLD : 0xFFCFC5D6); }
            else line("غير مملوك", x + S2 * 0.018f, y + chh * 0.84f, cw * 0.52f, chh * 0.135f, MUTED, Paint.Align.LEFT);
            btns.add(new Btn(new RectF(x, y, x + cw, y + chh), new Runnable() { public void run() { click(new Runnable() { public void run() { selChar = ci; } }); } }));
        }
        final int ch = selChar; float[] st = meta.stats(ch);
        float px = M, py = S2 * 0.262f, ph = H - py - S2 * 0.060f;
        sticker(px, py, panelW, ph, PAPER, S2 * 0.034f);
        num(String.valueOf(meta.level(ch)), px + panelW / 2, py + S2 * 0.105f, S2 * 0.090f, CANDY, Paint.Align.CENTER);
        head(Meta.CHARS[ch].name, px + panelW / 2, py + S2 * 0.160f, panelW * 0.86f, S2 * 0.045f, INK, Paint.Align.CENTER);
        line(Meta.ROLE_NAMES[Meta.CHARS[ch].role] + " · المستوى " + meta.level(ch), px + panelW / 2, py + S2 * 0.196f, panelW * 0.86f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        for (int s2 = 0; s2 < 5; s2++) star(px + panelW * 0.5f + (s2 - 2) * S2 * 0.030f, py + S2 * 0.232f, S2 * 0.013f, s2 < Math.min(5, 1 + meta.level(ch) / 2) ? GOLD : 0xFFCFC5D6);
        String[] sn = {"السرعة", "التسديد", "الدفاع", "الحراسة"};
        for (int i = 0; i < 4; i++) {
            float byy = py + S2 * 0.280f + i * S2 * 0.062f;
            line(sn[i], px + panelW - S2 * 0.028f, byy + S2 * 0.026f, S2 * 0.18f, S2 * 0.026f, INK, Paint.Align.RIGHT);
            float bw2 = panelW * 0.46f, bx2 = px + S2 * 0.028f, bh2 = S2 * 0.020f;
            rf.set(bx2, byy + S2 * 0.008f, bx2 + bw2, byy + S2 * 0.008f + bh2); p.setColor(0xFFE7DDD0); c.drawRoundRect(rf, bh2 * 0.5f, bh2 * 0.5f, p);
            rf.set(bx2, byy + S2 * 0.008f, bx2 + bw2 * Math.min(1f, st[i] / 12f), byy + S2 * 0.008f + bh2); p.setColor(TEAL); c.drawRoundRect(rf, bh2 * 0.5f, bh2 * 0.5f, p);
            num(String.valueOf((int) st[i]), bx2 - S2 * 0.008f, byy + S2 * 0.026f, S2 * 0.026f, MUTED, Paint.Align.RIGHT);
        }
        float cardY = py + ph - S2 * 0.086f;
        sticker(px + S2 * 0.026f, cardY, panelW - S2 * 0.052f, S2 * 0.062f, GOLD, S2 * 0.031f);
        line("بطاقات " + Meta.CHARS[ch].name + ": " + meta.cards(ch), px + panelW / 2, cardY + S2 * 0.042f, panelW * 0.84f, S2 * 0.028f, INK, Paint.Align.CENTER);
    }
    /** The four pre-match shapes, drawn on real pitches from the same numbers the match uses. */
    void squadFormations() {
        float S2 = S(), M = S2 * 0.045f, g = S2 * 0.018f;
        int n = meta.squadN(), cur = meta.form();
        float pw = (W - 2 * M - 3 * g) / 4f, py = S2 * 0.318f, ph = S2 * 0.545f;
        head("التشكيل قبل المباراة · " + n + " ضد " + n, W - M, S2 * 0.298f, W * 0.55f, S2 * 0.028f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < Sim.formCount(); i++) {
            final int fi = i;
            float x = W - M - pw - i * (pw + g);
            boolean on = i == cur;
            sticker(x, py, pw, ph, on ? 0xFFFFF1CE : PAPER, S2 * 0.030f);
            head(Sim.FORM_NAMES[i], x + pw / 2, py + S2 * 0.044f, pw * 0.80f, S2 * 0.036f, INK, Paint.Align.CENTER);
            line(Sim.formLabel(n, fi), x + pw / 2, py + S2 * 0.072f, pw * 0.70f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            float fx = x + S2 * 0.020f, fy = py + S2 * 0.088f, fw = pw - S2 * 0.040f, fh = ph - S2 * 0.212f;
            p.setColor(on ? 0xFF2F8F4E : 0xFF7C9A86);
            rf.set(fx, fy, fx + fw, fy + fh); c.drawRoundRect(rf, S2 * 0.014f, S2 * 0.014f, p);
            p.setColor(0x55FFFFFF); p.setStrokeWidth(Math.max(1.5f, S2 * 0.0035f)); p.setStyle(Paint.Style.STROKE);
            c.drawLine(fx + fw * 0.5f, fy, fx + fw * 0.5f, fy + fh, p);
            c.drawCircle(fx + fw * 0.5f, fy + fh * 0.5f, fh * 0.13f, p);
            p.setStyle(Paint.Style.FILL);
            int[][] ff = Sim.formation(n, fi);
            for (int k = 0; k < ff.length; k++) {
                float dx = fx + fw * (ff[k][1] / 100f), dy = fy + fh * (ff[k][2] / 60f);
                int col = k == 0 ? 0xFFFFD24A : ff[k][0] == Sim.DEF ? BLUE : ff[k][0] == Sim.ST ? CANDY : TEAL;
                disc(dx, dy, S2 * 0.013f, col);
            }
            int[] ln = Sim.formLines(n, fi);
            line("دفاع " + ln[0] + " · وسط " + ln[1] + " · هجوم " + ln[2], x + pw / 2, py + ph - S2 * 0.070f, pw * 0.90f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            line(on ? "مختار" : "اضغط للاختيار", x + pw / 2, py + ph - S2 * 0.030f, pw * 0.72f, S2 * 0.024f, on ? CANDY : MUTED, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(x, py, x + pw, py + ph), new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setForm(fi); } }); } }));
        }
    }
    void squadPowers() {
        float rh = S() * 0.105f;
        for (int i = 0; i < 6; i++) {
            final int pi = i; float y = S() * 0.24f + i * (rh + S() * 0.01f);
            sticker(W * 0.02f, y, W * 0.96f, rh, PAPER, S() * 0.030f);
            boolean own = meta.powerOwned(i);
            int[] pcol = {GOLD, CANDY, BLUE, TEAL, LILAC, ORANGE};
            disc(W * 0.07f, y + rh / 2, rh * 0.36f, own ? pcol[i % 6] : 0xFFD8CEE4);
            num(String.valueOf(i + 1), W * 0.07f, y + rh * 0.65f, rh * 0.40f, own ? inkOn(pcol[i % 6]) : MUTED, Paint.Align.CENTER);
            text(Meta.POWER_NAMES[i] + (own ? "  م" + meta.powerLevel(i) : ""), W * 0.97f, y + rh * 0.4f, rh * 0.36f, own ? TEXT : MUTED, Paint.Align.RIGHT);
            text(Meta.POWER_DESC[i], W * 0.97f, y + rh * 0.8f, rh * 0.24f, MUTED, Paint.Align.RIGHT);
            float bw = W * 0.17f, bh = rh * 0.7f;
            if (own) {
                button(meta.equipped(i) ? "مُجهّز" : "جهّز", W * 0.12f, y + rh * 0.15f, bw, bh, meta.equipped(i) ? ACCENT : 0xFF6E6F5F, new Runnable() { public void run() { click(new Runnable() { public void run() { if (!meta.toggleEquip(pi)) say("الحد 4 قوى، وواحدة على الأقل"); } }); } });
                button(meta.powerLevel(i) >= 5 ? "الأعلى" : "ترقية " + meta.powerUpgradeCost(i), W * 0.12f + bw + W * 0.01f, y + rh * 0.15f, bw, bh, meta.coins() >= meta.powerUpgradeCost(i) && meta.powerLevel(i) < 5 ? COIN : 0xFFCBC2AC, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.upgradePower(pi)) say("تمت ترقية القوة"); else say("لا تكفي العملات"); } }); } });
            } else button("فتح " + Meta.POWER_UNLOCK_COST[i], W * 0.12f, y + rh * 0.15f, bw * 1.5f, bh, meta.coins() >= Meta.POWER_UNLOCK_COST[i] ? ACCENT : 0xFFCBC2AC, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.unlockPower(pi)) say("تم فتح القوة"); else say("لا تكفي العملات"); } }); } });
        }
    }
    void squadLook() {
        head("الأطقم", W * 0.97f, S() * 0.325f, W * 0.3f, S() * 0.040f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < 5; i++) { final int k = i; float x = W * 0.12f + i * W * 0.17f, y = S() * 0.34f, s = W * 0.14f;
            sticker(x, y, s, s * 1.15f, PAPER, S() * 0.026f); if (meta.kit() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.006f)); p.setColor(GOLD); rf.set(x - S() * 0.003f, y - S() * 0.003f, x + s + S() * 0.003f, y + s * 1.15f + S() * 0.003f); c.drawRoundRect(rf, S() * 0.030f, S() * 0.030f, p); p.setStyle(Paint.Style.FILL); } disc(x + s / 2, y + s * 0.45f, s * 0.30f, Meta.KIT_COLOR[i]);
            text(Meta.KIT_NAME[i], x + s / 2, y + s * 0.95f, s * 0.17f, TEXT, Paint.Align.CENTER); text(meta.kitOwned(i) ? (meta.kit() == i ? "مختار" : "ملكك") : Meta.KIT_COST[i] + " ع", x + s / 2, y + s * 1.1f, s * 0.14f, meta.kitOwned(i) ? MUTED : COIN, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(x, y, x + s, y + s * 1.15f), new Runnable() { public void run() { click(new Runnable() { public void run() { if (!meta.buyOrSelectKit(k)) say("لا تكفي العملات"); } }); } })); }
        head("الكرات", W * 0.97f, S() * 0.645f, W * 0.3f, S() * 0.040f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < 4; i++) { final int k = i; float x = W * 0.12f + i * W * 0.17f, y = S() * 0.68f, s = W * 0.14f;
            sticker(x, y, s, s * 1.15f, PAPER, S() * 0.026f); if (meta.ball() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.006f)); p.setColor(GOLD); rf.set(x - S() * 0.003f, y - S() * 0.003f, x + s + S() * 0.003f, y + s * 1.15f + S() * 0.003f); c.drawRoundRect(rf, S() * 0.030f, S() * 0.030f, p); p.setStyle(Paint.Style.FILL); } drawBall(x + s / 2, y + s * 0.4f, s * 0.28f, anim, i);
            text(Meta.BALL_NAME[i], x + s / 2, y + s * 0.88f, s * 0.17f, TEXT, Paint.Align.CENTER); text(meta.ballOwned(i) ? (meta.ball() == i ? "مختارة" : "ملكك") : Meta.BALL_COST[i] + " ع", x + s / 2, y + s * 1.07f, s * 0.14f, meta.ballOwned(i) ? MUTED : COIN, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(x, y, x + s, y + s * 1.15f), new Runnable() { public void run() { click(new Runnable() { public void run() { if (!meta.buyOrSelectBall(k)) say("لا تكفي العملات"); } }); } })); }
    }

    void squadIdentity() {
        head("اسم الفريق", W * 0.97f, S() * 0.30f, W * 0.3f, S() * 0.046f, CHALK, Paint.Align.RIGHT);
        panel(W * 0.3f, S() * 0.33f, W * 0.4f, S() * 0.12f, SAND2); head(meta.teamName(), W / 2, S() * 0.33f + S() * 0.085f, W * 0.36f, S() * 0.056f, TEXT, Paint.Align.CENTER);
        button("السابق", W * 0.735f, S() * 0.345f, W * 0.13f, S() * 0.09f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() - 1); } }); } });
        button("التالي", W * 0.135f, S() * 0.345f, W * 0.13f, S() * 0.09f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() + 1); } }); } });
        button("كتابة اسم خاص ✏️", W / 2 - W * 0.16f, S() * 0.465f, W * 0.32f, S() * 0.080f, GOLD, new Runnable() {
            public void run() {
                click(new Runnable() {
                    public void run() {
                        if (getContext() instanceof MainActivity) {
                            ((MainActivity) getContext()).promptTeamName();
                        }
                    }
                });
            }
        });
        head("الشعار", W * 0.97f, S() * 0.585f, W * 0.3f, S() * 0.046f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < 6; i++) { final int k = i; float s = W * 0.12f, x = W * 0.1f + i * W * 0.14f, y = S() * 0.63f;
            sticker(x, y, s, s, PAPER, S() * 0.026f); if (meta.crest() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.006f)); p.setColor(GOLD); rf.set(x - S() * 0.003f, y - S() * 0.003f, x + s + S() * 0.003f, y + s + S() * 0.003f); c.drawRoundRect(rf, S() * 0.030f, S() * 0.030f, p); p.setStyle(Paint.Style.FILL); } crest(x + s / 2, y + s / 2, s * 0.30f, i, Meta.KIT_COLOR[meta.kit()]);
            btns.add(new Btn(new RectF(x, y, x + s, y + s), new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setCrest(k); } }); } })); }
    }
    // ---------------- MISSIONS ----------------
    void drawMissions() {
        bg(); header("المهام اليومية");
        float S2 = S(), M = S2 * 0.045f, fw = W - 2 * M;
        float listY = S2 * 0.195f, rowH = S2 * 0.190f, gap = S2 * 0.026f;
        for (int i = 0; i < 3; i++) {
            final int mi = i; float ry = listY + i * (rowH + gap);
            boolean done = meta.missionDone(i), cl = meta.missionClaimed(i);
            sticker(M, ry, fw, rowH, done ? 0xFFE9FBF4 : PAPER, S2 * 0.030f);
            float bw = S2 * 0.290f, bx = M + S2 * 0.040f;
            float rr = rowH * 0.20f;
            disc(M + fw - S2 * 0.040f - rr, ry + rowH * 0.30f, rr, done ? TEAL : GOLD);
            num(String.valueOf(i + 1), M + fw - S2 * 0.040f - rr, ry + rowH * 0.30f + rr * 0.34f, rr * 0.95f, INK, Paint.Align.CENTER);
            head("مهمة " + (i + 1), M + fw - S2 * 0.040f - rr * 2.4f, ry + rowH * 0.38f, fw * 0.40f, S2 * 0.026f, MUTED, Paint.Align.RIGHT);
            wrapCap(meta.missionText(i), M + fw - S2 * 0.045f, ry + rowH * 0.62f, fw - bw - S2 * 0.12f, S2 * 0.034f, INK, S2 * 0.044f, 2);
            float frac = Math.min(1f, meta.missionProgress(i) / (float) meta.mTarget[i]);
            float pw = S2 * 0.190f, ph = S2 * 0.036f, px = M + fw - S2 * 0.048f - pw, py = ry + rowH * 0.78f;
            rf.set(px, py, px + pw, py + ph); p.setColor(0xFFE7DDD0); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p);
            if (frac > 0) { rf.set(px, py, px + Math.max(ph, pw * frac), py + ph); p.setColor(done ? TEAL : CANDY); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p); }
            num(meta.missionProgress(i) + " / " + meta.mTarget[i], px - S2 * 0.016f, py + ph * 0.5f + S2 * 0.012f, S2 * 0.030f, done ? TEAL : INK, Paint.Align.RIGHT);
            button(cl ? "تم" : "خذ " + meta.mReward[i], bx, ry + rowH * 0.26f, bw, rowH * 0.50f, (done && !cl) ? GOLD : PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.claim(mi)) { say("+" + meta.mReward[mi] + " عملة"); sfx.play(Sfx.WIN); } } }); } });
        }
        line("تتجدد المهام كل يوم", W / 2, H - S2 * 0.042f, W * 0.6f, S2 * 0.026f, CHALK_D, Paint.Align.CENTER);
    }
    float y0p(float v) { return v; }
    int setRow = 0;
    String lenLabel(int sec) { return sec == 60 ? "دقيقة" : sec == 90 ? "دقيقة ونصف" : sec == 120 ? "دقيقتان" : "ثلاث دقائق"; }
    void setItem(int idx, String label, String val, boolean on, final Runnable act) {
        float S2 = S(), M = S2 * 0.045f, gx2 = S2 * 0.022f, w = (W - 2 * M - 2 * gx2) / 3f, h = S2 * 0.098f; int col = setRow / 5, row = setRow % 5; float x = W - M - w - col * (w + gx2), y = S2 * 0.205f + row * (h + S2 * 0.014f);
        setRow++;
        sticker(x, y, w, h, PAPER, S() * 0.026f);
        head(label, x + w - S2 * 0.020f, y + h * 0.62f, w * 0.58f, S() * 0.028f, INK, Paint.Align.RIGHT);
        button(val, x + S2 * 0.022f, y + h * 0.18f, S2 * 0.30f, h * 0.64f, GOLD, act);
    }
    void drawSettings() {
        bg(); header("الإعدادات"); setRow = 0;
        final String[] keys = {"music", "sfx", "vib"}; String[] names = {"الموسيقى", "المؤثرات الصوتية", "الاهتزاز"};
        for (int i = 0; i < 3; i++) { final int k = i; boolean on = meta.kv.get(keys[i], 1) == 1; setItem(i, names[i], on ? "مفعّل" : "متوقف", on, new Runnable() { public void run() { meta.toggle(keys[k], 1); sfx.sfxOn = meta.sfx(); sfx.setMusic(meta.music()); } }); }
        setItem(3, "التحكم بالحارس", Meta.KMODE_NAMES[meta.keeperMode()], meta.keeperMode() > 0, new Runnable() { public void run() { meta.cycleKeeperMode(); } });
        setItem(9, "الملعب", Meta.ARENA_SEL[meta.arenaSel()], true, new Runnable() { public void run() { meta.cycleArena(); } });
        setItem(4, "زاوية الكاميرا", Meta.CAM_NAMES[meta.cam()], true, new Runnable() { public void run() { meta.cycleCam(); } });
        setItem(5, "مدة المباراة", lenLabel(meta.matchLen()), true, new Runnable() { public void run() { meta.cycleMatchLen(); } });
        setItem(7, "لون بشرة لاعبيك", meta.pskin() == 0 ? "متنوع" : "لون " + meta.pskin(), true, new Runnable() { public void run() { meta.cyclePskin(); } });
        setItem(8, "شكل اللاعبين", Meta.HAIR_NAMES[meta.phair()], true, new Runnable() { public void run() { meta.cyclePhair(); } });
        setItem(6, "شرح اللعب", "إعادة", true, new Runnable() { public void run() { meta.kv.put("tut", 0); meta.kv.commit(); say("سيظهر الشرح قبل المباراة القادمة"); } });
        setItem(10, "عدّاد الإطارات", meta.fpsOn() ? "مفعّل" : "متوقف", meta.fpsOn(), new Runnable() { public void run() { meta.toggleFps(); } });
        setItem(11, "سرعة اللعب", Meta.SPEED_NAMES[meta.speed()], true, new Runnable() { public void run() { meta.setSpeed((meta.speed() + 1) % Meta.SPEED_NAMES.length); } });
        setItem(12, "معدل الإطارات", Meta.FRAME_NAMES[meta.frameMode()], true, new Runnable() { public void run() { meta.setFrameMode((meta.frameMode() + 1) % Meta.FRAME_NAMES.length); applyFrameTarget(); } });
    }

    // ---------------- AD SLOTS ----------------
    // Demo creatives drawn by the game itself: the banner and the full-page ad always render,
    // online or offline, so the placements can be seen and judged before any ad network is wired in.
    static final String[][] AD_CREATIVES = {
        {"قرين — لعبة التوأم", "ألغاز سريعة من نڤيرا · العب مجاناً"},
        {"تحدّي التسديد", "سجّل من أصعب زاوية · جولة سريعة"},
        {"مساحة إعلانك هنا", "إعلان تجريبي من نڤيرا"}
    };
    static final int[] AD_COL = {0xFFB07CE8, 0xFF2FC9A8, 0xFFFFC53D};
    float adT;
    int adIx() { return ((int) (anim / 6f)) % AD_CREATIVES.length; }
    void adTag(float x, float y, float h) {
        float tw = h * 2.1f;
        sticker(x, y, tw, h, 0xFFF6E7C8, h * 0.45f);
        line("إعلان", x + tw / 2, y + h * 0.70f, tw * 0.78f, h * 0.56f, MUTED, Paint.Align.CENTER);
    }
    void drawAdBanner() {
        float S2 = S(), M = S2 * 0.045f, w = W - 2 * M, h = S2 * 0.092f, x = M, y = S2 * 0.698f;
        int i = adIx(); String[] cr = AD_CREATIVES[i];
        sticker(x, y, w, h, PAPER, S2 * 0.024f);
        // creative block on the left
        float ib = h * 0.70f, ix = x + S2 * 0.016f, iy = y + (h - ib) / 2f;
        sticker(ix, iy, ib, ib, AD_COL[i], ib * 0.26f);
        star(ix + ib / 2, iy + ib / 2, ib * 0.30f, 0xFFFFF6E3);
        // call to action and the ad's own rating line
        float cbw = h * 1.55f, cbh = h * 0.54f, cbx = ix + ib + S2 * 0.020f, cby = y + (h - cbh) / 2f;
        sticker(cbx, cby, cbw, cbh, GOLD, cbh * 0.5f);
        tp.setTypeface(tHead);
        line("تثبيت", cbx + cbw / 2, cby + cbh * 0.68f, cbw * 0.82f, cbh * 0.52f, INK, Paint.Align.CENTER);
        tp.setTypeface(tBody);
        line("★ 4.8 · +50 ألف تحميل", cbx + cbw + S2 * 0.022f, y + h * 0.62f, w * 0.26f, h * 0.20f, MUTED, Paint.Align.LEFT);
        // copy, right aligned
        float tw = w * 0.46f;
        head(cr[0], x + w - S2 * 0.020f, y + h * 0.56f, tw, h * 0.32f, INK, Paint.Align.RIGHT);
        line(cr[1], x + w - S2 * 0.020f, y + h * 0.86f, tw, h * 0.20f, MUTED, Paint.Align.RIGHT);
        // ad label, riding the panel edge like the other ribbons in the album
        float lw = h * 1.10f, lh = h * 0.32f;
        sticker(x + w - S2 * 0.020f - lw, y - lh * 0.46f, lw, lh, CANDY, lh * 0.46f);
        line("إعلان", x + w - S2 * 0.020f - lw / 2, y + lh * 0.10f, lw * 0.80f, lh * 0.58f, 0xFFFFF6E3, Paint.Align.CENTER);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), new Runnable() { public void run() { click(new Runnable() { public void run() { say("إعلان تجريبي — مكان إعلان Google الحقيقي"); } }); } }));
    }
    void adTick(float dt) { if (adT > 0) adT -= dt; }
    void drawAd() {
        bg();
        float S2 = S();
        p.setShader(null); p.setColor(0x66000000); c.drawRect(0, 0, W, H, p);
        float cw = Math.min(W * 0.62f, S2 * 1.40f), ch = S2 * 0.560f, cx = (W - cw) / 2f, cy = S2 * 0.105f;
        sticker(cx, cy, cw, ch, PAPER, S2 * 0.032f);
        int i = adIx(); String[] cr = AD_CREATIVES[i];
        // creative panel
        float pb = cw * 0.86f, ph = ch * 0.44f, px = cx + (cw - pb) / 2f, py = cy + ch * 0.075f;
        sticker(px, py, pb, ph, AD_COL[i], S2 * 0.024f);
        star(px + pb / 2, py + ph / 2, S2 * 0.075f, 0xFFFFF6E3);
        head(cr[0], cx + cw / 2, cy + ch * 0.615f, cw * 0.86f, S2 * 0.046f, INK, Paint.Align.CENTER);
        line(cr[1], cx + cw / 2, cy + ch * 0.705f, cw * 0.86f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        float c2w = cw * 0.52f, c2h = S2 * 0.085f, c2x = cx + (cw - c2w) / 2f, c2y = cy + ch * 0.770f;
        sticker(c2x, c2y, c2w, c2h, GOLD, c2h * 0.5f);
        tp.setTypeface(tHead);
        line("تثبيت الآن", c2x + c2w / 2, c2y + c2h * 0.68f, c2w * 0.84f, c2h * 0.50f, INK, Paint.Align.CENTER);
        tp.setTypeface(tBody);
        line("إعلان تجريبي · مكان إعلان Google — نسخة تجريبية", cx + cw / 2, cy + ch * 0.930f, cw * 0.90f, S2 * 0.020f, MUTED, Paint.Align.CENTER);
        // ad label, on the panel edge
        float lw = S2 * 0.105f, lh = S2 * 0.040f;
        sticker(cx + S2 * 0.024f, cy - lh * 0.42f, lw, lh, PAPER2, lh * 0.46f);
        line("إعلان", cx + S2 * 0.024f + lw / 2, cy + lh * 0.10f, lw * 0.80f, lh * 0.58f, MUTED, Paint.Align.CENTER);
        // continue
        float bw = W * 0.30f, bh = S2 * 0.100f, bx = (W - bw) / 2f, by = S2 * 0.775f;
        if (adT > 0) {
            sticker(bx, by, bw, bh, PAPER2, bh * 0.5f);
            head("متابعة بعد " + (int) Math.ceil(adT), bx + bw / 2, by + bh * 0.68f, bw * 0.82f, bh * 0.44f, MUTED, Paint.Align.CENTER);
        } else {
            button("متابعة", bx, by, bw, bh, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_RESULT; } }); } });
        }
    }

    // ---------------- PRE-MATCH: difficulty, squad size, length ----------------
    String durLabel(int sec) { return sec < 60 ? sec + " ثانية" : lenLabel(sec); }
    int lenIndex(int sec) { for (int i = 0; i < Meta.LEN_OPTIONS.length; i++) if (Meta.LEN_OPTIONS[i] == sec) return i; return 1; }
    /** One pre-match row: label on the right, a chip per option on the left. kind -1 draws a read-only value. */
    void preRow(String label, String[] opts, int sel, float y, float rh, final int kind) {
        float S2 = S(), M = S2 * 0.045f, w = W - 2 * M;
        chipRow(label, opts, sel, M, y, w, rh, kind);
    }
    /** A labelled row of option chips, shared by the pre-match screen and the pause menu. */
    void chipRow(String label, String[] opts, int sel, float x0, float y, float w, float rh, final int kind) {
        float S2 = S(), M = x0;
        sticker(M, y, w, rh, PAPER, S2 * 0.026f);
        head(label, M + w - S2 * 0.024f, y + rh * 0.63f, w * 0.40f, rh * 0.30f, INK, Paint.Align.RIGHT);
        float ax = M + S2 * 0.026f, aw = w * 0.52f, ch2 = rh * 0.58f, cy3 = y + (rh - ch2) / 2f;
        float cgap = S2 * 0.012f, cw3 = (aw - (opts.length - 1) * cgap) / opts.length;
        for (int i = 0; i < opts.length; i++) {
            final int vi = i;
            float cx3 = ax + i * (cw3 + cgap);
            boolean on = i == sel;
            sticker(cx3, cy3, cw3, ch2, on ? GOLD : PAPER2, ch2 * 0.44f);
            tp.setTypeface(tHead);
            line(opts[i], cx3 + cw3 / 2, cy3 + ch2 * 0.68f, cw3 * 0.82f, ch2 * 0.50f, on ? INK : MUTED, Paint.Align.CENTER);
            tp.setTypeface(tBody);
            if (kind >= 0) btns.add(new Btn(new RectF(cx3, cy3, cx3 + cw3, cy3 + ch2), new Runnable() { public void run() { click(new Runnable() { public void run() { prePick(kind, vi); } }); } }));
        }
    }
    void prePick(int kind, int v) {
        if (kind == 0) meta.setDifficulty(v);
        else if (kind == 1) meta.setSquadN(Meta.SQUAD_OPTIONS[v]);
        else if (kind == 2) meta.setMatchLen(Meta.LEN_OPTIONS[v]);
        else if (kind == 3) meta.setForm(v);
        else if (kind == 4) meta.setSpeed(v);
        else if (kind == 5) {
            meta.setMatchLen(Meta.LEN_OPTIONS[v]);
            if (sim != null) { sim.matchLen = meta.matchLen(); sim.extraLen = sim.matchLen >= 150 ? 45f : 30f; }
        }
        else if (kind == 6) { meta.setSound(v == 0); sfx.sfxOn = meta.sfx(); sfx.setMusic(meta.music()); }
        else if (kind == 7) meta.setVib(v == 0);
    }
    void drawPre() {
        bg();
        header("قبل المباراة", new Runnable() { public void run() { screen = preBack; } });
        float S2 = S(), M = S2 * 0.045f;
        final int opp = preMode == 1 ? Meta.CHALS[preIdx].opp : preMode == 2 ? meta.cupOpp() : preMode == 3 ? meta.lgOppIdx() : preIdx;
        String oppName = preMode == 1 ? "تحدّي " + Meta.CHALS[preIdx].name : Meta.LADDER[opp].name.replace(" (زعيم)", "");
        String stage = preMode == 1 ? "تحدّي" : preMode == 2 ? "كأس القوى · " + Meta.CUP_ROUNDS[Math.max(0, Math.min(2, meta.cupStage()))]
                : preMode == 3 ? "دوري النجوم · " + meta.divName() + " · الجولة " + (meta.lgRound() + 1) + " من " + Meta.LG_ROUNDS
                : "المسيرة · الموسم " + meta.season() + " · المرحلة " + (preIdx + 1) + " من " + Meta.LADDER.length;
        // match card
        float fw = W - 2 * M, fy = S2 * 0.175f, fh = S2 * 0.215f;
        sticker(M, fy, fw, fh, PAPER, S2 * 0.030f);
        float ribW = Math.min(fw * 0.46f, S2 * 0.360f), ribH = S2 * 0.050f;
        sticker(M + fw - ribW - S2 * 0.020f, fy - ribH * 0.42f, ribW, ribH, CANDY, ribH * 0.46f);
        head(stage, M + fw - S2 * 0.020f - ribW / 2, fy + ribH * 0.18f, ribW * 0.88f, ribH * 0.60f, 0xFFFFF6E3, Paint.Align.CENTER);
        float cy2 = fy + fh * 0.38f, ccx = S2 * 0.050f;
        crest(M + fw * 0.80f, cy2, ccx, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(M + fw * 0.20f, cy2, ccx, opp % 6, Meta.LADDER[opp].color);
        disc(M + fw * 0.50f, cy2, S2 * 0.056f, GOLD);
        num("VS", M + fw * 0.50f, cy2 + S2 * 0.019f, S2 * 0.048f, INK, Paint.Align.CENTER);
        head(meta.teamName(), M + fw * 0.80f, cy2 + ccx + S2 * 0.048f, fw * 0.30f, S2 * 0.030f, INK, Paint.Align.CENTER);
        head(oppName, M + fw * 0.20f, cy2 + ccx + S2 * 0.048f, fw * 0.34f, S2 * 0.030f, INK, Paint.Align.CENTER);
        line(meta.squadN() + " ضد " + meta.squadN() + "  ·  " + Sim.FORM_NAMES[meta.form()] + "  ·  " + Meta.DIFF_NAMES[meta.difficulty()] + "  ·  " + Meta.SPEED_NAMES[meta.speed()] + "  ·  " + (preMode == 1 ? durLabel(Meta.CHALS[preIdx].len) : durLabel(meta.matchLen())),
                M + fw / 2, fy + fh * 0.92f, fw * 0.90f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
        // three setting rows
        float y0 = S2 * 0.400f, rh = S2 * 0.072f, gap = S2 * 0.010f;
        preRow("الصعوبة", Meta.DIFF_NAMES, meta.difficulty(), y0, rh, 0);
        String[] sq = new String[Meta.SQUAD_OPTIONS.length];
        for (int i = 0; i < sq.length; i++) sq[i] = String.valueOf(Meta.SQUAD_OPTIONS[i]);
        int sqSel = 0; for (int i = 0; i < Meta.SQUAD_OPTIONS.length; i++) if (Meta.SQUAD_OPTIONS[i] == meta.squadN()) sqSel = i;
        preRow("عدد اللاعبين", sq, sqSel, y0 + (rh + gap), rh, 1);
        preRow("التشكيل", Sim.FORM_NAMES, meta.form(), y0 + 2 * (rh + gap), rh, 3);
        preRow("سرعة اللعب", Meta.SPEED_NAMES, meta.speed(), y0 + 3 * (rh + gap), rh, 4);
        if (preMode == 1) preRow("مدة التحدي", new String[]{durLabel(Meta.CHALS[preIdx].len)}, 0, y0 + 4 * (rh + gap), rh, -1);
        else preRow("مدة المباراة", new String[]{"دقيقة", "دقيقة ونصف", "دقيقتان", "ثلاث دقائق"}, lenIndex(meta.matchLen()), y0 + 4 * (rh + gap), rh, 2);
        button("ابدأ المباراة", W * 0.3f, S() * 0.845f, W * 0.4f, S() * 0.105f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { launchPre(); } }); } });
    }

    // ---------------- MATCH ----------------
    // ---- pre-match settings: difficulty, squad size, match length ----
    int preMode = 0, preIdx = 0, preBack = S_MENU;
    boolean isOnlineMatch = false;
    void openPre(int m, int i, int back) { isOnlineMatch = false; preMode = m; preIdx = i; preBack = back; screen = S_PRE; }
    void startMatch(int idx) { openPre(0, idx, S_LADDER); }
    void startChallenge(int ci) { openPre(1, ci, S_CHALS); }

    // ---------------- online: the session this screen talks to ----------------
    OnlineSession net;
    int ctrlTeam = 0;                 // 0 = this phone plays team 0, 1 = it is the guest playing team 1
    String onlineHome = "", onlineAway = "";
    String onlineNotice = "";        // drawn as a thin line inside the lobby, never over the buttons
    int onlineCrest0 = 0, onlineCrest1 = 0;

    /** The view the background service ticks, so a room stays alive while the app is away. */
    static volatile GameView live;
    static void onlineAwayTick() { GameView g = live; if (g != null) g.netTickAway(); }
    boolean keepingRoom;

    final OnlineSession.Ui netUi = new OnlineSession.Ui() {
        public void onStateChanged() { keepRoomAlive(); invalidate(); }
        public void onMatchStart(Sim s) {
            isOnlineMatch = true;
            mode = 99;
            ctrlTeam = (net != null && !net.host) ? 1 : 0;
            String peer = net == null || net.peerName.isEmpty() ? "الخصم" : net.peerName;
            if (ctrlTeam == 0) { onlineHome = meta.teamName(); onlineAway = peer; }
            else { onlineHome = peer; onlineAway = meta.teamName(); }
            onlineCrest0 = ctrlTeam == 0 ? meta.crest() : 0;
            onlineCrest1 = ctrlTeam == 1 ? meta.crest() : 0;
            beginMatch(s);
        }
        public void onEvent(Sim.Ev e) { if (screen == S_MATCH) handleEvent(e); }
        public void onMatchEnd(int g0, int g1) { /* the sim's own over flag drives finishOnline */ }
        public void onProblem(String text) {
            onlineNotice = text;
            // every refusal is on the record, with the reason, so a void match can always be explained
            android.util.Log.w("PowerPitch", "online: " + text + " (state " + (net == null ? -1 : net.state) + ")");
            // a void match leaves the pitch at once: there is nothing left to play for
            if (net != null && net.state == OnlineSession.VOID) { isOnlineMatch = false; ctrlTeam = 0; screen = S_ONLINE; return; }
            // a dropped connection freezes on the pause card instead of covering the pitch with a banner
            if (screen == S_MATCH) paused = true;
        }
    };

    OnlineSession session() {
        if (net == null) { net = new OnlineSession(); net.bind(netUi, meta); }
        return net;
    }

    /** Host pressed start: the session builds the match from the relay's settings and runs it. */
    void startOnlineMatch() {
        OnlineSession o = session();
        if (o.state != OnlineSession.READY) { say("لازم يدخل الخصم بالكود أولاً"); return; }
        mode = 99;
        isOnlineMatch = true; ctrlTeam = 0;
        onlineHome = meta.teamName();
        onlineAway = o.peerName.isEmpty() ? "الخصم" : o.peerName;
        onlineCrest0 = meta.crest(); onlineCrest1 = 0;
        o.hostStart();
    }

    // ---- actions: played here when this phone owns the simulation, sent when it does not ----
    boolean onlineMatch() { return isOnlineMatch && net != null; }
    boolean guestSide() { return onlineMatch() && ctrlTeam == 1; }
    boolean hostSide() { return onlineMatch() && ctrlTeam == 0; }
    /** Online both phones route their buttons through the session, so the referee can replay them. */
    private void sendAct(int code, int arg) { if (guestSide()) net.act(code, arg); else net.hostAct(code, arg); }
    private static int packAim(float charge, float aim) {
        return Math.round(Sim.clamp(charge, 0f, 1f) * 100f) | (Math.round((Sim.clamp(aim, -1f, 1f) + 1f) * 100f) << 8);
    }
    private static int packDir(float jx, float jy) {
        return Math.round((Sim.clamp(jx, -1f, 1f) + 1f) * 100f) | (Math.round((Sim.clamp(jy, -1f, 1f) + 1f) * 100f) << 8);
    }
    boolean aShoot(float charge, float aim) {
        if (onlineMatch()) { sendAct(NetCodec.ACT_SHOOT, packAim(charge, aim)); return true; }
        return sim != null && sim.userShoot(charge, aim);
    }
    boolean aLob(float charge, float aim) {
        if (onlineMatch()) { sendAct(NetCodec.ACT_LOB, packAim(charge, aim)); return true; }
        return sim != null && sim.userLob(charge, aim);
    }
    boolean aPass(float jx, float jy) {
        if (onlineMatch()) { sendAct(NetCodec.ACT_PASS, packDir(jx, jy)); return true; }
        return sim != null && sim.userPass(jx, jy);
    }
    boolean aTackle() {
        if (onlineMatch()) { sendAct(NetCodec.ACT_TACKLE, 0); return true; }
        return sim != null && sim.userTackle();
    }
    boolean aDive(int dir) {
        if (onlineMatch()) { sendAct(NetCodec.ACT_DIVE, dir); return true; }
        return sim != null && sim.keeperDive(dir);
    }
    void aSwitch() {
        if (onlineMatch()) { sendAct(NetCodec.ACT_SWITCH, 0); return; }
        if (sim != null) sim.userSwitch();
    }
    boolean aDribble() {
        if (onlineMatch()) { sendAct(NetCodec.ACT_DRIBBLE, 0); return true; }
        return sim != null && sim.userDribble();
    }
    boolean aPower(int slot) {
        if (onlineMatch()) { sendAct(NetCodec.ACT_POWER, slot); return true; }
        return sim != null && sim.usePower(0, slot);
    }
    /** Builds the match the pre-match screen is describing, with the settings as they stand now. */
    Sim buildFor(int m, int i) {
        mode = m;
        if (m == 1) { chalIdx = i; oppIdx = Meta.CHALS[i].opp; return meta.buildChallenge(i, System.nanoTime()); }
        if (m == 2) { oppIdx = meta.cupOpp(); return meta.buildMatch(oppIdx, System.nanoTime()); }
        if (m == 3) { oppIdx = meta.lgOppIdx(); return meta.buildLeagueMatch(System.nanoTime()); }
        oppIdx = i; return meta.buildMatch(i, System.nanoTime());
    }
    void launchPre() { Sim s = buildFor(preMode, preIdx); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s); }
    void restart() {
        if (isOnlineMatch) { isOnlineMatch = false; ctrlTeam = 0; screen = S_ONLINE; return; }
        Sim s = buildFor(mode, mode == 1 ? chalIdx : oppIdx); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s);
    }
    void beginMatch(Sim s) {
        sim = s; screen = S_MATCH; paused = false; acc = 0; resultPlayed = false; result = null; parts.clear(); trailN = 0;
        joyId = -1; chargeId = -1; charging = false; sim.moveX = sim.moveY = 0; shakeT = 0; bannerT = 0; matchT = 0;
        comm = ""; commT = 0; commIn = 0; halfDone = false; bannerSub = null;
        introT = 1.1f; sim.pause = Math.max(sim.pause, 1.1f);
        if (isOnlineMatch) {
            // team 1 belongs to the other phone; its AI level only shapes the team-mates around him
            introComp = "أونلاين 🌐 · " + onlineHome + " ضد " + onlineAway;
            commentary("انطلاق المباراة أونلاين 🌐");
        } else {
            introComp = mode == 1 ? "تحدّي · " + Meta.CHALS[chalIdx].name : mode == 2 ? "كأس القوى · " + Meta.CUP_ROUNDS[Math.max(0, Math.min(2, meta.cupStage()))] : mode == 3 ? "دوري النجوم · " + meta.divName() + " · الجولة " + (meta.lgRound() + 1) + " من " + Meta.LG_ROUNDS : "المسيرة · الموسم " + meta.season() + " · المرحلة " + (oppIdx + 1) + " من " + Meta.LADDER.length;
        }
        sfx.startMusic();
        String oppName = mode == 1 ? "تحدّي " + Meta.CHALS[chalIdx].name : Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        commentary("انطلاق المباراة · " + meta.teamName() + " ضد " + oppName);
    }

    boolean diveOn; float[] dvx = new float[2], dvy = new float[2], dvr = new float[2];
    // ---- instant replay ----
    static final int RF = 150, PF = 21, MAXP = 2 * Sim.MAX_SQUAD;
    float[][] recBuf = new float[RF][MAXP * PF + 6]; int recN = 0; float[][] rep; int repN = 0; float repLen = 0;
    boolean replaying(Sim s) { return rep != null && s.pause > 0 && s.pause <= repLen && !s.over; }
    float[] snapFrame(float[] a, Sim s) {
        int k = 0; for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) { a[k++] = q.x; a[k++] = q.y; a[k++] = q.vx; a[k++] = q.vy; a[k++] = q.fx; a[k++] = q.fy; a[k++] = q.runPh; a[k++] = q.kickT; a[k++] = q.hitT; a[k++] = q.diveT; a[k++] = q.diveDir; a[k++] = q.slideT; a[k++] = q.frozen; a[k++] = q.giant; a[k++] = q.boost; a[k++] = q.shield; a[k++] = q.stun; a[k++] = q.gk; a[k++] = 0; a[k++] = 0; a[k++] = 0; }
        Sim.Ball b = s.ball; int oi = -1, i = 0; for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) { if (b.owner == q) oi = i; i++; }
        a[k++] = b.x; a[k++] = b.y; a[k++] = b.z; a[k++] = oi; a[k++] = b.spin; a[k++] = 0; return a;
    }
    void recordFrame(Sim s) { if (s.pause <= 0) rep = null; if (s.pause > 0) return; snapFrame(recBuf[recN % RF], s); recN++; }
    void startReplay(Sim s) {
        int n = Math.min(recN, RF); if (n < 40) { rep = null; return; }
        rep = new float[n][]; for (int i = 0; i < n; i++) rep[i] = recBuf[(recN - n + i) % RF].clone(); repN = n; repLen = n / 45f; s.pause += repLen; recN = 0;
    }
    float[] liveSave = new float[MAXP * PF + 6]; Sim.Player liveOwner;
    void applyFrame(Sim s, float[] a, boolean write) {
        int k = 0; for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) {
            if (write) { q.x = a[k++]; q.y = a[k++]; q.vx = a[k++]; q.vy = a[k++]; q.fx = a[k++]; q.fy = a[k++]; q.runPh = a[k++]; q.kickT = a[k++]; q.hitT = a[k++]; q.diveT = a[k++]; q.diveDir = a[k++]; q.slideT = a[k++]; q.frozen = a[k++]; q.giant = a[k++]; q.boost = a[k++]; q.shield = a[k++]; q.stun = a[k++]; q.gk = a[k++]; k += 3; }
            else k += PF;
        }
        Sim.Ball b = s.ball; b.x = a[k++]; b.y = a[k++]; b.z = a[k++]; int oi = (int) a[k++]; b.spin = a[k++];
        if (write) { int i = 0; b.owner = null; for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) { if (i == oi) b.owner = q; i++; } }
    }
    void updateMatch(float dt) {
        if (sim == null) return;
        if (isOnlineMatch) { updateOnline(dt); return; }
        int cm = meta.cam(); r3.view = cm >= Meta.CAM_NAMES.length - 1 ? -1 : cm;
        if (!paused && !tutorial && !sim.over) {
            float mul = meta.speedMul();
            applyJoy(); matchT += dt * mul; acc += dt * mul; int guard = 0;
            while (acc >= 1f / 60f && guard++ < 6) {
                acc -= 1f / 60f; sim.step(1f / 60f); recordFrame(sim);
                for (Sim.Ev e : sim.events) { handleEvent(e); if (e.type == Sim.E_GOAL && !sim.over && sim.pause > 0) startReplay(sim); }
                if (sim.goalFlash > 0 && sim.lastScorer == 0 && rnd.nextFloat() < 0.06f) { int fc = new int[]{0xFFFFD54F, 0xFFFF5252, 0xFF69F0AE, 0xFF40C4FF, 0xFFE040FB}[rnd.nextInt(5)]; burst(W * (0.15f + 0.7f * rnd.nextFloat()), H * (0.12f + 0.2f * rnd.nextFloat()), 34, fc, 320, 1.0f, 1); sfx.play(Sfx.POWER); }
                spawnAmbient(1f / 60f);
            }
            if (charging) chargeT += dt;
        }
        if (introT > 0) introT -= dt;
        if (shakeT > 0) shakeT -= dt; if (bannerT > 0) bannerT -= dt;
        if (sim.over && !resultPlayed) { resultPlayed = true; finishMatch(); }
    }
    /** Online: the session owns the clock. The host steps the match, the guest just paints. */
    void updateOnline(float dt) {
        int cm = meta.cam(); r3.view = cm >= Meta.CAM_NAMES.length - 1 ? -1 : cm;
        if (net != null) net.tick(dt);
        if (introT > 0) introT -= dt;
        if (shakeT > 0) shakeT -= dt;
        if (bannerT > 0) bannerT -= dt;
        if (charging) chargeT += dt;
        if (sim != null && sim.over && !resultPlayed) { resultPlayed = true; finishOnline(); }
    }

    /** Online full time: no trophies, no ladder, no coins - it is a friendly. */
    void finishOnline() {
        Meta.Result r = new Meta.Result();
        int mine = ctrlTeam == 0 ? sim.t[0].goals : sim.t[1].goals;
        int theirs = ctrlTeam == 0 ? sim.t[1].goals : sim.t[0].goals;
        r.goalsFor = mine; r.goalsAgainst = theirs;
        r.win = mine > theirs; r.draw = mine == theirs;
        Meta.fillStats(r, sim);
        r.extra = (net != null && net.verified() ? "موثّقة بين الجهازين ✓" : "") + " · ما بتنحسب على مسيرتك، بتنحسب على نقاطك";
        result = r; screen = S_RESULT;
        sfx.play(r.win ? Sfx.WIN : Sfx.LOSE);
        // no confetti here: on a friendly the card is short and the falling pieces read as debris
        // across the top of the screen
    }

    void openWeek() {
        screen = S_WEEK;
        week = null; weekPage = 0; weekRolled = false;
        refreshWeek();
    }

    /** Fetch the week again without emptying the screen: a refresh must not look like a reset. */
    void refreshWeek() {
        weekFetchedAt = System.currentTimeMillis();
        League.fetch(League.urlFor(NetConfig.server(meta), meta.deviceId()), new League.Cb() {
            public void onWeek(League.Week w) {
                if (w.problem.isEmpty() && weekSeenStart > 0 && w.weekStart != weekSeenStart) weekRolled = true;
                if (w.problem.isEmpty() && w.weekStart > 0) weekSeenStart = w.weekStart;
                week = w;
                postInvalidate();
            }
        });
    }

    /** "3 days 5 hours" from a count of seconds, in the app's own voice. */
    static String timeLeft(long secs) {
        long d = secs / 86400, h = (secs % 86400) / 3600, m = (secs % 3600) / 60;
        if (d > 0) return arabicCount(d, "يوم", "يومين", "أيام") + " و" + arabicCount(h, "ساعة", "ساعتين", "ساعات");
        if (h > 0) return arabicCount(h, "ساعة", "ساعتين", "ساعات") + " و" + arabicCount(m, "دقيقة", "دقيقتين", "دقايق");
        return arabicCount(Math.max(1, m), "دقيقة", "دقيقتين", "دقايق");
    }

    /** Arabic counts: 1, 2, then the plural for three to ten, and the singular again above that. */
    static String arabicCount(long n, String one, String two, String many) {
        if (n == 1) return one;
        if (n == 2) return two;
        if (n >= 3 && n <= 10) return n + " " + many;
        return n + " " + one;
    }

    void drawWeek() {
        bg();
        header("الدوري الأسبوعي", new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_ONLINE; } }); } });
        float S2 = S(), M = S2 * 0.06f, w = W - 2 * M, y = S2 * 0.185f;

        if (week != null && !week.problem.isEmpty()) {
            card(M, y, w, S2 * 0.30f, CARD);
            line(week.problem, W / 2, y + S2 * 0.115f, w * 0.88f, S2 * 0.030f, CANDY, Paint.Align.CENTER);
            line("إذا كان الخادم نايم، أول محاولة بتصحّيه وبتاخد 20–40 ثانية", W / 2, y + S2 * 0.175f, w * 0.88f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            button("جرّب مرة تانية", W / 2 - w * 0.30f, y + S2 * 0.215f, w * 0.60f, S2 * 0.075f, ACCENT, new Runnable() {
                public void run() { click(new Runnable() { public void run() { openWeek(); } }); }
            });
            return;
        }
        if (week == null) {
            card(M, y, w, S2 * 0.22f, CARD);
            line("عم نجيب جدول الأسبوع...", W / 2, y + S2 * 0.100f, w * 0.8f, S2 * 0.034f, MUTED, Paint.Align.CENTER);
            line("إذا الخادم نايم بياخد 20–40 ثانية ليصحى", W / 2, y + S2 * 0.160f, w * 0.8f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            return;
        }

        int myTier = week.me != null ? Math.max(0, Math.min(League.TIER_NAMES.length - 1, week.me.tier)) : 0;
        if (weekRolled) {
            // the week turned while this screen was open: say it, never let the table change silently
            float ny = y;
            card(M, ny, w, S2 * 0.062f, 0xFFE8F5E9);
            line("انتهى الأسبوع وبدأ أسبوع جديد — الجدول بلّش من الصفر", W / 2, ny + S2 * 0.042f, w * 0.94f, S2 * 0.026f, 0xFF2E7D32, Paint.Align.CENTER);
            y += S2 * 0.072f;
        }
        card(M, y, w, S2 * 0.105f, CARD);
        line("مستواك: " + League.TIER_NAMES[myTier], W / 2 + S2 * 0.10f, y + S2 * 0.058f, w * 0.44f, S2 * 0.032f, TEAL, Paint.Align.CENTER);
        line("باقي " + timeLeft(week.endsInSeconds), W / 2 - S2 * 0.16f, y + S2 * 0.058f, w * 0.44f, S2 * 0.030f, MUTED, Paint.Align.CENTER);

        java.util.List<League.Row> mine = new java.util.ArrayList<League.Row>();
        for (League.Row r : week.players) if (r.tier == myTier) mine.add(r);
        if (mine.isEmpty()) {
            card(M, y + S2 * 0.125f, w, S2 * 0.20f, CARD);
            line("جدول مستواك فاضي لسا", W / 2, y + S2 * 0.200f, w * 0.86f, S2 * 0.032f, TEXT, Paint.Align.CENTER);
            line("العب مباراة أونلاين وبتنحسب هالأسبوع", W / 2, y + S2 * 0.260f, w * 0.86f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            return;
        }

        final int per = 8;
        int pages = Math.max(1, (mine.size() + per - 1) / per);
        if (weekPage >= pages) weekPage = pages - 1;
        int from = weekPage * per, to = Math.min(mine.size(), from + per);
        float rh = S2 * 0.050f, chh = rh * (to - from) + S2 * 0.026f, ty = y + S2 * 0.125f;
        card(M, ty, w, chh, CARD);
        for (int i = from; i < to; i++) {
            League.Row r = mine.get(i);
            float ry = ty + S2 * 0.013f + (i - from) * rh;
            boolean up = myTier < League.TIER_NAMES.length - 1 && r.rank <= 10;
            boolean down = myTier > 0 && r.rank > mine.size() - 10;
            if (up) { p.setColor(0x2234C759); c.drawRect(M + S2 * 0.012f, ry, M + w - S2 * 0.012f, ry + rh, p); }
            else if (down) { p.setColor(0x22E91E63); c.drawRect(M + S2 * 0.012f, ry, M + w - S2 * 0.012f, ry + rh, p); }
            num(String.valueOf(r.rank), M + w - S2 * 0.030f, ry + rh * 0.72f, rh * 0.50f, r.rank <= 3 ? GOLD : MUTED, Paint.Align.RIGHT);
            head("\u200F" + (r.name.isEmpty() ? "لاعب" : r.name), W / 2 + S2 * 0.02f, ry + rh * 0.70f, w * 0.40f, rh * 0.42f, TEXT, Paint.Align.CENTER);
            num(String.valueOf(r.points), M + S2 * 0.030f, ry + rh * 0.72f, rh * 0.50f, TEAL, Paint.Align.LEFT);
            if (up) line("↑", M + S2 * 0.098f, ry + rh * 0.70f, S2 * 0.05f, rh * 0.42f, 0xFF2E7D32, Paint.Align.LEFT);
            else if (down) line("↓", M + S2 * 0.098f, ry + rh * 0.70f, S2 * 0.05f, rh * 0.42f, CANDY, Paint.Align.LEFT);
        }

        float by = ty + chh + S2 * 0.018f;
        card(M, by, w, S2 * 0.085f, 0xFFFFF1CE);
        String mineText = week.me == null
                ? "ما لسا محسوب بهالأسبوع — العب مباراة أونلاين"
                : "مركزك " + week.me.rank + " · " + week.me.points + " نقطة"
                  + (week.meInPromotion ? " · منطقة الترقية ↑" : week.meInRelegation ? " · منطقة التنزيل ↓" : "");
        line(mineText, W / 2, by + S2 * 0.055f, w * 0.92f, S2 * 0.027f, INK, Paint.Align.CENTER);

        if (pages > 1) {
            float pw = w * 0.20f, ph = S2 * 0.070f, py = by + S2 * 0.100f;
            if (weekPage < pages - 1) button("التالي", M + w - pw, py, pw, ph, CARD2, new Runnable() {
                public void run() { click(new Runnable() { public void run() { if (weekPage < pages - 1) weekPage++; } }); }
            });
            if (weekPage > 0) button("السابق", M, py, pw, ph, CARD2, new Runnable() {
                public void run() { click(new Runnable() { public void run() { if (weekPage > 0) weekPage--; } }); }
            });
            float pillW = pw * 0.85f, pillH = ph * 0.78f;
            sticker(W / 2 - pillW / 2, py + (ph - pillH) / 2, pillW, pillH, PAPER, pillH * 0.5f);
            line((weekPage + 1) + " / " + pages, W / 2, py + ph * 0.64f, pillW * 0.9f, S2 * 0.028f, INK, Paint.Align.CENTER);
        }
    }

    void openBoard() {
        boardAsked = true;
        screen = S_BOARD;
        boardRows = null; boardMe = null; boardProblem = ""; boardPage = 0;
        Board.fetch(Board.urlFor(NetConfig.server(meta), meta.deviceId()), new Board.Cb() {
            public void onBoard(java.util.List<Board.Row> rows, Board.Row me, String problem) {
                boardRows = rows; boardMe = me; boardProblem = problem == null ? "" : problem;
                postInvalidate();
            }
        });
    }

    void drawBoard() {
        bg();
        header("لوحة الصدارة", new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_ONLINE; } }); } });
        float S2 = S(), M = S2 * 0.06f, w = W - 2 * M, y = S2 * 0.185f;

        if (!boardProblem.isEmpty()) {
            card(M, y, w, S2 * 0.30f, CARD);
            line(boardProblem, W / 2, y + S2 * 0.115f, w * 0.88f, S2 * 0.030f, CANDY, Paint.Align.CENTER);
            line("إذا كان الخادم نايم، أول محاولة بتصحّيه وبتاخد 20–40 ثانية", W / 2, y + S2 * 0.175f, w * 0.88f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            button("جرّب مرة تانية", W / 2 - w * 0.30f, y + S2 * 0.215f, w * 0.60f, S2 * 0.075f, ACCENT, new Runnable() {
                public void run() { click(new Runnable() { public void run() { openBoard(); } }); }
            });
            return;
        }
        if (boardRows == null) {
            card(M, y, w, S2 * 0.22f, CARD);
            line("عم نجيب النتائج...", W / 2, y + S2 * 0.100f, w * 0.8f, S2 * 0.034f, MUTED, Paint.Align.CENTER);
            line("إذا الخادم نايم بياخد 20–40 ثانية ليصحى", W / 2, y + S2 * 0.160f, w * 0.8f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            return;
        }
        if (boardRows.isEmpty()) {
            card(M, y, w, S2 * 0.26f, CARD);
            line("ما في نقاط بعد", W / 2, y + S2 * 0.110f, w * 0.86f, S2 * 0.036f, TEXT, Paint.Align.CENTER);
            line("العب أول مباراة أونلاين وبتنحسب هون", W / 2, y + S2 * 0.180f, w * 0.86f, S2 * 0.028f, MUTED, Paint.Align.CENTER);
            return;
        }

        final int per = 8;
        int pages = Math.max(1, (boardRows.size() + per - 1) / per);
        if (boardPage >= pages) boardPage = pages - 1;
        int from = boardPage * per, to = Math.min(boardRows.size(), from + per);
        float rh = S2 * 0.056f, chh = rh * (to - from) + S2 * 0.030f;
        card(M, y, w, chh, CARD);
        for (int i = from; i < to; i++) {
            Board.Row r = boardRows.get(i);
            float ry = y + S2 * 0.015f + (i - from) * rh;
            if (r.rank <= 3) { p.setColor(0x22FFC107); c.drawRect(M + S2 * 0.012f, ry, M + w - S2 * 0.012f, ry + rh, p); }
            num(String.valueOf(r.rank), M + w - S2 * 0.030f, ry + rh * 0.72f, rh * 0.52f, r.rank <= 3 ? GOLD : MUTED, Paint.Align.RIGHT);
            head("\u200F" + (r.name.isEmpty() ? "لاعب" : r.name), W / 2 + S2 * 0.02f, ry + rh * 0.70f, w * 0.46f, rh * 0.44f, TEXT, Paint.Align.CENTER);
            num(String.valueOf(r.points), M + S2 * 0.030f, ry + rh * 0.72f, rh * 0.52f, TEAL, Paint.Align.LEFT);
        }

        float by = y + chh + S2 * 0.020f;
        card(M, by, w, S2 * 0.085f, 0xFFFFF1CE);
        String mine = boardMe == null
                ? "مركزك: ما لسا محسوب — العب مباراة أونلاين"
                : "مركزك " + boardMe.rank + " · " + boardMe.points + " نقطة · " + boardMe.wins + " فوز";
        line(mine, W / 2, by + S2 * 0.055f, w * 0.90f, S2 * 0.028f, INK, Paint.Align.CENTER);

        if (pages > 1) {
            float pw = w * 0.20f, ph = S2 * 0.070f, py = by + S2 * 0.100f;
            if (boardPage < pages - 1) button("التالي", M + w - pw, py, pw, ph, CARD2, new Runnable() {
                public void run() { click(new Runnable() { public void run() { if (boardPage < pages - 1) boardPage++; } }); }
            });
            if (boardPage > 0) button("السابق", M, py, pw, ph, CARD2, new Runnable() {
                public void run() { click(new Runnable() { public void run() { if (boardPage > 0) boardPage--; } }); }
            });
            float pillW = pw * 0.85f, pillH = ph * 0.78f;
            sticker(W / 2 - pillW / 2, py + (ph - pillH) / 2, pillW, pillH, PAPER, pillH * 0.5f);
            line((boardPage + 1) + " / " + pages, W / 2, py + ph * 0.64f, pillW * 0.9f, S2 * 0.028f, INK, Paint.Align.CENTER);
        }
    }

    /** Two buttons on an online result: back to the online screen, or out. */
    void drawResultButtons(Meta.Result r, float cx, float cw, float cy, float ch, float g) {
        float S2 = S();
        float bh = S2 * 0.090f, bw = (cw - 2 * g - 2 * (S2 * 0.035f)) / 2f, by = cy + S2 * 0.470f;
        float bx = cx + S2 * 0.035f;
        boolean asked = net != null && net.rematchMine;
        boolean peerAsked = net != null && net.rematchPeer;
        button(asked ? (peerAsked ? "مباراة تانية — جاهزة" : "بانتظار الخصم...") : (peerAsked ? "مباراة تانية ✓" : "مباراة تانية"),
                bx, by, bw, bh, peerAsked ? TEAL : ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() {
                    if (net != null) net.askRematch();
                } }); } });
        button("القائمة", bx + bw + g, by, bw, bh, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { isOnlineMatch = false; ctrlTeam = 0; screen = S_MENU; } }); } });
    }

    void handleEvent(Sim.Ev e) {
        Sim s = sim; float bx = sX(s.ball.x, s.ball.z + 1f, s.ball.y), by = sY(s.ball.x, s.ball.z + 1f, s.ball.y);
        switch (e.type) {
            case Sim.E_GOAL: sfx.play(Sfx.GOAL); sfx.play(Sfx.CHEER); sfx.setCrowdLevel(0.85f); buzz(e.team == 0 ? 220 : 90); confetti(e.team == 0 ? 0xFFFFD54F : 0xFFE57373); shake(0.6f, 16);
                bannerText = e.who != null ? e.who.name + "  " + e.who.num : (e.team == 0 ? "هدف!" : "هدف للخصم");
                bannerSub = s.t[0].goals + " - " + s.t[1].goals;
                bannerCol = e.team == 0 ? 0xFFFFD54F : 0xFFFF8A80; bannerT = 2.2f; bigBanner = true;
                commentary(e.team == 0 ? "هدف! " + (e.who != null ? e.who.name + " يهز الشباك" : "هدف رائع") + "  (" + s.t[0].goals + "-" + s.t[1].goals + ")" : "الخصم يسجّل" + (e.who != null ? " عبر " + e.who.name : ""));
                break;
            case Sim.E_SHOT: sfx.play(Sfx.KICK); burst(bx, by, 10, 0xFFFFF59D, 160, 0.4f, 1); shake(0.1f, 4 + 6 * s.lastShotCharge);
                if (e.team == 0) commentary(s.lastShotCharge > 0.8f ? "تسديدة صاروخية!" : "تسديدة!");
                break;
            case Sim.E_PASS: sfx.play(Sfx.PASS); burst(bx, by, 5, 0xFFFFFFFF, 90, 0.3f, 1); break;
            case Sim.E_DRIBBLE: sfx.play(Sfx.PASS); burst(bx, by, 10, 0xFFFFE0B2, 130, 0.35f, 1); if (e.team == 0) commentary("مراوغة!"); break;
            case Sim.E_TACKLE: sfx.play(Sfx.TACKLE); burst(bx, by, 14, 0xFFD7CCC8, 140, 0.5f, 0); shake(0.15f, 7);
                if (e.team == 1 && rnd.nextFloat() < 0.5f) commentary("افتكاك قوي من الخصم"); break;
            case Sim.E_SAVE: { Sim.Player gk = s.t[e.team].p[Sim.GK]; sfx.play(Sfx.SAVE); sfx.play(Sfx.OOH); burst(bx, by, 12, 0xFF80D8FF, 150, 0.5f, 1); shake(0.12f, 6); commentary(Sim.saveCommentary(e.team, gk == null ? "" : gk.name)); break; }
            case Sim.E_POWER: sfx.play(Sfx.POWER); bannerText = Meta.POWER_NAMES[e.arg] + (e.team == 0 ? "!" : " (الخصم)"); bannerCol = e.team == 0 ? 0xFF80D8FF : 0xFFFFAB91; bannerT = 1.2f; bigBanner = false; shake(0.2f, 6);
                if (e.arg == Sim.P_FREEZE) for (Sim.Player q : s.t[1 - e.team].p) if (q.frozen > 0) burst(sX(q.x, 2f, q.y), sY(q.x, 2f, q.y), 16, 0xFFB3E5FC, 180, 0.7f, 1);
                break;
            case Sim.E_HIT: sfx.play(Sfx.HIT); burst(bx, by, 24, 0xFFFF9800, 260, 0.7f, 1); shake(0.3f, 12); break;
            case Sim.E_WHISTLE: sfx.play(Sfx.WHISTLE); break;
            case Sim.E_RESTART: {
                String nm = e.arg == Sim.R_CORNER ? "ركلة ركنية" : e.arg == Sim.R_THROW ? "رمية تماس" : e.arg == Sim.R_GOAL_KICK ? "ركلة مرمى" : "ركلة حرة";
                bannerText = nm + (e.team == 0 ? " لك" : " للخصم"); bannerCol = 0xFFFFFFFF; bannerT = 1.3f; bigBanner = false;
                sfx.play(Sfx.WHISTLE); break; }
            case Sim.E_FOUL: sfx.play(Sfx.WHISTLE); burst(bx, by, 8, 0xFFFFF59D, 120, 0.4f, 1); commentary(e.team == 1 ? "خطأ لصالحك" : "خطأ عليك"); break;
            case Sim.E_HALF: sfx.play(Sfx.WHISTLE); sfx.setCrowdLevel(0.5f); bannerText = "نهاية الشوط الأول · تبديل الجهات"; bannerSub = s.t[0].goals + " - " + s.t[1].goals; bannerCol = 0xFFFFFFFF; bannerT = 1.6f; bigBanner = false;
                commentary("نهاية الشوط الأول · " + s.t[0].goals + " - " + s.t[1].goals); break;
        }
    }
    void shake(float t, float amp) { if (t * amp > shakeT * shakeAmp) { shakeT = t; shakeAmp = amp; } }
    void burst(float x, float y, int n, int col, float spd, float life, int kind) { for (int i = 0; i < n; i++) { Part q = new Part(); q.x = x; q.y = y; double a = rnd.nextDouble() * Math.PI * 2, sp = spd * (0.3 + rnd.nextDouble() * 0.7); q.vx = (float) (Math.cos(a) * sp); q.vy = (float) (Math.sin(a) * sp) - spd * 0.2f; q.life = q.max = life * (0.6f + rnd.nextFloat() * 0.6f); q.c = col; q.size = H * (0.006f + rnd.nextFloat() * 0.008f); q.kind = kind; parts.add(q); } }
    void confetti(int base) { for (int i = 0; i < 90; i++) { Part q = new Part(); q.x = W / 2 + (rnd.nextFloat() - 0.5f) * W * 0.5f; q.y = S() * 0.1f; q.vx = (rnd.nextFloat() - 0.5f) * 500; q.vy = rnd.nextFloat() * 200 - 50; q.life = q.max = 2f + rnd.nextFloat(); q.c = rnd.nextBoolean() ? base : (0xFF000000 | rnd.nextInt(0xFFFFFF)); q.size = S() * 0.011f; q.kind = 2; parts.add(q); } }
    void spawnAmbient(float dt) {
        Sim s = sim; if (s.pause > 0) return;
        for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) {
            float sp = (float) Math.hypot(q.vx, q.vy);
            if (sp > 9 && rnd.nextFloat() < 0.25f) { Part d = new Part(); d.x = sX(q.x, 0.3f, q.y); d.y = sY(q.x, 0.3f, q.y); d.vx = (rnd.nextFloat() - 0.5f) * 30 - q.vx * 2; d.vy = -rnd.nextFloat() * 30; d.life = d.max = 0.45f; d.c = s.arena.id % 4 == 1 ? 0xFFFFFFFF : (s.arena.id % 4 == 2 ? 0xFFE0C080 : 0xFFC8E6C9); d.size = S() * 0.008f; d.kind = 0; parts.add(d); }
            if (q.boost > 0 && rnd.nextFloat() < 0.5f) { Part d = new Part(); d.x = sX(q.x, 1f, q.y); d.y = sY(q.x, 1f, q.y); d.vx = -q.vx * 6; d.vy = (rnd.nextFloat() - 0.5f) * 40; d.life = d.max = 0.3f; d.c = 0xFFFFEB3B; d.size = S() * 0.007f; d.kind = 1; parts.add(d); }
            if (q.frozen > 0 && q.frozen < 1e8f && rnd.nextFloat() < 0.15f) { Part d = new Part(); d.x = sX(q.x, 2f, q.y) + (rnd.nextFloat() - 0.5f) * 30; d.y = sY(q.x, 2f, q.y); d.vx = 0; d.vy = -20; d.life = d.max = 0.6f; d.c = 0xFFE1F5FE; d.size = S() * 0.005f; d.kind = 1; parts.add(d); }
        }
        for (Sim.Rocket r : s.rockets) { Part d = new Part(); d.x = sX(r.x, 1.4f, r.y); d.y = sY(r.x, 1.4f, r.y); d.vx = (rnd.nextFloat() - 0.5f) * 60; d.vy = (rnd.nextFloat() - 0.5f) * 60; d.life = d.max = 0.35f; d.c = rnd.nextBoolean() ? 0xFFFF9800 : 0xFFFFEB3B; d.size = S() * 0.012f; d.kind = 1; parts.add(d); }
        if (Math.hypot(s.ball.vx, s.ball.vy) > 22 && s.ball.owner == null) { trail[trailN % 12][0] = s.ball.x; trail[trailN % 12][1] = 0.62f + Math.max(0, s.ball.z); trail[trailN % 12][2] = s.ball.y; trail[trailN % 12][3] = 0.25f; trailN++; }
    }
    void finishMatch() {
        if (isOnlineMatch) { finishOnline(); return; }
        result = mode == 1 ? meta.finishChallenge(chalIdx, sim) : mode == 2 ? meta.finishCup(sim) : mode == 3 ? meta.finishLeague(sim) : meta.finishMatch(oppIdx, sim); sfx.play(result.win ? Sfx.WIN : Sfx.LOSE); screen = S_RESULT;
        if (result.win) confetti(0xFFFFD54F);
        if (mode == 3 && result.extra == null) { int rr = meta.lgRound(); result.extra = "المركز " + meta.lgPos() + " في الدوري بعد " + Meta.rounds(rr); }
        meta.bumpAd(); if (meta.adDue()) { adT = 2.2f; screen = S_AD; }
    }

    // ---- 3D projection helpers ----
    float sX(float wx, float hgt, float wz) { r3.proj(wx, hgt, wz, PJ); return PJ[0]; }
    float sY(float wx, float hgt, float wz) { r3.proj(wx, hgt, wz, PJ); return PJ[1]; }

    void drawMatch() {
        Sim s = sim; if (s == null) return;
        drawWorld(s);
        boolean rp = replaying(s);
        if (!rp) drawWorldOverlay(s);
        p.setShader(new RadialGradient(W / 2, S() * 0.58f, W * 0.62f, 0x00000000, 0x30000000, Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawRect(0, 0, W, H, p); p.setShader(null);
        drawHud(s);
        if (s.golden && !s.over) text("هدف ذهبي!", W / 2, S() * 0.245f, S() * 0.055f, 0xFFFFD54F, Paint.Align.CENTER);
        if (rp) { p.setColor(0xFF000000); c.drawRect(0, 0, W, S() * 0.13f, p); c.drawRect(0, S() * 0.91f, W, H, p);
            if (((int) (anim * 2)) % 2 == 0) { p.setColor(0xFFE53935); c.drawCircle(W * 0.42f, S() * 0.068f, S() * 0.018f, p); }
            text("إعادة الهدف", W * 0.5f, S() * 0.085f, S() * 0.05f, 0xFFFFFFFF, Paint.Align.CENTER); text("المس للتخطي", W * 0.5f, S() * 0.965f, S() * 0.032f, CHALK_D, Paint.Align.CENTER); }
        // the banner owns the middle of the screen while it is up: no stacked text on top of it
        else if (s.pause > 0 && s.goalFlash <= 0 && introT <= 0 && bannerT <= 0) { String t = s.pause > 0.6f ? "جاهز!" : "انطلق!"; text(t, W / 2, S() * 0.56f, S() * 0.12f, CHALK_D, Paint.Align.CENTER); }
        if (!rp) { drawCommentary(s); drawBanner(s); drawControls(s); }
        if (introT > 0 && !rp) drawIntro(s);
        if (paused) drawPause();
    }
    void drawWorld(Sim s) {
        boolean rp = replaying(s);
        if (rp) { snapFrame(liveSave, s); liveOwner = s.ball.owner; int fi = Math.min(repN - 1, Math.max(0, (int) ((repLen - s.pause) * 45f))); applyFrame(s, rep[fi], true); }
        drawWorld0(s);
        if (rp) { applyFrame(s, liveSave, true); s.ball.owner = liveOwner; }
    }
    void drawWorld0(Sim s) {
        r3.setViewport((int) W, (int) H);
        float zoomT = 1.10f;
        if (s.goalFlash > 0) zoomT = 1.10f + 0.10f * Math.min(1f, (2f - s.goalFlash) * 3f);
        if (charging && hasBall(s)) zoomT = Math.max(zoomT, 1.10f + 0.13f * Math.min(1f, chargeT / 0.45f));
        float shx = 0, shy = 0;
        if (shakeT > 0) { shx = (rnd.nextFloat() - 0.5f) * shakeAmp * Math.min(1f, shakeT * 4); shy = (rnd.nextFloat() - 0.5f) * shakeAmp * Math.min(1f, shakeT * 4); }
        r3.updateCamera(s, 1f / 60f, zoomT, shx, shy);
        drawSky(s);
        r3.scene(c, p, path, s.arena.id, anim, s.goalFlash > 0 ? 1f : 0f);
        r3.goalFront();
        List<Object> ents = new ArrayList<Object>(); for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) if (!(q.frozen > 1e8f && q.isKeeper())) ents.add(q); ents.add(s.ball); for (Sim.Rocket r : s.rockets) ents.add(r);
        java.util.Collections.sort(ents, new java.util.Comparator<Object>() { public int compare(Object x, Object y) { return -Float.compare(r3.depth(ex(x), ez(x)), r3.depth(ex(y), ez(y))); } });
        for (Object o : ents) {
            if (o instanceof Sim.Player) {
                Sim.Player q = (Sim.Player) o; int ti = q.team;
                int kit = ti == 0 ? Meta.KIT_COLOR[meta.kit()] : meta.oppKit(oppIdx);
                int shorts = ti == 0 ? 0xFFFAFAFA : dark(kit, 0.45f); int sock = ti == 0 ? dark(kit, 0.8f) : 0xFFFFFFFF;
                if (q.isKeeper()) { kit = ti == 0 ? 0xFFFFC400 : 0xFF69F0AE; shorts = 0xFF263238; sock = 0xFF263238; }
                int seed = q.num * 5 + q.team * 3;
                boolean cel = s.pause > 0 && s.goalFlash > 0 && s.lastScorer == q.team;
                int sk = skin(seed); if (ti == 0 && meta.pskin() > 0) sk = skin(meta.pskin() - 1); r3.hairStyle = ti == 0 ? meta.phair() : 0;
                r3.player(c, p, path, q, kit, shorts, sock, sk, hair(seed), anim, cel);
            } else if (o instanceof Sim.Ball) r3.ball(c, p, path, s.ball, meta.ball());
            else r3.rocket(c, p, path, (Sim.Rocket) o);
        }
    }
    /** 2D overlays positioned by projecting world coordinates (markers, numbers, board texts, particles). */
    float ex(Object o) { if (o instanceof Sim.Player) return ((Sim.Player) o).x; if (o instanceof Sim.Ball) { Sim.Ball b = (Sim.Ball) o; return b.owner != null ? b.owner.x + b.owner.fx : b.x; } return ((Sim.Rocket) o).x; }
    float ez(Object o) { if (o instanceof Sim.Player) return ((Sim.Player) o).y; if (o instanceof Sim.Ball) { Sim.Ball b = (Sim.Ball) o; return b.owner != null ? b.owner.y + b.owner.fy + 0.1f : b.y; } return ((Sim.Rocket) o).y; }
    void drawWorldOverlay(Sim s) {
        for (int ti = 0; ti < 2; ti++) for (Sim.Player q : s.t[ti].p) {
            if (q.frozen > 1e8f && q.isKeeper()) continue;
            float h = (q.giant > 0 ? 2.85f : 2.05f) / 2.05f;
            if (q.giant > 0 && r3.proj(q.x, 1.9f * h, q.y, PJ)) { float rr = r3.worldToPx(2.0f, PJ[2]); p.setShader(new RadialGradient(PJ[0], PJ[1], rr, 0x66FFD54F, 0x00FFD54F, Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(PJ[0], PJ[1], rr, p); p.setShader(null); }
            if (q.shield > 0 && r3.proj(q.x, 1.5f * h, q.y, PJ)) { float rr = r3.worldToPx(1.4f, PJ[2]); p.setShader(new RadialGradient(PJ[0], PJ[1], rr, 0x0066CCFF, 0x8866CCFF, Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(PJ[0], PJ[1], rr, p); p.setShader(null); }
            if (q.stun > 0 && q.frozen <= 0 && r3.proj(q.x, 2.45f * h, q.y, PJ)) { float u = r3.worldToPx(0.30f, PJ[2]); for (int i = 0; i < 3; i++) { float a = anim * 8 + i * 2.09f; p.setColor(0xFFFFEB3B); c.drawCircle(PJ[0] + (float) Math.cos(a) * u * 1.6f, PJ[1] + (float) Math.sin(a) * u * 0.5f, u * 0.32f, p); } }
        }
        for (int i = 0; i < 12; i++) { float[] tr = trail[i]; if (tr[3] > 0 && r3.proj(tr[0], tr[1], tr[2], PJ)) { p.setColor(0x66FFFFFF); c.drawCircle(PJ[0], PJ[1], r3.worldToPx(0.35f, PJ[2]) * (tr[3] / 0.25f), p); tr[3] -= 0.016f; } }
        diveOn = false;
        if (s.active != null && s.active.isKeeper() && s.keeperMode == 2 && !s.over && s.pause <= 0 && s.ball.owner != s.active) {
            Sim.Player k = s.active; boolean ok = true;
            for (int i = 0; i < 2; i++) { float dy = i == 0 ? -Sim.DIVE_OFF : Sim.DIVE_OFF; if (!r3.proj(k.x + 1.5f, 1.4f, k.y + dy, PJ)) { ok = false; break; }
                // cap the size: with the keeper right at the lens the projected radius explodes and the target covers the screen
                dvr[i] = Math.max(S() * 0.05f, Math.min(S() * 0.150f, r3.worldToPx(1.8f, PJ[2])));
                // keep the whole dive target and its label on screen when the keeper sits near an edge
                float pad = dvr[i] * 1.18f;
                dvx[i] = Sim.clamp(PJ[0], pad, W - pad); dvy[i] = Sim.clamp(PJ[1], pad, H - pad); }
            if (ok) { diveOn = true; float pu = 1f + 0.08f * (float) Math.sin(anim * 9);
                for (int i = 0; i < 2; i++) { p.setColor(0x66FFEB3B); c.drawCircle(dvx[i], dvy[i], dvr[i] * pu, p); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5f); p.setColor(0xFFFFEB3B); c.drawCircle(dvx[i], dvy[i], dvr[i] * pu, p); p.setStyle(Paint.Style.FILL);
                    text("غطسة", dvx[i], dvy[i] + dvr[i] * 0.18f, dvr[i] * 0.42f, 0xFFFFFFFF, Paint.Align.CENTER); } }
        }
        if (s.active != null && !s.over) {
            groundRing(s.active.x, s.active.y, 0.95f, 0xFFFFEB3B, 4f);
            float h = s.active.giant > 0 ? 2.85f : 2.05f;
            if (r3.proj(s.active.x, h + 0.30f + (float) Math.sin(anim * 8) * 0.10f, s.active.y, PJ)) {
                float sz = Math.max(S() * 0.012f, r3.worldToPx(0.28f, PJ[2]));
                path.reset(); path.moveTo(PJ[0], PJ[1] + sz); path.lineTo(PJ[0] - sz, PJ[1] - sz * 0.6f); path.lineTo(PJ[0] + sz, PJ[1] - sz * 0.6f); path.close();
                p.setColor(0xFFFFEB3B); c.drawPath(path, p);
                nameTag(s.active, PJ[0], PJ[1] - sz * 1.1f);
            }
        }
        if (s.ball.owner != null && s.ball.owner != s.active && s.ball.owner.team == 1 && !s.over && r3.proj(s.ball.owner.x, 2.05f + 0.30f, s.ball.owner.y, PJ)) nameTag(s.ball.owner, PJ[0], PJ[1]);
        if (s.t[0].magnet > 0 && s.active != null) { for (int k = 0; k < 3; k++) { float rr = 2f + ((anim * 6 + k * 2f) % 6f); int a2 = (int) (120 * (1f - (rr - 2f) / 6f)); if (a2 > 0) groundRing(s.active.x, s.active.y, rr, (a2 << 24) | 0xCE93D8, 3f); } }
        drawAimAndPass(s);
        for (Part q : parts) { float a = Math.max(0, q.life / q.max); p.setColor((((int) (255 * a)) << 24) | (q.c & 0xFFFFFF)); if (q.kind == 2) c.drawRect(q.x, q.y, q.x + q.size, q.y + q.size * 0.6f, p); else c.drawCircle(q.x, q.y, q.size * (q.kind == 1 ? a : 1f), p); }
    }
    /** Number and name above a player, sized for a phone screen. */
    void nameTag(Sim.Player q, float x, float y) {
        String label = q.num + "  " + q.name;
        float fs = Math.max(20f, S() * 0.030f);
        tp.setTextSize(fs); tp.setFakeBoldText(true); float tw = tp.measureText(label); tp.setFakeBoldText(false);
        float pad = fs * 0.40f, bh = fs * 1.40f, bw = tw + pad * 2;
        float tx = Math.max(bw / 2 + 6, Math.min(W - bw / 2 - 6, x));
        rf.set(tx - bw / 2, y - bh - fs * 0.55f, tx + bw / 2, y - fs * 0.55f);
        sticker(rf.left, rf.top, rf.width(), rf.height(), q.team == 0 ? PAPER : 0xFFF6E7C8, bh * 0.5f);
        p.setColor(q.team == 0 ? CANDY : TEAL);
        c.drawRect(rf.left + bh * 0.5f, rf.bottom - Math.max(2f, fs * 0.11f), rf.right - bh * 0.5f, rf.bottom, p);
        head(label, tx, y - fs * 0.80f, bw - bh, fs, INK, Paint.Align.CENTER);
    }

    void groundRing(float wx, float wz, float rad, int col, float strokeW) {
        path.reset(); boolean first = true;
        for (int i = 0; i <= 24; i++) { float a = (float) (i * Math.PI * 2 / 24); if (!r3.proj(wx + (float) Math.cos(a) * rad, 0.1f, wz + (float) Math.sin(a) * rad, PJ)) continue;
            if (first) { path.moveTo(PJ[0], PJ[1]); first = false; } else path.lineTo(PJ[0], PJ[1]); }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(strokeW); p.setColor(col); c.drawPath(path, p); p.setStyle(Paint.Style.FILL);
    }

    void drawIntro(Sim s) {
        // an online match has no kickoff card: the lobby already showed the two squads, and the
        // pitch belongs to the player from the first frame
        if (isOnlineMatch) return;
        float a = Math.min(1f, Math.min(introT * 2.6f, (1.1f - introT) * 4.5f));
        if (a <= 0.01f) return;
        p.setShader(null); p.setColor(((int) (90 * a) << 24)); c.drawRect(0, 0, W, H, p);
        float cw = Math.min(W * 0.60f, S() * 1.40f), ch = S() * 0.36f, cx = (W - cw) / 2f, cy = (H - ch) / 2f;
        sticker(cx, cy, cw, ch, PAPER, S() * 0.038f);
        head(introComp, W / 2, cy + ch * 0.26f, cw * 0.84f, S() * 0.032f, MUTED, Paint.Align.CENTER);
        String oppName = mode == 1 ? Meta.CHALS[chalIdx].name : Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        crest(cx + cw * 0.80f, cy + ch * 0.52f, S() * 0.048f, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(cx + cw * 0.20f, cy + ch * 0.52f, S() * 0.048f, oppIdx % 6, Meta.LADDER[oppIdx].color);
        head(meta.teamName(), cx + cw * 0.80f, cy + ch * 0.76f, cw * 0.34f, S() * 0.028f, INK, Paint.Align.CENTER);
        head(oppName, cx + cw * 0.20f, cy + ch * 0.76f, cw * 0.34f, S() * 0.028f, INK, Paint.Align.CENTER);
        disc(W / 2, cy + ch * 0.52f, S() * 0.050f, GOLD);
        num("VS", W / 2, cy + ch * 0.52f + S() * 0.018f, S() * 0.044f, INK, Paint.Align.CENTER);
        line(Sim.Arena.of(s.arena.id).name + " · " + Meta.STYLE_NAMES[Meta.LADDER[oppIdx].style] + " · " + s.t[0].p.length + " ضد " + s.t[1].p.length, W / 2, cy + ch * 0.93f, cw * 0.8f, S() * 0.022f, MUTED, Paint.Align.CENTER);
    }

    void drawCommentary(Sim s) {
        if (paused || s.pause > 0 || commT <= 0 || comm.length() == 0) return;
        commT -= 1f / 60f;
        float a = Math.min(1f, Math.min(commT * 2f, (3.6f - commT) * 4f));
        float clearOfButtons = 2f * (smX() - smR() * 1.30f - W * 0.5f);
        float bw = Math.min(Math.min(W * 0.52f, S() * 1.16f), clearOfButtons), bh = S() * 0.082f, bx = (W - bw) / 2f, by = H - S() * 0.132f;
        sticker(bx, by, bw, bh, PAPER, bh * 0.46f);
        disc(bx + bw - bh * 0.44f, by + bh * 0.5f, bh * 0.28f, CANDY);
        head("مباشر", bx + bw - bh * 0.44f, by + bh * 0.63f, bh * 0.46f, bh * 0.22f, 0xFFFFF6E3, Paint.Align.CENTER);
        head(comm, bx + bw - bh * 0.88f, by + bh * 0.64f, bw - bh * 1.7f, bh * 0.36f, INK, Paint.Align.RIGHT);
    }
    void drawBanner(Sim s) {
        if (bannerT <= 0 || bannerText == null) return;
        float k = bigBanner ? Math.min(1f, (2f - bannerT) * 4f) : Math.min(1f, (1.2f - bannerT) * 6f); float a = Math.min(1f, bannerT * 2f);
        if (bigBanner) {
            float bw = W * 0.54f, bh = S() * 0.24f, bx = (W - bw) / 2f, by = S() * 0.30f;
            sticker(bx, by, bw, bh, PAPER, S() * 0.036f);
            float size = fit(bannerText, bw * 0.80f, S() * 0.100f) * (0.85f + 0.15f * (float) Math.sin(Math.min(1f, k) * Math.PI / 2));
            tp.setTypeface(tHead); tp.setTextSize(size); tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(INK); c.drawText(bannerText, W / 2, by + bh * 0.50f, tp);
            tp.setTypeface(tBody);
            if (bannerSub != null) {
                sticker(W / 2 - bw * 0.16f, by + bh * 0.62f, bw * 0.32f, bh * 0.28f, CANDY, bh * 0.14f);
                num(bannerSub, W / 2, by + bh * 0.62f + bh * 0.21f, bh * 0.20f, 0xFFFFF6E3, Paint.Align.CENTER);
            }
            return;
        }
        float size = S() * 0.090f * (0.5f + 0.5f * (float) Math.sin(Math.min(1f, k) * Math.PI / 2));
        float y = S() * 0.34f;
        size = fit(bannerText, W * 0.88f, size);
        tp.setTextSize(size); tp.setTextAlign(Paint.Align.CENTER);
        // a soft pill behind it, so a restart banner stays readable over the goal frame and the crowd
        float tw = tp.measureText(bannerText) + size * 1.2f;
        p.setShader(null); p.setColor((((int) (200 * a)) << 24) | (PAPER & 0xFFFFFF));
        rf.set(W / 2 - tw / 2, y - size * 1.02f, W / 2 + tw / 2, y + size * 0.44f);
        c.drawRoundRect(rf, size * 0.5f, size * 0.5f, p);
        tp.setColor((((int) (255 * a)) << 24) | (INK & 0xFFFFFF)); c.drawText(bannerText, W / 2, y, tp);
    }

    // ----- stadium -----
    void initCrowd() {
        if (crowdN > 0 && crowdW == (int) W) return; crowdW = (int) W; crowdN = 0; Random r = new Random(11);
        for (int row = 0; row < 7; row++) for (int i = 0; i < 150; i++) { if (crowdN >= crowdX.length) break; crowdX[crowdN] = (i + (row % 2) * 0.5f) / 150f * W; crowdY[crowdN] = row; crowdC[crowdN] = r.nextInt(8); crowdP[crowdN] = r.nextFloat() * 6.28f; crowdN++; }
    }
    static final int[] CROWD = {0xFFE53935, 0xFF1E88E5, 0xFFFDD835, 0xFFFFFFFF, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF90A4AE};
    void drawSky(Sim s) {
        int a = s.arena.id % 4; int c1 = SKY_D, c2 = a == 3 ? 0xFF4A2A78 : (a == 2 ? 0xFF7A3C86 : (a == 1 ? 0xFF5B3A93 : 0xFF7C41B4));
        p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(0, 0, 0, S() * 0.55f, c1, c2, Shader.TileMode.CLAMP)); c.drawRect(-50, -50, W + 50, S() * 0.55f, p); p.setShader(null);
        if (a == 3) { p.setColor(0xCCFFFFFF); for (int i = 0; i < 40; i++) c.drawCircle((i * 197 % 1000) / 1000f * W, (i * 89 % 100) / 100f * S() * 0.12f, 2 + i % 3, p); }
    }
    void stadiumBackdrop(float top, float bot) {
        initCrowd(); float y0 = H * top, y1 = H * bot; float rows = 7f;
        p.setColor(0xFF10182B); c.drawRect(0, y0, W, y1, p);
        float rh = (y1 - y0) / rows; float wave = (sim != null && screen == S_MATCH && sim.goalFlash > 0) ? 14f : 2.5f;
        for (int i = 0; i < crowdN; i++) { float row = crowdY[i]; float yy = y0 + rh * (row + 0.55f) + (float) Math.sin(anim * wave + crowdP[i]) * (wave > 5 ? rh * 0.25f : rh * 0.04f); p.setColor(CROWD[crowdC[i]]); p.setAlpha(190); c.drawCircle(crowdX[i] % W, yy, rh * 0.32f, p); p.setAlpha(255); }
        p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(0, y0, 0, y1, 0xAA000000, 0x00000000, Shader.TileMode.CLAMP)); c.drawRect(0, y0, W, y1, p); p.setShader(null);
        for (int k = 0; k < 2; k++) { float lx = k == 0 ? W * 0.08f : W * 0.92f; p.setShader(new RadialGradient(lx, y0 + S() * 0.01f, S() * 0.28f, 0x99FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(lx, y0 + S() * 0.01f, S() * 0.28f, p); p.setShader(null); }
    }
    // ----- characters -----
    int skin(int seed) { int[] sk = {0xFFF1C27D, 0xFFE0AC69, 0xFFC68642, 0xFF8D5524, 0xFFFFDBAC}; return sk[Math.abs(seed) % 5]; }
    int hair(int seed) { int[] hr = {0xFF2B1B0E, 0xFF111111, 0xFF5B3A1E, 0xFFB5651D, 0xFF222222}; return hr[Math.abs(seed * 7 + 3) % 5]; }
    /** Stylised footballer drawn in local units (about 6 units tall). Feet at (x,y). */
    void drawHuman(float x, float y, float sc, int kit, int shorts, int sock, int dir, float ph, float kick, int num, boolean keeper, int seed, boolean frozen, boolean giant, boolean celebrate, float run) {
        c.save(); c.translate(x, y); c.scale(sc * dir, sc);
        float bob = (float) -Math.abs(Math.sin(ph)) * 0.22f * run; if (celebrate) bob = (float) -Math.abs(Math.sin(anim * 9)) * 0.9f;
        p.setColor(0x55000000); rf.set(-1.6f, -0.35f, 1.6f, 0.45f); c.drawOval(rf, p);
        c.translate(0, bob);
        float sw = (float) Math.sin(ph) * run, sw2 = -sw; float k = kick;
        leg(-0.35f, sw2 * 1.1f, Math.max(0, (float) Math.cos(ph + 3.14f)) * 0.5f * run, sock, 0xFF212121);
        arm(-0.95f, -4.75f, sw - (celebrate ? 2.6f : 0), skin(seed), kit, keeper);
        p.setShader(new LinearGradient(0, -5.1f, 0, -2.8f, lighten(kit, 1.3f), dark(kit, 0.75f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); rf.set(-1.15f, -5.15f, 1.15f, -2.75f); c.drawRoundRect(rf, 0.7f, 0.7f, p); p.setShader(null);
        p.setColor(0x33FFFFFF); rf.set(-1.15f, -4.0f, 1.15f, -3.55f); c.drawRect(rf, p);
        text(String.valueOf(num), 0.05f, -3.45f, 1.25f, 0xFFFFFFFF, Paint.Align.CENTER);
        p.setColor(shorts); rf.set(-1.05f, -3.1f, 1.05f, -2.15f); c.drawRoundRect(rf, 0.35f, 0.35f, p);
        leg(0.35f, sw * 1.1f + k * 2.0f, Math.max(0, (float) Math.cos(ph)) * 0.5f * run + k * 0.4f, sock, 0xFF212121);
        p.setShader(new RadialGradient(0.1f, -6.25f, 1.1f, lighten(skin(seed), 1.12f), dark(skin(seed), 0.82f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(0.1f, -5.95f, 0.88f, p); p.setShader(null);
        p.setColor(hair(seed)); rf.set(-0.8f, -6.9f, 1.0f, -5.55f); c.drawArc(rf, 180, 180, true, p); p.setColor(0xFF1B1B1B); c.drawCircle(0.55f, -5.95f, 0.1f, p);
        arm(0.95f, -4.75f, sw2 - (celebrate ? 2.6f : 0), skin(seed), kit, keeper);
        c.restore();
    }
    void leg(float hx, float swing, float lift, int sock, int boot) {
        float fx = hx + swing * 0.95f, fy = -0.25f - lift;
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(0.75f); p.setColor(0xFFE0B48C); c.drawLine(hx, -2.3f, (hx + fx) / 2, -1.2f - lift * 0.5f, p);
        p.setColor(sock); p.setStrokeWidth(0.8f); c.drawLine((hx + fx) / 2, -1.25f - lift * 0.5f, fx, fy - 0.2f, p);
        p.setStrokeCap(Paint.Cap.BUTT); p.setStyle(Paint.Style.FILL); p.setColor(boot); rf.set(fx - 0.45f, fy - 0.3f, fx + 0.85f, fy + 0.3f); c.drawOval(rf, p);
    }
    void arm(float sx, float sy, float swing, int skin, int kit, boolean keeper) {
        float ex = sx + swing * 0.55f, ey = sy + 1.6f - Math.abs(swing) * 0.15f;
        float mx = sx + (ex - sx) * 0.42f, my = sy + (ey - sy) * 0.42f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(0.72f); p.setColor(kit); c.drawLine(sx, sy, mx, my, p);
        p.setStrokeWidth(0.6f); p.setColor(skin); c.drawLine(mx, my, ex, ey, p);
        p.setStrokeCap(Paint.Cap.BUTT); p.setStyle(Paint.Style.FILL); p.setColor(keeper ? 0xFFFFEE58 : skin); c.drawCircle(ex, ey, keeper ? 0.55f : 0.38f, p);
    }
    void drawBall(float x, float y, float r, float rot, int skin) {
        int[] base = {0xFFFFFFFF, 0xFFFFA726, 0xFFE1F5FE, 0xFFFFE082}; int[] dk = {0xFF263238, 0xFFB71C1C, 0xFF0277BD, 0xFF8D6E00};
        p.setShader(new RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.5f, 0xFFFFFFFF, dark(base[skin], 0.62f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(x, y, r, p); p.setShader(null);
        p.setColor(dk[skin]); for (int i = 0; i < 5; i++) { float a = rot + i * 1.2566f; float cx = x + (float) Math.cos(a) * r * 0.58f, cy = y + (float) Math.sin(a) * r * 0.58f * 0.9f; c.drawCircle(cx, cy, r * 0.2f, p); }
        c.drawCircle(x, y, r * 0.22f, p); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1.5f, r * 0.07f)); p.setColor(0xAA000000); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
    }

    // ----- HUD & controls -----
    void drawHud(Sim s) {
        float S2 = S();
        float bw = Math.min(W * 0.50f, S2 * 1.36f), bh2 = S2 * 0.155f, bx = (W - bw) / 2f, by = S2 * 0.018f;
        sticker(bx, by, bw, bh2, PAPER, bh2 * 0.36f);
        float cr = bh2 * 0.26f;
        String homeName = isOnlineMatch ? onlineHome : meta.teamName();
        String awayName = isOnlineMatch ? onlineAway : (mode == 1 ? "تحدّي" : Meta.LADDER[oppIdx].name.replace(" (زعيم)", ""));
        crest(bx + bw - bh2 * 0.50f, by + bh2 * 0.44f, cr, isOnlineMatch ? onlineCrest0 : meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(bx + bh2 * 0.50f, by + bh2 * 0.44f, cr, isOnlineMatch ? onlineCrest1 : oppIdx % 6, isOnlineMatch ? Meta.KIT_COLOR[Math.max(0, Math.min(Meta.KIT_COLOR.length - 1, s.t[1].kit))] : Meta.LADDER[oppIdx].color);
        head(homeName, bx + bw - bh2 * 0.94f, by + bh2 * 0.55f, bw * 0.30f, bh2 * 0.23f, INK, Paint.Align.RIGHT);
        head(awayName, bx + bh2 * 0.94f, by + bh2 * 0.55f, bw * 0.30f, bh2 * 0.23f, INK, Paint.Align.LEFT);
        float sw = bh2 * 0.98f, sh = bh2 * 0.58f;
        sticker(W / 2f - sw / 2f, by + bh2 * 0.12f, sw, sh, 0xFFFFF1CE, sh * 0.26f);
        int hl = isOnlineMatch ? (ctrlTeam == 0 ? s.t[0].goals : s.t[1].goals) : s.t[0].goals;
        int al = isOnlineMatch ? (ctrlTeam == 0 ? s.t[1].goals : s.t[0].goals) : s.t[1].goals;
        num(hl + " - " + al, W / 2f, by + bh2 * 0.12f + sh * 0.76f, sh * 0.82f, INK, Paint.Align.CENTER);
        int tl = (int) Math.ceil(s.timeLeft());
        String clk = (tl / 60) + ":" + (tl % 60 < 10 ? "0" : "") + (tl % 60);
        float cw2 = bh2 * 0.66f, chh = bh2 * 0.30f;
        sticker(W / 2f - cw2 / 2f, by + bh2 * 0.90f, cw2, chh, s.golden ? GOLD : CANDY, chh * 0.46f);
        num(clk, W / 2f, by + bh2 * 0.90f + chh * 0.74f, chh * 0.70f, 0xFFFFF6E3, Paint.Align.CENTER);
        if (meta.fpsOn()) {
            float fw2 = S2 * 0.238f, fh2 = S2 * 0.058f, fx2 = S2 * 0.045f, fy2 = S2 * 0.020f;
            sticker(fx2, fy2, fw2, fh2, 0xCC14161B, fh2 * 0.34f);
            num(String.valueOf(Math.round(fpsAvg)), fx2 + fw2 * 0.20f, fy2 + fh2 * 0.72f, fh2 * 0.54f, 0xFF7CF29A, Paint.Align.CENTER);
            line("FPS", fx2 + fw2 * 0.44f, fy2 + fh2 * 0.70f, fw2 * 0.26f, fh2 * 0.38f, 0xFFB9F6CA, Paint.Align.CENTER);
            line("أقل " + Math.round(fpsMin), fx2 + fw2 * 0.76f, fy2 + fh2 * 0.70f, fw2 * 0.36f, fh2 * 0.36f, 0xFFE0F2F1, Paint.Align.CENTER);
        }
        // pause sticker, top right
        float pr2 = S2 * 0.038f, pcx = W - S2 * 0.050f - pr2, pcy = S2 * 0.075f;
        disc(pcx, pcy, pr2, PAPER);
        p.setColor(INK); p.setStyle(Paint.Style.FILL);
        rf.set(pcx - pr2 * 0.36f, pcy - pr2 * 0.34f, pcx - pr2 * 0.10f, pcy + pr2 * 0.34f); c.drawRoundRect(rf, pr2 * 0.10f, pr2 * 0.10f, p);
        rf.set(pcx + pr2 * 0.10f, pcy - pr2 * 0.34f, pcx + pr2 * 0.36f, pcy + pr2 * 0.34f); c.drawRoundRect(rf, pr2 * 0.10f, pr2 * 0.10f, p);
        btns.add(new Btn(new RectF(pcx - pr2, pcy - pr2, pcx + pr2, pcy + pr2), new Runnable() { public void run() { paused = true; } }));
        if (s.userTarget > 0) {
            float tw3 = S2 * 0.240f, th3 = S2 * 0.058f;
            sticker(S2 * 0.045f, S2 * 0.150f, tw3, th3, PAPER, th3 * 0.46f);
            line("الهدف " + s.userTarget, S2 * 0.045f + tw3 / 2, S2 * 0.150f + th3 * 0.66f, tw3 * 0.86f, th3 * 0.52f, INK, Paint.Align.CENTER);
        }
    }
    float[] pbxS() { float S2 = S(); return new float[]{S2 * 0.10f, S2 * 0.225f, S2 * 0.35f, S2 * 0.475f}; }
    float pr() { return S() * 0.058f; }
    float bigX() { return W - S() * 0.20f; } float bigY() { return H - S() * 0.24f; } float bigR() { return S() * 0.125f; }
    float lbX() { return W - S() * 0.24f; } float lbY() { return H - S() * 0.56f; } float lbR() { return S() * 0.078f; }
    float drX() { return W - S() * 0.42f; } float drY() { return H - S() * 0.42f; } float drR() { return S() * 0.095f; }
    float smX() { return W - S() * 0.42f; } float smY() { return H - S() * 0.15f; } float smR() { return S() * 0.095f; }
    float joyDX() { return S() * 0.175f; } float joyDY() { return H - S() * 0.235f; } float joyR() { return S() * 0.135f; }
    boolean hasBall(Sim s) { return s.active != null && s.ball.owner == s.active; }
    void ctlCircle(float x, float y, float r, boolean on, String label, float lblSize) {
        ctlCircleC(x, y, r, label, lblSize, on ? GOLD : PAPER, on);
    }
    void ctlCircleC(float x, float y, float r, String label, float lblSize, int fill, boolean lit) {
        disc(x, y, r, fill);
        if (!lit) { p.setColor(0x14FFFFFF); c.drawCircle(x, y, r, p); }
        if (label.length() > 0) {
            tp.setTypeface(tHead); tp.setTextAlign(Paint.Align.CENTER); tp.setShader(null);
            tp.setTextSize(fit(label, r * 1.55f, lblSize)); tp.setColor(inkOn(fill));
            c.drawText(label, x, y + lblSize * 0.36f, tp); tp.setTypeface(tBody);
        }
    }
    void drawControls(Sim s) {
        boolean hb = hasBall(s);
        float jx = joyId != -1 ? joyOx : joyDX(), jy = joyId != -1 ? joyOy : joyDY(), R = joyR();
        p.setShader(null); p.setColor(0x22FFF6E3); c.drawCircle(jx, jy, R, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, R * 0.05f)); p.setColor(0x99FFF6E3); c.drawCircle(jx, jy, R, p); p.setStyle(Paint.Style.FILL);
        disc(jx + joyX * R * 0.60f, jy + joyY * R * 0.60f, R * 0.40f, 0xFFFFF6E3);
        float bx = bigX(), by = bigY(), br = bigR();
        String bl = hb ? "سدّد" : (s.active != null && s.active.isKeeper() ? "ارتمِ" : "اخطف");
        boolean dim = !hb && s.active != null && s.active.tackleCd > 0;
        ctlCircleC(bx, by, br, bl, br * 0.50f, hb ? GOLD : 0xFFFFF6E3, hb);
        if (dim) { p.setColor(0x99000000); c.drawCircle(bx, by, br, p); ctlCircleC(bx, by, br, bl, br * 0.50f, 0xFFBDB3C9, false); }
        if (charging && hb) {
            float cx2 = chargeLob ? lbX() : bx, cy2 = chargeLob ? lbY() : by, rr2 = chargeLob ? lbR() : br;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(rr2 * 0.16f); p.setColor(CANDY);
            rf.set(cx2 - rr2 * 1.2f, cy2 - rr2 * 1.2f, cx2 + rr2 * 1.2f, cy2 + rr2 * 1.2f);
            c.drawArc(rf, -90, 360f * Math.min(1f, chargeT / 0.45f), false, p); p.setStyle(Paint.Style.FILL);
        }
        ctlCircleC(smX(), smY(), smR(), hb ? "مرّر" : "بدّل", smR() * 0.46f, BLUE, true);
        ctlCircleC(lbX(), lbY(), lbR(), "ارفع", lbR() * 0.46f, TEAL, true);
        boolean canDrib = s.active != null && s.ball.owner == s.active && s.active.dribCd <= 0;
        boolean dribReady = s.active != null && s.active.dribCd <= 0;
        ctlCircleC(drX(), drY(), drR(), "مراوغة", drR() * 0.38f, dribReady ? ORANGE : 0xFFBDB3C9, canDrib);
        Sim.Team mine = s.t[ctrlTeam];
        // the ability row is the same offline and online: both phones get the same powers over the wire
        for (int i = 0; i < 4; i++) {
            int id = mine.powers[i]; if (id < 0) continue;
            float x = pbxS()[i], y = H - S() * 0.52f, r = pr();
            boolean locked = !s.abilitiesUnlocked(ctrlTeam);
            boolean off = s.userPowersOff || mine.uses[i] <= 0 || locked; float cd = mine.cd[i];
            int[] pc = {GOLD, CANDY, BLUE, TEAL};
            int fill = off ? 0xFFBDB3C9 : pc[id % 4];
            disc(x, y, r, fill);
            if (cd > 0) { p.setColor(0x99000000); rf.set(x - r, y - r, x + r, y + r); c.drawArc(rf, -90, 360f * Math.min(1f, cd / 4f), true, p); }
            drawIcon(id, x, y - r * 0.10f, r * 0.44f, inkOn(fill));
            num(String.valueOf(i + 1), x + r * 0.62f, y + r * 0.34f, r * 0.46f, inkOn(fill), Paint.Align.CENTER);
            p.setColor(0xFFFFF6E3); c.drawCircle(x + r * 0.78f, y + r * 0.72f, r * 0.30f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, r * 0.05f)); p.setColor(INK); c.drawCircle(x + r * 0.78f, y + r * 0.72f, r * 0.30f, p); p.setStyle(Paint.Style.FILL);
            num(String.valueOf(mine.uses[i]), x + r * 0.78f, y + r * 0.72f + r * 0.13f, r * 0.34f, INK, Paint.Align.CENTER);
            String pn = Meta.POWER_NAMES[id];
            float fs = Math.max(S() * 0.023f, r * 0.34f);
            tp.setTypeface(tHead); tp.setTextSize(fs); float ptw = tp.measureText(pn) + fs * 0.95f; tp.setTypeface(tBody);
            float pcx = Math.max(ptw / 2 + S() * 0.006f, Math.min(W - ptw / 2 - S() * 0.006f, x));
            float pcy = y + r * 1.52f;
            sticker(pcx - ptw / 2, pcy - fs * 1.05f, ptw, fs * 1.45f, PAPER, fs * 0.70f);
            head(pn, pcx, pcy - fs * 0.05f, ptw - fs * 0.7f, fs, INK, Paint.Align.CENTER);
            if (locked) padlock(x, y - r * 0.06f, r * 0.34f);
        }
        if (!s.abilitiesUnlocked(ctrlTeam)) line("تُفتح بعد أول هدف", Math.min(W * 0.5f, pbxS()[3] + pr() * 1.1f), H - S() * 0.52f + pr() * 2.35f, S() * 0.30f, S() * 0.021f, CHALK_D, Paint.Align.CENTER);
    }
    /** Small padlock: the ability is still locked this match. */
    void padlock(float x, float y, float r) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2.5f, r * 0.28f)); p.setColor(0xFFFFF6E3);
        rf.set(x - r * 0.55f, y - r * 1.05f, x + r * 0.55f, y + r * 0.05f);
        c.drawArc(rf, 180, 180, false, p);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFF6E3);
        rf.set(x - r * 0.85f, y - r * 0.20f, x + r * 0.85f, y + r * 1.05f);
        c.drawRoundRect(rf, r * 0.22f, r * 0.22f, p);
        p.setColor(INK); c.drawCircle(x, y + r * 0.34f, r * 0.16f, p);
    }
    void glossCircle(float x, float y, float r, int col) {
        p.setColor(0x55000000); c.drawCircle(x + 3, y + 6, r, p);
        p.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.4f, r * 1.4f, lighten(col, 1.5f), dark(col, 0.8f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(x, y, r, p); p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.07f); p.setColor(0xBBFFFFFF); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
    }
    void drawIcon(int id, float x, float y, float r, int col) {
        p.setColor(col); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.16f); p.setStrokeCap(Paint.Cap.ROUND);
        switch (id) {
            case 0: for (int i = 0; i < 3; i++) { float a = i * 1.0472f; c.drawLine(x - (float) Math.cos(a) * r, y - (float) Math.sin(a) * r, x + (float) Math.cos(a) * r, y + (float) Math.sin(a) * r, p); } break;
            case 1: p.setStyle(Paint.Style.FILL); c.drawCircle(x, y + r * 0.3f, r * 0.55f, p); path.reset(); path.moveTo(x - r * 0.6f, y - r * 0.2f); path.lineTo(x, y - r); path.lineTo(x + r * 0.6f, y - r * 0.2f); path.close(); c.drawPath(path, p); break;
            case 2: p.setStyle(Paint.Style.FILL); rf.set(x - r * 0.35f, y - r * 0.9f, x + r * 0.35f, y + r * 0.5f); c.drawRoundRect(rf, r * 0.3f, r * 0.3f, p); path.reset(); path.moveTo(x - r * 0.35f, y + r * 0.1f); path.lineTo(x - r * 0.8f, y + r * 0.8f); path.lineTo(x - r * 0.35f, y + r * 0.5f); path.close(); c.drawPath(path, p); path.reset(); path.moveTo(x + r * 0.35f, y + r * 0.1f); path.lineTo(x + r * 0.8f, y + r * 0.8f); path.lineTo(x + r * 0.35f, y + r * 0.5f); path.close(); c.drawPath(path, p); break;
            case 3: p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(x + r * 0.2f, y - r); path.lineTo(x - r * 0.6f, y + r * 0.15f); path.lineTo(x - r * 0.05f, y + r * 0.15f); path.lineTo(x - r * 0.2f, y + r); path.lineTo(x + r * 0.6f, y - r * 0.2f); path.lineTo(x + r * 0.05f, y - r * 0.2f); path.close(); c.drawPath(path, p); break;
            case 4: p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(x, y - r); path.lineTo(x + r * 0.85f, y - r * 0.55f); path.lineTo(x + r * 0.7f, y + r * 0.3f); path.lineTo(x, y + r); path.lineTo(x - r * 0.7f, y + r * 0.3f); path.lineTo(x - r * 0.85f, y - r * 0.55f); path.close(); c.drawPath(path, p); break;
            default: rf.set(x - r * 0.75f, y - r * 0.7f, x + r * 0.75f, y + r * 0.8f); c.drawArc(rf, 0, 180, false, p); c.drawLine(x - r * 0.75f, y + r * 0.05f, x - r * 0.75f, y - r * 0.7f, p); c.drawLine(x + r * 0.75f, y + r * 0.05f, x + r * 0.75f, y - r * 0.7f, p);
        }
        p.setStyle(Paint.Style.FILL); p.setStrokeCap(Paint.Cap.BUTT);
    }
    void drawAimAndPass(Sim s) {
        if (s.over || s.pause > 0 || !hasBall(s)) return;
        Sim.Player a = s.active;
        Sim.Player tgt = s.passTarget(wjx(), wjy());
        if (tgt != null) {
            groundRing(tgt.x, tgt.y, 1.9f + 0.2f * (float) Math.sin(anim * 8), 0xFF40C4FF, 4f);
            if (r3.proj(a.x, 1f, a.y, PJ)) { float ax = PJ[0], ay = PJ[1];
                if (r3.proj(tgt.x, 1f, tgt.y, PJ)) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setPathEffect(new DashPathEffect(new float[]{14, 10}, anim * 40)); p.setColor(0xAA40C4FF); c.drawLine(ax, ay, PJ[0], PJ[1], p); p.setPathEffect(null); p.setStyle(Paint.Style.FILL); } }
            float h = tgt.giant > 0 ? 1.6f : 1f;
            if (r3.proj(tgt.x, 2.35f * h, tgt.y, PJ)) { float sz = r3.worldToPx(0.26f, PJ[2]); path.reset(); path.moveTo(PJ[0], PJ[1] + sz); path.lineTo(PJ[0] - sz, PJ[1] - sz * 0.6f); path.lineTo(PJ[0] + sz, PJ[1] - sz * 0.6f); path.close(); p.setColor(0xFF40C4FF); c.drawPath(path, p); }
        }
        if (charging) {
            float aim = Math.hypot(joyX, joyY) > 0.3f ? Sim.clamp(wjy(), -1f, 1f) : 0f; float gy = Sim.GOAL_Y + aim * (Sim.GOAL_HALF - 1.2f);
            if (r3.proj(100, 1.1f, gy, PJ)) {
                float gx = PJ[0], gyy = PJ[1]; float rr = r3.worldToPx(0.9f, PJ[2]) * (1f + 0.15f * (float) Math.sin(anim * 12));
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5); p.setColor(0xFFFFEB3B); c.drawCircle(gx, gyy, rr, p); c.drawLine(gx - rr * 1.5f, gyy, gx + rr * 1.5f, gyy, p); c.drawLine(gx, gyy - rr * 1.5f, gx, gyy + rr * 1.5f, p);
                if (r3.proj(a.x, 1f, a.y, PJ)) { p.setPathEffect(new DashPathEffect(new float[]{18, 14}, anim * 60)); p.setColor(0xAAFFEB3B); c.drawLine(PJ[0], PJ[1], gx, gyy, p); p.setPathEffect(null); }
                p.setStyle(Paint.Style.FILL);
            }
        }
    }
    int hitPower(float x, float y) {
        Sim s = sim; if (s == null) return -1;
        for (int i = 0; i < 4; i++) { if (s.t[ctrlTeam].powers[i] < 0) continue; if (Math.hypot(x - pbxS()[i], y - (H - S() * 0.52f)) < pr() * 1.35f) return i; }
        return -1;
    }
    void drawPause() {
        float S2 = S();
        p.setShader(null); p.setColor(0xC4000000); c.drawRect(0, 0, W, H, p);
        float cw = W * 0.76f, ch = S2 * 0.74f, cx = (W - cw) / 2, cy = (H - ch) / 2;
        sticker(cx, cy, cw, ch, PAPER, S2 * 0.040f);
        head("متوقف", cx + cw / 2, cy + S2 * 0.080f, cw * 0.5f, S2 * 0.054f, INK, Paint.Align.CENTER);
        line("المباراة متوقفة · عدّل ما بدك وبعدين استئنف", cx + cw / 2, cy + S2 * 0.114f, cw * 0.82f, S2 * 0.022f, MUTED, Paint.Align.CENTER);
        float rw = cw - S2 * 0.070f, rx = cx + S2 * 0.035f, rh = S2 * 0.078f, gap = S2 * 0.012f, y = cy + S2 * 0.146f;
        // online the relay owns the clock and the length, so those two switches would do nothing:
        // showing them would only teach the player that the menu lies
        int row = 0;
        if (!isOnlineMatch) {
            chipRow("سرعة اللعب", Meta.SPEED_NAMES, meta.speed(), rx, y + row * (rh + gap), rw, rh, 4); row++;
            chipRow("طول المباراة", new String[]{"دقيقة", "دقيقة ونصف", "دقيقتان", "ثلاث"}, lenIndex(meta.matchLen()), rx, y + row * (rh + gap), rw, rh, 5); row++;
        } else {
            line("سرعة المباراة وطولها يجي بها الخادم", cx + cw / 2, y + rh * 0.55f, rw * 0.92f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
            row = 1;
        }
        chipRow("الصوت", new String[]{"مفعّل", "متوقف"}, meta.music() ? 0 : 1, rx, y + row * (rh + gap), rw, rh, 6); row++;
        chipRow("الاهتزاز", new String[]{"مفعّل", "متوقف"}, meta.vib() ? 0 : 1, rx, y + row * (rh + gap), rw, rh, 7); row++;
        // camera: nine angles, so the row cycles instead of listing every one
        float ry = y + row * (rh + gap);
        sticker(rx, ry, rw, rh, PAPER, S2 * 0.026f);
        head("الكاميرا", rx + rw - S2 * 0.024f, ry + rh * 0.63f, rw * 0.28f, rh * 0.30f, INK, Paint.Align.RIGHT);
        button(Meta.CAM_NAMES[meta.cam()], rx + S2 * 0.026f, ry + rh * 0.16f, rw * 0.56f, rh * 0.68f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cycleCam(); } }); } });
        float bw = (rw - S2 * 0.020f) / 2f, bh = S2 * 0.088f, by = cy + ch - S2 * 0.128f;
        button("استئناف", rx + rw - bw, by, bw, bh, TEAL, new Runnable() { public void run() { click(new Runnable() { public void run() { paused = false; } }); } });
        button("خروج بدون مكافأة", rx, by, bw, bh, CANDY, new Runnable() { public void run() { click(new Runnable() { public void run() {
            paused = false;
            // leaving an online match must tell the other phone: dropping the local sim alone
            // would leave the opponent waiting on a match that no longer has anybody in it
            if (isOnlineMatch) { if (net != null) net.leave(); isOnlineMatch = false; ctrlTeam = 0; sim = null; screen = S_ONLINE; return; }
            sim = null; screen = mode == 1 ? S_CHALS : mode == 2 ? S_CUP : S_LADDER;
        } }); } });
    }
    // ---------------- PRE-MATCH GUIDE (separate screen, never overlays play) ----------------
    void drawTutScreen() {
        bg(); stadiumBackdrop(0.0f, 0.55f);
        head("طريقة اللعب", W / 2, S() * 0.135f, W * 0.7f, S() * 0.080f, CHALK, Paint.Align.CENTER);
        String[] labels = {"حرّك", "سدّد", "ارفع", "مرّر", "القوى"};
        String[] descs = {
            "اسحب بأي مكان بيسار الشاشة لتحريك لاعبك",
            "الزر الأخضر: اضغط مطوّلاً لشحن القوة، والعصا فوق أو تحت للزاوية",
            "الزر البرتقالي: كرة ساقطة تعلو اللاعبين والحارس",
            "الزر الأزرق: تمريرة للزميل المعلَّم بدائرة زرقاء",
            "أزرار القوى بالأعلى: لكل قوة عدد استخدامات محدود بالمباراة",
        };
        float y0 = S() * 0.180f, rh = S() * 0.110f;
        for (int i = 0; i < 5; i++) {
            float y = y0 + i * rh;
            sticker(W * 0.05f, y, W * 0.9f, rh * 0.86f, PAPER, S() * 0.028f);
            float ccx = W * 0.125f, ccy = y + rh * 0.43f, ccr = rh * 0.31f;
            disc(ccx, ccy, ccr, i == 0 ? GOLD : i == 1 ? GOLD : i == 2 ? TEAL : i == 3 ? BLUE : CANDY);
            head(labels[i], ccx, ccy + ccr * 0.34f, ccr * 1.8f, ccr * 0.62f, INK, Paint.Align.CENTER);
            wrapR(descs[i], W * 0.90f, y + rh * 0.28f, W * 0.70f, S() * 0.024f, MUTED, S() * 0.032f);
        }
        line("بدون الكرة: «سدّد» تصبح «اخطف» و«مرّر» تصبح «بدّل»", W / 2, S() * 0.795f, W * 0.8f, S() * 0.030f, CHALK, Paint.Align.CENTER);
        button("ابدأ المباراة", W * 0.3f, S() * 0.845f, W * 0.4f, S() * 0.105f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTutorialDone(); if (pendingSim != null) beginMatch(pendingSim); pendingSim = null; } }); } });
    }
    void callout(String t, float tx, float ty, float lx, float ly) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5); p.setColor(0xFFFFEB3B); c.drawLine(lx, ly, tx, ty, p); p.setStyle(Paint.Style.FILL); c.drawCircle(tx, ty, 10, p);
        float sz = fit(t, W * 0.4f, S() * 0.042f); tp.setTextSize(sz); float w = tp.measureText(t) + 36; panel(lx - w / 2, ly - sz * 1.2f, w, sz * 1.8f, 0xF2F1EADA); text(t, lx, ly, sz, TEXT, Paint.Align.CENTER);
    }


    // ---------------- SPLASH ANIMATION ----------------
    float splashT;
    void drawSplash() {
        splashT += 0.016f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0D1B1E); c.drawRect(0, 0, W, H, p);
        
        p.setColor(0x4422C55E); c.drawCircle(W / 2, H / 2, Math.min(W, H) * (0.35f + 0.06f * (float)Math.sin(splashT * 3.5f)), p);

        float bounce = (float)Math.abs(Math.sin(splashT * 4.5f)) * S() * 0.045f * Math.max(0f, 1f - splashT * 0.4f);
        float scale = Math.min(1f, splashT * 1.6f);
        
        c.save();
        c.translate(W / 2, H * 0.38f - bounce);
        c.scale(scale, scale);
        
        p.setColor(0x55FFC53D); c.drawCircle(0, 0, S() * 0.13f, p);
        card(-S() * 0.085f, -S() * 0.085f, S() * 0.17f, S() * 0.17f, CARD);
        crest(0, 0, S() * 0.06f, meta.crest(), GOLD);
        c.restore();

        head("هاتريك", W / 2, H * 0.58f, W * 0.7f, S() * 0.095f, GOLD, Paint.Align.CENTER);
        line("حماسة كرة القدم الاستراتيجية", W / 2, H * 0.66f, W * 0.8f, S() * 0.033f, CHALK_D, Paint.Align.CENTER);

        if (splashT > 0.8f) {
            int alpha = (int)(255 * (0.5f + 0.5f * (float)Math.sin(splashT * 6f)));
            line("اضغط في أي مكان للبدء", W / 2, H * 0.82f, W * 0.6f, S() * 0.030f, 0x00FFFFFF | (Math.max(50, Math.min(255, alpha)) << 24), Paint.Align.CENTER);
        }

        if (splashT > 3.2f) {
            screen = meta.onboarded() ? S_MENU : S_WELCOME;
        }
        postInvalidateDelayed(16);
    }

    // ---------------- FIRST RUN ----------------
    void drawWelcome() {
        bg();
        float S2 = S(), M = S2 * 0.045f;
        head("هاتريك", W / 2, S2 * 0.112f, W * 0.7f, S2 * 0.080f, CHALK, Paint.Align.CENTER);
        line("اختر اسم فريقك وشعاره وألوانه", W / 2, S2 * 0.163f, W * 0.8f, S2 * 0.026f, CHALK_D, Paint.Align.CENTER);
        line("تقدر تغيّرها لاحقاً من شاشة الفريق", W / 2, S2 * 0.196f, W * 0.8f, S2 * 0.024f, CHALK_X, Paint.Align.CENTER);
        // preview
        float pv = S2 * 0.088f;
        card(W / 2 - pv, S2 * 0.305f - pv, pv * 2, pv * 2, CARD);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, S2 * 0.0025f)); p.setColor(0x33000000);
        rf.set(W / 2 - pv, S2 * 0.305f - pv, W / 2 + pv, S2 * 0.305f + pv); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL);
        crest(W / 2, S2 * 0.305f, pv * 0.62f, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        // name picker
        float rw = Math.min(W * 0.62f, S2 * 1.45f), rx = (W - rw) / 2f, ry = S2 * 0.400f, rh = S2 * 0.118f;
        card(rx, ry, rw, rh);
        line("اسم الفريق", W / 2, ry + rh * 0.30f, rw * 0.6f, S2 * 0.021f, MUTED, Paint.Align.CENTER);
        float nbw = S2 * 0.20f;
        button("السابق", rx + rw - S2 * 0.03f - nbw, ry + rh * 0.20f, nbw, rh * 0.60f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() - 1); } }); } });
        button("التالي", rx + S2 * 0.03f, ry + rh * 0.20f, nbw, rh * 0.60f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() + 1); } }); } });
        line(meta.teamName(), W / 2, ry + rh * 0.72f, rw - 2 * nbw - S2 * 0.10f, S2 * 0.042f, TEXT, Paint.Align.CENTER);
        // kit colours
        float sw = S2 * 0.105f, gap = S2 * 0.028f, kw = 5 * sw + 4 * gap, kx = (W - kw) / 2f, ky = S2 * 0.578f;
        line("لون الطقم", W / 2, ky - S2 * 0.025f, W * 0.5f, S2 * 0.026f, CHALK_D, Paint.Align.CENTER);
        for (int i = 0; i < 5; i++) {
            final int k = i; float x = W - kx - sw - i * (sw + gap);
            card(x, ky, sw, sw, meta.kit() == i ? CARD : CARD2);
            p.setColor(Meta.KIT_COLOR[i]); c.drawCircle(x + sw / 2, ky + sw / 2, sw * 0.32f, p);
            if (meta.kit() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S2 * 0.004f)); p.setColor(ACCENT); rf.set(x, ky, x + sw, ky + sw); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); }
            btns.add(new Btn(new RectF(x, ky, x + sw, ky + sw), new Runnable() { public void run() { click(new Runnable() { public void run() { meta.buyOrSelectKit(k); } }); } }));
        }
        // crest shapes
        float cw2 = S2 * 0.085f, cg = S2 * 0.022f, cwid = 6 * cw2 + 5 * cg, cx2 = (W - cwid) / 2f, cy2 = S2 * 0.745f;
        for (int i = 0; i < 6; i++) {
            final int k = i; float x = W - cx2 - cw2 - i * (cw2 + cg);
            card(x, cy2, cw2, cw2, meta.crest() == i ? CARD : CARD2);
            crest(x + cw2 / 2, cy2 + cw2 / 2, cw2 * 0.30f, i, Meta.KIT_COLOR[meta.kit()]);
            btns.add(new Btn(new RectF(x, cy2, x + cw2, cy2 + cw2), new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setCrest(k); } }); } }));
        }
        button("ابدأ اللعب", W / 2 - W * 0.14f, H - S2 * 0.13f, W * 0.28f, S2 * 0.10f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setOnboarded(); screen = S_MENU; } }); } });
    }

    // ---------------- LEAGUE ----------------
    void startLeagueMatch() { openPre(3, 0, S_LEAGUE); }
    void drawLeague() {
        bg(); header("دوري النجوم");
        float S2 = S(), M = S2 * 0.045f;
        if (meta.lgOn() == 0) {
            float w = Math.min(W * 0.66f, S2 * 1.42f), x = (W - w) / 2f, y = S2 * 0.165f, h = S2 * 0.545f;
            card(x, y, w, h);
            line("ثمانية فرق · سبع جولات · جدول واحد", W / 2, y + S2 * 0.072f, w * 0.88f, S2 * 0.033f, TEXT, Paint.Align.CENTER);
            String[] pts = {"تلعب مباراة جولتك، وتُحسب بقية مباريات الجولة تلقائياً",
                            "ثلاث نقاط للفوز، نقطة للتعادل",
                            "الترتيب بالنقاط ثم فارق الأهداف",
                            "من يتصدّر بعد ١٤ جولة يأخذ اللقب وجائزة مالية"};
            for (int i = 0; i < pts.length; i++) line(pts[i], W / 2, y + S2 * (0.155f + i * 0.058f), w * 0.84f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            int titles = meta.leagueTitles();
            line(titles > 0 ? "ألقابك في الدوري: " + titles : "لم تفز بلقب الدوري بعد", W / 2, y + h - S2 * 0.075f, w * 0.8f, S2 * 0.028f, titles > 0 ? ACCENT : MUTED, Paint.Align.CENTER);
            button("ابدأ الموسم", W / 2 - w * 0.25f, y + h + S2 * 0.04f, w * 0.50f, S2 * 0.105f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.leagueStart(); } }); } });
            return;
        }
        int[][] t = meta.lgTable();
        float tw = W - 2 * M, tx = M, rowH = S2 * 0.056f, y0 = S2 * 0.180f;
        float tableH = rowH * 9 + S2 * 0.012f;
        card(tx, y0, tw, tableH, SAND);
        float nameR = tx + tw - S2 * 0.035f;
        float cP = tx + tw * 0.50f, cGD = tx + tw * 0.33f, cPts = tx + tw * 0.15f, cPos = tx + S2 * 0.035f;
        sticker(tx + S2 * 0.010f, y0 + rowH * 0.06f, tw - S2 * 0.020f, rowH * 0.72f, 0xFFFFF1CE, rowH * 0.30f);
        line("الفريق", nameR, y0 + rowH * 0.66f, tw * 0.45f, S2 * 0.026f, MUTED, Paint.Align.RIGHT);
        line("لعب", cP, y0 + rowH * 0.66f, S2 * 0.065f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("+/-", cGD, y0 + rowH * 0.66f, S2 * 0.07f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("نقاط", cPts, y0 + rowH * 0.66f, S2 * 0.09f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("#", cPos, y0 + rowH * 0.66f, S2 * 0.05f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        p.setColor(0x22000000); c.drawRect(tx + S2 * 0.02f, y0 + rowH * 0.82f, tx + tw - S2 * 0.02f, y0 + rowH * 0.82f + Math.max(1f, S2 * 0.0015f), p);
        for (int i = 0; i < t.length; i++) {
            int[] row = t[i]; boolean me = row[0] == 0;
            float ry = y0 + rowH * (i + 1) + S2 * 0.006f;
            if (i % 2 == 1) { rf.set(tx + S2 * 0.012f, ry, tx + tw - S2 * 0.012f, ry + rowH * 0.94f); p.setColor(0x14000000); c.drawRoundRect(rf, rowH * 0.3f, rowH * 0.3f, p); }
            if (me) { rf.set(tx + S2 * 0.012f, ry, tx + tw - S2 * 0.012f, ry + rowH * 0.94f); p.setColor(0x33FFC53D); c.drawRoundRect(rf, rowH * 0.3f, rowH * 0.3f, p); }
            num(String.valueOf(i + 1), cPos, ry + rowH * 0.66f, S2 * 0.030f, i == 0 ? CANDY : MUTED, Paint.Align.CENTER);
            head(meta.lgName(row[0]), nameR, ry + rowH * 0.66f, tw * 0.44f, S2 * 0.030f, me ? CANDY : INK, Paint.Align.RIGHT);
            line(String.valueOf(row[1]), cP, ry + rowH * 0.66f, S2 * 0.05f, S2 * 0.028f, MUTED, Paint.Align.CENTER);
            line((row[5] > 0 ? "+" : "") + row[5], cGD, ry + rowH * 0.66f, S2 * 0.07f, S2 * 0.028f, MUTED, Paint.Align.CENTER);
            line(String.valueOf(row[4]), cPts, ry + rowH * 0.66f, S2 * 0.09f, S2 * 0.032f, me ? ACCENT : TEXT, Paint.Align.CENTER);
        }
        float cy = y0 + tableH + S2 * 0.035f, ch = S2 * 0.115f;
        card(M, cy, W - 2 * M, ch);
        if (meta.lgOver()) {
            int pos = meta.lgPos();
            line("انتهى الموسم · المركز " + pos + " من " + Meta.LG_N, W - M - S2 * 0.04f, cy + ch * 0.44f, (W - 2 * M) * 0.5f, S2 * 0.032f, pos == 1 ? COIN : TEXT, Paint.Align.RIGHT);
            line(pos == 1 ? "أنت بطل الدوري" : "موسم جديد يبدأ من الصفر", W - M - S2 * 0.04f, cy + ch * 0.76f, (W - 2 * M) * 0.5f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
            button("موسم جديد", M + S2 * 0.03f, cy + ch * 0.18f, S2 * 0.42f, ch * 0.64f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.leagueStart(); } }); } });
        } else {
            int r = meta.lgRound(); Meta.Opp op = Meta.LADDER[meta.lgOppIdx()];
            line("الجولة " + (r + 1) + " من " + Meta.LG_ROUNDS + " · " + meta.divName() + " · ضد " + op.name.replace(" (زعيم)", ""), W - M - S2 * 0.04f, cy + ch * 0.44f, (W - 2 * M) * 0.55f, S2 * 0.030f, TEXT, Paint.Align.RIGHT);
            line(Meta.STYLE_NAMES[op.style] + " · " + Sim.Arena.of(meta.lgOppIdx()).name, W - M - S2 * 0.04f, cy + ch * 0.76f, (W - 2 * M) * 0.55f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
            button("العب", M + S2 * 0.03f, cy + ch * 0.18f, S2 * 0.40f, ch * 0.64f, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { startLeagueMatch(); } }); } });
        }
    }

    // ---------------- ONLINE ----------------
    /**
     * Android refuses a plain ws:// address in a release build, and the socket then fails
     * without saying why. Say it on the screen instead of leaving a button that does nothing.
     */
    String addressProblem() {
        String u = NetConfig.server(meta);
        if (u == null || !u.startsWith("ws://")) return "";
        boolean debuggable = false;
        try {
            debuggable = (getContext().getApplicationInfo().flags
                    & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Exception ignored) { }
        if (debuggable) return "";
        return "العنوان " + u + " مرفوض على الأجهزة — لازم wss://. امسح العنوان من ⚙ ليرجع الافتراضي.";
    }

    /** Hosting: open a room and wait for the code to come back from the relay. */
    void startHosting() {
        String bad = addressProblem();
        if (!bad.isEmpty()) { say(bad); return; }
        session().host(NetConfig.server(meta), meta.teamName());
        say("جارٍ فتح غرفة...");
    }

    /** Joining: the code the host read out. */
    void startJoining(String code) {
        String c = code == null ? "" : code.trim().toUpperCase().replace(" ", "");
        if (c.length() < 4) { say("الكود قصير، لازم " + OnlineSession.codeLength() + " خانات"); return; }
        String bad = addressProblem();
        if (!bad.isEmpty()) { say(bad); return; }
        session().join(NetConfig.server(meta), c, meta.teamName());
        say("جارٍ الدخول للغرفة " + c + "...");
    }

    void leaveOnline() {
        boardAsked = false;
        if (net != null) net.leave();
        isOnlineMatch = false; ctrlTeam = 0;
        screen = S_MENU;
    }

    void drawOnlineLobby() {
        bg();
        // in the room the cup is the way into the table, and it carries the player's rank
        trophyOpensBoard = true;
        header("اللعب أونلاين", new Runnable() { public void run() { leaveOnline(); } });
        trophyOpensBoard = false;
        if (!boardAsked) { boardAsked = true; Board.fetch(Board.urlFor(NetConfig.server(meta), meta.deviceId()), new Board.Cb() {
            public void onBoard(java.util.List<Board.Row> rows, Board.Row me, String problem) {
                boardRows = rows; boardMe = me; boardProblem = problem == null ? "" : problem;
                postInvalidate();
            }
        }); }
        float S2 = S(), M = S2 * 0.06f, w = W - 2 * M, y = S2 * 0.185f;
        final OnlineSession o = session();
        int st = o.state;
        boolean pick = st == OnlineSession.IDLE || st == OnlineSession.DEAD;
        // the card is only as tall as what it holds: no empty band under a card with no button
        boolean actionRow = (st == OnlineSession.WAITING && o.host) || st == OnlineSession.CONNECTING
                || (st == OnlineSession.READY && o.host && o.peerReady) || st == OnlineSession.PLAYING;
        boolean hostWaiting = st == OnlineSession.WAITING && o.host;
        boolean hostStalled = st == OnlineSession.READY && o.host && !o.peerReady && o.peerSetupStalled();
        boolean guestStalled = !o.host && st == OnlineSession.WAITING && o.hostMissing();
        float h = (pick || (!actionRow && !hostStalled && !guestStalled)) ? S2 * 0.40f
                : (hostWaiting || hostStalled || guestStalled) ? S2 * 0.58f : S2 * 0.52f;
        card(M, y, w, h, CARD);

        line("بين أي هاتفين في العالم · عبر خادم مجاني", W / 2, y + S2 * 0.070f, w * 0.90f, S2 * 0.034f, MUTED, Paint.Align.CENTER);
        int stc = (st == OnlineSession.DEAD) ? CANDY : (st == OnlineSession.READY || st == OnlineSession.PLAYING) ? TEAL : GOLD;
        line(o.statusText(), W / 2, y + S2 * 0.138f, w * 0.90f, S2 * 0.038f, stc, Paint.Align.CENTER);

        boolean codeShown = !o.roomCode.isEmpty() && !pick && st != OnlineSession.DEAD;
        if (codeShown) {
            line(o.host ? "كود الغرفة — اضغطه لتشاركه" : "الغرفة اللي انضميت إلها", W / 2, y + S2 * 0.205f, w * 0.8f, S2 * 0.027f, MUTED, Paint.Align.CENTER);
            float cw2 = S2 * 0.34f, ch2 = S2 * 0.092f;
            sticker(W / 2 - cw2 / 2, y + S2 * 0.222f, cw2, ch2, 0xFFFFF1CE, ch2 * 0.30f);
            num(o.roomCode, W / 2, y + S2 * 0.222f + ch2 * 0.74f, ch2 * 0.60f, INK, Paint.Align.CENTER);
            final String codeToShare = o.roomCode;
            btns.add(new Btn(new RectF(W / 2 - cw2 / 2, y + S2 * 0.222f, W / 2 + cw2 / 2, y + S2 * 0.222f + ch2), new Runnable() {
                public void run() {
                    if (getContext() instanceof MainActivity) ((MainActivity) getContext()).shareRoomCode(codeToShare);
                }
            }));
            if (!o.peerName.isEmpty()) {
                line("الخصم: " + o.peerName, W / 2, y + S2 * 0.345f, w * 0.80f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            }
        }

        if (pick) {
            // one hint, and it always agrees with the state line above it
            String hint = st == OnlineSession.DEAD
                    ? "تأكد من الكود وجرّب مرة تانية، أو أنشئ غرفة جديدة"
                    : "صاحبك لازم يكون عنده نفس نسخة اللعبة";
            line(hint, W / 2, y + h - S2 * 0.175f, w * 0.84f, S2 * 0.028f, MUTED, Paint.Align.CENTER);
        }

        // the action row sits on the card's bottom edge, so nothing can ever be drawn on top of it
        float bh = S2 * 0.095f, bw = w * 0.40f;
        float ry = y + h - bh - S2 * 0.028f;
        if (pick) {
            button("إنشاء غرفة", W / 2 - bw - S2 * 0.012f, ry, bw, bh, BLUE, new Runnable() {
                public void run() { click(new Runnable() { public void run() { startHosting(); } }); }
            });
            button("الانضمام بكود", W / 2 + S2 * 0.012f, ry, bw, bh, PURPLE, new Runnable() {
                public void run() { click(new Runnable() { public void run() {
                    if (getContext() instanceof MainActivity) ((MainActivity) getContext()).promptRoomCode(GameView.this);
                } }); }
            });
        } else if (st == OnlineSession.WAITING && o.host) {
            line("خصمك يفتح اللعبة ويختار «الانضمام بكود» ثم يكتب الكود", W / 2, ry - S2 * 0.034f, w * 0.86f, S2 * 0.025f, MUTED, Paint.Align.CENTER);
            button("إلغاء الغرفة", W / 2 - bw / 2, ry, bw, bh, CARD2, new Runnable() {
                public void run() { click(new Runnable() { public void run() { if (net != null) net.leave(); } }); }
            });
        } else if (!o.host && st == OnlineSession.WAITING && o.roomGone()) {
            line("الغرفة انتهت على الخادم. اطلب من صاحبك كود جديد.", W / 2, ry - S2 * 0.034f, w * 0.88f, S2 * 0.025f, CANDY, Paint.Align.CENTER);
        } else if (!o.host && st == OnlineSession.WAITING && o.hostMissing()) {
            line("صاحب الغرفة مش موصول هلق — بنستناه يرجع، الغرفة محفوظة دقيقة ونص.", W / 2, ry - S2 * 0.034f, w * 0.88f, S2 * 0.025f, GOLD, Paint.Align.CENTER);
        } else if (st == OnlineSession.CONNECTING) {
            line("لحظة...", W / 2, ry + bh * 0.60f, w * 0.6f, S2 * 0.030f, MUTED, Paint.Align.CENTER);
        } else if (st == OnlineSession.READY && o.host && !o.peerReady && o.peerSetupStalled()) {
            // the guest is in the room but never sent its team: say why, in the hint slot, never
            // on top of the peer line above it
            line("الخصم ما جهّز فريقه. تأكد إنه نفس نسخة اللعبة عند الاتنين.", W / 2, ry - S2 * 0.034f, w * 0.88f, S2 * 0.025f, CANDY, Paint.Align.CENTER);
        } else if (st == OnlineSession.READY && o.host && o.peerReady) {
            button("بدء المباراة ⚽", W / 2 - w * 0.31f, ry, w * 0.62f, bh, ACCENT, new Runnable() {
                public void run() { click(new Runnable() { public void run() { startOnlineMatch(); } }); }
            });
        } else if (st == OnlineSession.PLAYING) {
            button("رجوع للمباراة", W / 2 - w * 0.31f, ry, w * 0.62f, bh, ACCENT, go(S_MATCH));
        }

        // the bottom row: the gear, then two actions, each in its own slot of the width that is
        // left. Slots are fractions of that width, so no screen size and no label length can
        // push one button into another.
        // the bottom row is the gear and one action. Back is the arrow at the top corner, so the
        // row has two slots, both sized as a share of the width that is left: never stretched to
        // the edge, and never able to collide whatever the screen or the label.
        float bh2 = S2 * 0.085f, by2 = H - S2 * 0.132f;
        float gearW = S2 * 0.062f, gearGap = S2 * 0.014f;
        float rowX = M + gearW + gearGap;
        float rowW = Math.max(S2 * 0.20f, W - rowX - M);
        float boardW = rowW * 0.34f, leagueW = rowW * 0.30f;
        button("⚙", M, by2 + (bh2 - gearW) / 2f, gearW, gearW, CARD2, new Runnable() {
            public void run() { click(new Runnable() { public void run() {
                if (getContext() instanceof MainActivity) ((MainActivity) getContext()).promptServerUrl(GameView.this);
            } }); }
        });
        // a small line under the card: which relay this phone is talking to, whether the socket is
        // open, and the last thing the relay said. It turns "nothing happened" into a visible fact.
        String relay = NetConfig.server(meta).replace("wss://", "").replace("ws://", "").replace("/ws", "");
        String diag = relay + " · " + (o.socketOpen() ? "متصل" : "منقطع")
                + (o.lastServerLine.isEmpty() ? "" : " · " + o.lastServerLine);
        float dh = S2 * 0.062f, dy = y + h + S2 * 0.018f;
        p.setColor(0xE6141B22);
        c.drawRoundRect(new android.graphics.RectF(M, dy, W - M, dy + dh), dh * 0.30f, dh * 0.30f, p);
        line(diag, W / 2, dy + dh * 0.70f, w * 0.94f, S2 * 0.030f, 0xFFEAF2FF, Paint.Align.CENTER);

        button("لوحة الصدارة", rowX, by2, boardW, bh2, CARD2, new Runnable() {
            public void run() { click(new Runnable() { public void run() { openBoard(); } }); }
        });
        button("الدوري", rowX + boardW + rowW * 0.06f, by2, leagueW, bh2, ACCENT, new Runnable() {
            public void run() { click(new Runnable() { public void run() { openWeek(); } }); }
        });
    }

    // ---------------- STATS ----------------
    void drawStats() {
        bg(); header("الإحصاءات");
        float S2 = S(), M = S2 * 0.045f, fw = W - 2 * M;
        int chals = 0; for (int i = 0; i < Meta.CHALS.length; i++) if (meta.chalDone(i)) chals++;
        int mp = meta.matchesPlayed(), w = meta.wins();
        // scoreboard: the four numbers that define a season, in scoreboard figures
        float by = S2 * 0.205f, bh = S2 * 0.250f;
        card(M, by, fw, bh);
        String[] big = {String.valueOf(mp), String.valueOf(w), String.valueOf(meta.losses()), String.valueOf(meta.goalsTotal())};
        String[] bl = {"مباريات", "انتصارات", "خسائر", "أهداف"};
        float colW = fw / 4f;
        for (int i = 0; i < 4; i++) {
            float cx = M + fw - colW * (i + 0.5f);
            num(big[i], cx, by + bh * 0.62f, bh * 0.52f, i == 1 ? CRIMSON : TEXT, Paint.Align.CENTER);
            line(bl[i], cx, by + bh * 0.86f, colW * 0.8f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            if (i < 3) { p.setColor(0x1A000000); c.drawRect(cx - colW * 0.5f, by + bh * 0.24f, cx - colW * 0.5f + Math.max(1f, S2 * 0.0015f), by + bh * 0.76f, p); }
        }
        // the rest as a table, one row each
        String[][] rows = {
            {String.valueOf(meta.trophies()), "كؤوس القوة"},
            {String.valueOf(meta.leagueTitles()), "ألقاب الدوري"},
            {chals + " / " + Meta.CHALS.length, "التحديات المنجزة"},
            {String.valueOf(meta.coins()), "العملات"},
            {mp > 0 ? Math.round(100f * w / mp) + "%" : "0%", "نسبة الفوز"},
        };
        float ty = by + bh + S2 * 0.030f, rh = S2 * 0.066f, gap = S2 * 0.007f;
        for (int i = 0; i < rows.length; i++) {
            float ry = ty + i * (rh + gap);
            rf.set(M, ry, M + fw, ry + rh); p.setShader(null); p.setColor(i % 2 == 0 ? SAND : SAND2); c.drawRect(rf, p);
            line(rows[i][1], M + fw - S2 * 0.035f, ry + rh * 0.64f, fw * 0.5f, S2 * 0.026f, TEXT, Paint.Align.RIGHT);
            num(rows[i][0], M + S2 * 0.045f, ry + rh * 0.68f, rh * 0.50f, CRIMSON, Paint.Align.LEFT);
        }
        line("كل الأرقام من مبارياتك المحفوظة على هذا الجهاز", W / 2, H - S2 * 0.045f, W * 0.7f, S2 * 0.026f, CHALK_D, Paint.Align.CENTER);
    }

    // ---------------- RESULT ----------------
    void drawResult() {
        bg(); Meta.Result r = result; if (r == null) return;
        for (Part q : parts) { p.setColor(q.c); c.drawRect(q.x, q.y, q.x + q.size, q.y + q.size * 0.6f, p); }
        float S2 = S(), g = S2 * 0.020f;
        float cw = W * 0.74f, ch = S2 * (isOnlineMatch ? 0.62f : 0.86f), cx = (W - cw) / 2, cy = (H - ch) / 2;
        sticker(cx, cy, cw, ch, PAPER, S2 * 0.040f);
        // ribbon: which match this was
        String tag = isOnlineMatch ? "أونلاين · " + onlineHome + " ضد " + onlineAway : mode == 1 ? "تحدّي · " + Meta.CHALS[chalIdx].name : mode == 3 ? "دوري النجوم · الجولة " + meta.lgRound() : mode == 2 ? "كأس القوى" : "المسيرة · " + Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        float ribW = cw * 0.42f, ribH = S2 * 0.050f;
        if (!isOnlineMatch) { // the online tag is long, so it sits inside the card instead of on a ribbon
            sticker(cx + cw - ribW - S2 * 0.030f, cy - ribH * 0.42f, ribW, ribH, GOLD, ribH * 0.46f);
            line(tag, cx + cw - S2 * 0.030f - ribW / 2, cy + ribH * 0.16f, ribW * 0.90f, ribH * 0.60f, INK, Paint.Align.CENTER);
        }
        // verdict
        String t = r.win ? "فوز" : r.draw ? "تعادل" : "خسارة";
        int tc = r.win ? TEAL : r.draw ? MUTED : CANDY;
        tp.setTypeface(tHead); tp.setTextAlign(Paint.Align.CENTER); tp.setShader(null);
        tp.setTextSize(S2 * 0.105f);
        tp.setColor(0x33100521); c.drawText(t, cx + cw / 2 + S2 * 0.004f, cy + S2 * 0.118f, tp);
        tp.setColor(tc); c.drawText(t, cx + cw / 2, cy + S2 * 0.112f, tp); tp.setTypeface(tBody);
        for (int i = 0; i < 3; i++) {
            int lit = r.win ? 3 : (r.draw ? 2 : (r.goalsFor > 0 ? 1 : 0));
            star(cx + cw / 2 + (i - 1) * S2 * 0.042f, cy + S2 * 0.168f, S2 * 0.017f, i < lit ? GOLD : 0xFFCFC5D6);
        }
        // score pill
        float sw = cw * 0.30f, sh = S2 * 0.098f;
        sticker(cx + (cw - sw) / 2, cy + S2 * 0.200f, sw, sh, 0xFFFFF1CE, sh * 0.26f);
        num(r.goalsFor + " - " + r.goalsAgainst, cx + cw / 2, cy + S2 * 0.200f + sh * 0.76f, sh * 0.74f, INK, Paint.Align.CENTER);
        // three stat stickers (an online friendly has none of these counters, so it shows none)
        float sy2 = cy + S2 * 0.345f, sh2 = S2 * 0.098f, scw = cw * 0.26f, sgap = cw * 0.035f;
        if (isOnlineMatch) {
            line(tag, cx + cw / 2, cy + S2 * 0.338f, cw * 0.86f, S2 * 0.030f, TEAL, Paint.Align.CENTER);
            float yy0 = cy + S2 * 0.392f;
            if (r.extra != null) { line(r.extra, cx + cw / 2, yy0, cw * 0.84f, S2 * 0.026f, MUTED, Paint.Align.CENTER); }
            // what the match was worth: the relay pays both phones the same, or nothing at all
            if (net != null && (net.pointsKnown || !net.pointsNote.isEmpty())) {
                String pt = net.pointsText();
                int col = net.pointsKnown ? (net.pointsDelta > 0 ? TEAL : net.pointsDelta < 0 ? CANDY : MUTED) : MUTED;
                line("النقاط " + pt, cx + cw / 2, yy0 + S2 * 0.048f, cw * 0.84f, S2 * 0.030f, col, Paint.Align.CENTER);
            }
            drawResultButtons(r, cx, cw, cy, ch, g);
            return;
        }
        String[][] st = {{r.shotsFor + " - " + r.shotsAgainst, "التسديدات"}, {r.possFor + "%", "الاستحواذ"}, {r.savesFor + " - " + r.savesAgainst, "التصديات"}};
        for (int i = 0; i < 3; i++) {
            float sx = cx + cw / 2 - scw / 2 + (i - 1) * (scw + sgap);
            sticker(sx, sy2, scw, sh2, PAPER2, sh2 * 0.24f);
            num(st[i][0], sx + scw / 2, sy2 + sh2 * 0.48f, sh2 * 0.40f, INK, Paint.Align.CENTER);
            line(st[i][1], sx + scw / 2, sy2 + sh2 * 0.82f, scw * 0.86f, sh2 * 0.20f, MUTED, Paint.Align.CENTER);
        }
        // rewards
        float ry = sy2 + sh2 + S2 * 0.052f, rh2 = S2 * 0.062f, rw2 = cw * 0.24f;
        float rx1 = cx + cw / 2 - rw2 - S2 * 0.008f, rx2 = cx + cw / 2 + S2 * 0.008f;
        sticker(rx1, ry, rw2, rh2, CANDY, rh2 * 0.46f);
        icon(5, rx1 + rw2 * 0.22f, ry + rh2 * 0.5f, rh2 * 0.26f, 0xFFFFF6E3);
        line("الكؤوس " + (r.trophyDelta >= 0 ? "+" : "") + r.trophyDelta, rx1 + rw2 * 0.86f, ry + rh2 * 0.68f, rw2 * 0.62f, rh2 * 0.50f, 0xFFFFF6E3, Paint.Align.RIGHT);
        sticker(rx2, ry, rw2, rh2, GOLD, rh2 * 0.46f);
        p.setColor(0xFFFFF6E3); c.drawCircle(rx2 + rw2 * 0.20f, ry + rh2 * 0.5f, rh2 * 0.22f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, rh2 * 0.05f)); p.setColor(0xFFB98A12); c.drawCircle(rx2 + rw2 * 0.20f, ry + rh2 * 0.5f, rh2 * 0.22f, p); p.setStyle(Paint.Style.FILL);
        line("العملات +" + r.coins, rx2 + rw2 * 0.86f, ry + rh2 * 0.68f, rw2 * 0.62f, rh2 * 0.50f, INK, Paint.Align.RIGHT);
        // notes
        float yy = ry + rh2 + S2 * 0.030f;
        if (r.extra != null) { line(r.extra, cx + cw / 2, yy, cw * 0.80f, S2 * 0.028f, TEAL, Paint.Align.CENTER); yy += S2 * 0.034f; }
        if (mode == 1 && r.chestCards == null) { line(r.win ? "أنجزت التحدي" : "حاول مجدداً", cx + cw / 2, yy, cw * 0.70f, S2 * 0.026f, r.win ? TEAL : MUTED, Paint.Align.CENTER); yy += S2 * 0.034f; }
        if (r.chestCards != null) {
            String[] tier = {"صندوق برونزي", "صندوق فضي", "صندوق ذهبي"};
            int[] cnt = new int[Meta.CHARS.length]; for (int x : r.chestChars) cnt[x]++;
            StringBuilder sb = new StringBuilder(tier[r.chestTier]);
            for (int i = 0; i < cnt.length; i++) if (cnt[i] > 0) sb.append(" · ").append(Meta.CHARS[i].name).append(" ×").append(cnt[i]);
            line(sb.toString(), cx + cw / 2, yy, cw * 0.86f, S2 * 0.024f, MUTED, Paint.Align.CENTER); yy += S2 * 0.032f;
            if (r.unlockedNext && mode == 0) { line("فتحتَ الخصم التالي", cx + cw / 2, yy, cw * 0.70f, S2 * 0.026f, TEAL, Paint.Align.CENTER); yy += S2 * 0.032f; }
        }
        // buttons
        float bh = S2 * 0.090f, bw = (cw - 2 * g - 2 * (S2 * 0.035f)) / 3f, by = cy + ch - S2 * 0.046f - bh;
        float bx = cx + S2 * 0.035f;
        boolean hasNext = (mode == 3 && !meta.lgOver()) || (mode != 2 && mode != 3 && r.win && ((mode == 0 && oppIdx < Meta.LADDER.length - 1) || (mode == 1 && chalIdx < Meta.CHALS.length - 1)));
        if (hasNext) {
            button("التالي", bx, by, bw, bh, TEAL, new Runnable() { public void run() { click(new Runnable() { public void run() { if (mode == 1) startChallenge(chalIdx + 1); else if (mode == 3) startLeagueMatch(); else startMatch(oppIdx + 1); } }); } });
            button("إعادة", bx + bw + g, by, bw, bh, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { restart(); } }); } });
            button("القائمة", bx + 2 * (bw + g), by, bw, bh, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } });
        } else {
            button(mode == 2 ? "الكأس" : mode == 3 ? "الدوري" : "إعادة", bx, by, bw, bh, GOLD, new Runnable() { public void run() { click(new Runnable() { public void run() { if (mode == 2) screen = S_CUP; else if (mode == 3) screen = S_LEAGUE; else restart(); } }); } });
            button("المسيرة", bx + bw + g, by, bw, bh, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = mode == 1 ? S_CHALS : mode == 3 ? S_LEAGUE : S_LADDER; } }); } });
            button("القائمة", bx + 2 * (bw + g), by, bw, bh, PAPER2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } });
        }
    }

    // ---------------- INPUT ----------------
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); live = this; }
    @Override protected void onDetachedFromWindow() { if (live == this) live = null; super.onDetachedFromWindow(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (screen == S_SPLASH) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                screen = meta.onboarded() ? S_MENU : S_WELCOME;
                postInvalidate();
            }
            return true;
        }
        int act = e.getActionMasked(); int idx = e.getActionIndex(); int id = e.getPointerId(idx);
        float x = e.getX(idx), y = e.getY(idx);
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) down(id, x, y);
        else if (act == MotionEvent.ACTION_MOVE) { for (int i = 0; i < e.getPointerCount(); i++) move(e.getPointerId(i), e.getX(i), e.getY(i)); }
        else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_POINTER_UP || act == MotionEvent.ACTION_CANCEL) up(id, x, y);
        return true;
    }
    boolean hitButtons(float x, float y) {
        for (int i = liveBtns.size() - 1; i >= 0; i--) { Btn b = liveBtns.get(i); if (b.r.contains(x, y)) { b.a.run(); return true; } }
        return false;
    }
    void drainEvents() {
        if (isOnlineMatch) {
            // the session owns the event queue online: it plays them locally and forwards them,
            // so touching them here would double every sound on the host
            if (guestSide()) sim.events.clear();
            return;
        }
        for (Sim.Ev ev : sim.events) handleEvent(ev);
    }
    void down(int id, float x, float y) {
        if (screen != S_MATCH) { hitButtons(x, y); return; }
        if (sim != null && !paused && replaying(sim)) { sim.pause = Math.min(sim.pause, 0.7f); rep = null; return; }
        if (paused) { hitButtons(x, y); return; }
        if (sim == null || sim.over) return;
        if (hitButtons(x, y)) return; // pause button
        int pw = hitPower(x, y);
        if (pw >= 0) { if (aPower(pw)) { sfx.play(Sfx.CLICK); buzz(40); } drainEvents(); return; }
        if (diveOn && sim.active != null && sim.active.isKeeper() && Math.hypot(x - lbX(), y - lbY()) > lbR() * 1.25f && Math.hypot(x - bigX(), y - bigY()) > bigR() * 1.15f && Math.hypot(x - smX(), y - smY()) > smR() * 1.25f) {
            int dir = Math.hypot(x - dvx[1], y - dvy[1]) < Math.hypot(x - dvx[0], y - dvy[0]) ? 1 : -1;
            if (aDive(dir)) buzz(60); drainEvents(); return;
        }
        if (Math.hypot(x - lbX(), y - lbY()) < lbR() * 1.25f) {
            if (hasBall(sim)) { chargeId = id; charging = true; chargeT = 0; chargeLob = true; }
            return;
        }
        if (Math.hypot(x - bigX(), y - bigY()) < bigR() * 1.15f) {
            if (hasBall(sim)) { chargeId = id; charging = true; chargeT = 0; chargeLob = false; }
            else if (sim.active != null && sim.active.isKeeper() && sim.keeperMode == 2) { if (aDive(0)) buzz(60); drainEvents(); }
            else { if (aTackle()) buzz(60); drainEvents(); }
            return;
        }
        if (Math.hypot(x - smX(), y - smY()) < smR() * 1.25f) {
            if (hasBall(sim)) { if (aPass(wjx(), wjy())) buzz(30); }
            else { aSwitch(); buzz(20); }
            drainEvents(); return;
        }
        if (Math.hypot(x - drX(), y - drY()) < drR() * 1.2f) {
            if (aDribble()) { sfx.play(Sfx.CLICK); buzz(40); }
            drainEvents(); return;
        }
        if (x < W * 0.45f && joyId == -1) { joyId = id; joyOx = x; joyOy = y; joyX = joyY = 0; sim.moveX = sim.moveY = 0; }
    }
    float wjx() { return joyX * r3.rX + (-joyY) * r3.hfX; } float wjy() { return joyX * r3.rZ + (-joyY) * r3.hfZ; }
    void applyJoy() {
        if (sim == null) return;
        if (joyId == -1) { sim.moveX = sim.moveY = 0; if (guestSide() && net != null) net.setStick(0, 0); return; }
        float jm = (float) Math.hypot(joyX, joyY), bst = Math.min(1.25f, 1f + 0.25f / Math.max(jm, 0.3f));
        sim.moveX = wjx() * bst; sim.moveY = wjy() * bst;
        if (guestSide() && net != null) net.setStick(sim.moveX, sim.moveY);
    }
    void move(int id, float x, float y) {
        if (screen != S_MATCH || sim == null) return;
        if (id == joyId) {
            float dx = x - joyOx, dy = y - joyOy; float m = (float) Math.hypot(dx, dy); float R = joyR() * 0.8f;
            if (m > R) { dx = dx / m * R; dy = dy / m * R; }
            joyX = dx / R; joyY = dy / R; applyJoy();
        }
    }
    void up(int id, float x, float y) {
        if (id == joyId) { joyId = -1; joyX = joyY = 0; if (sim != null) { sim.moveX = sim.moveY = 0; } }
        if (id == chargeId) {
            chargeId = -1;
            if (charging && screen == S_MATCH && sim != null && !sim.over && hasBall(sim) && chargeT > 0.05f) {
                float aim = Math.hypot(joyX, joyY) > 0.3f ? Sim.clamp(wjy(), -1f, 1f) : 0f;
                if (chargeLob ? aLob(Sim.clamp(chargeT / 0.45f, 0.35f, 1f), aim) : aShoot(Sim.clamp(chargeT / 0.45f, 0.3f, 1f), aim)) buzz(50);
                drainEvents();
            }
            charging = false; chargeLob = false;
        }
    }
    // ---------------- lifecycle ----------------
    public void onPause2() { if (screen == S_MATCH && sim != null && !sim.over) paused = true; }

    /**
     * Keeps the online session alive while the app is in the background: the screen is not drawn,
     * so nothing would drain the socket, answer the relay or retry a dropped connection. Cheap:
     * one tick every tenth of a second, no drawing.
     */
    public void netTickAway() { if (net != null) net.tick(0.25f); }

    /** A room that is open or being played keeps the process in the foreground. */
    void keepRoomAlive() {
        boolean want = net != null && (net.state == OnlineSession.WAITING || net.state == OnlineSession.READY
                || net.state == OnlineSession.PLAYING || net.state == OnlineSession.CONNECTING);
        if (want == keepingRoom) return;
        keepingRoom = want;
        if (want) NetKeepService.open(getContext()); else NetKeepService.close(getContext());
    }
}

