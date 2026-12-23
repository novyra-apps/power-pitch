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
    static final int S_MENU = 0, S_LADDER = 1, S_SQUAD = 2, S_MISSIONS = 3, S_SETTINGS = 4, S_MATCH = 5, S_RESULT = 6, S_CHALS = 7, S_TUT = 8, S_CUP = 9, S_LEAGUE = 10, S_STATS = 11, S_WELCOME = 12;

    final Meta meta; final Sfx sfx; final Vibrator vib;
    int screen = S_MENU, tab = 0, selChar = 0; int oppIdx = 0;
    int mode = 0, chalIdx = 0; // 0 = ladder match, 1 = challenge
    Sim sim; Meta.Result result; long lastNs; float acc; float anim;
    boolean paused, tutorial; int tutPage; String toast = ""; float toastT;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    Typeface tNum, tHead, tBody;
    final RectF rf = new RectF(); final Path path = new Path();
    static class Btn { RectF r; Runnable a; Btn(RectF r, Runnable a) { this.r = r; this.a = a; } }
    List<Btn> btns = new ArrayList<Btn>(), liveBtns = new ArrayList<Btn>();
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

    public GameView(Context c, Meta m, Sfx s) {
        super(c); meta = m; sfx = s; vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        try {
            tNum = Typeface.createFromAsset(c.getAssets(), "fonts/BebasNeue-Regular.ttf");
            tHead = Typeface.createFromAsset(c.getAssets(), "fonts/Almarai-ExtraBold.ttf");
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
    static final int PITCH = 0xFF176B37, PITCH_L = 0xFF1C7B40, PITCH_D = 0xFF0F4A26;
    static final int SAND = 0xFFF1EADA, SAND2 = 0xFFE3DAC4, CRIMSON = 0xFFC0392B;
    static final int CHALK = 0xFFF7F9F2, CHALK_D = 0xCCF7F9F2, CHALK_X = 0x55F7F9F2;
    static final int INK = 0xFF12241A, CARD = SAND, CARD2 = SAND2, EDGE = 0x33000000, MUTED = 0xFF6E6F5F, TEXT = 0xFF16241A;
    static final int ACCENT = CRIMSON, ACCENT_SOFT = 0x22C0392B, DANGER = 0xFFA82C1F, COIN = 0xFFD8A227;
    static final int GREEN = ACCENT, GREEN_HI = ACCENT, GOLD = ACCENT, BLUE = ACCENT, ORANGE = ACCENT, PURPLE = ACCENT, RED = DANGER;
    static final float RAD = 12f;
    void card(float x, float y, float w, float h) { card(x, y, w, h, CARD); }
    void card(float x, float y, float w, float h, int col) {
        rf.set(x, y, x + w, y + h); p.setShader(null); p.setColor(col); c.drawRoundRect(rf, RAD, RAD, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, H * 0.0011f)); p.setColor(EDGE); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL);
    }
    /** One line of text, shrunk to fit maxW so it can never spill out of its box. */
    void line(String t2, float x, float y, float maxW, float size, int col, Paint.Align al) {
        tp.setShader(null); tp.setTextSize(size); float w = tp.measureText(t2); if (w > maxW && w > 0) size = size * maxW / w;
        text(t2, x, y, size, col, al);
    }
    void text(String s, float x, float y, float size, int color, Paint.Align al) { tp.setTextSize(size); tp.setColor(color); tp.setTextAlign(al); tp.setShader(null); c.drawText(s, x, y, tp); }
    /** Scoreboard numerals: condensed heavy, for scores, minutes and standings. */
    void num(String s, float x, float y, float size, int color, Paint.Align al) { tp.setTypeface(tNum); text(s, x, y, size, color, al); tp.setTypeface(tBody); }
    void numLine(String s, float x, float y, float maxW, float size, int color, Paint.Align al) { tp.setTypeface(tNum); line(s, x, y, maxW, size, color, al); tp.setTypeface(tBody); }
    /** Display headings. */
    void head(String s, float x, float y, float maxW, float size, int color, Paint.Align al) { tp.setTypeface(tHead); line(s, x, y, maxW, size, color, al); tp.setTypeface(tBody); }
    Canvas c;
    float fit(String s, float maxW, float size) { tp.setTextSize(size); float w = tp.measureText(s); return w > maxW ? size * maxW / w : size; }
    void button(String label, float x, float y, float w, float h, int col, Runnable a) {
        float r = Math.min(RAD, h * 0.34f);
        rf.set(x, y, x + w, y + h);
        p.setShader(null); p.setColor(col); c.drawRoundRect(rf, r, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, h * 0.022f)); p.setColor(EDGE); c.drawRoundRect(rf, r, r, p); p.setStyle(Paint.Style.FILL);
        int tcol = (col == ACCENT) ? CHALK : TEXT;
        if (label.length() > 0) line(label, x + w / 2, y + h / 2 + h * 0.17f, w * 0.84f, h * 0.42f, tcol, Paint.Align.CENTER);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
    }
    int lighten(int col, float f) { int r = Math.min(255, (int) (((col >> 16) & 255) * f)), g = Math.min(255, (int) (((col >> 8) & 255) * f)), b = Math.min(255, (int) ((col & 255) * f)); return 0xFF000000 | r << 16 | g << 8 | b; }
    int dark(int col, float f) { return 0xFF000000 | ((int) (((col >> 16) & 255) * f) << 16) | ((int) (((col >> 8) & 255) * f) << 8) | (int) ((col & 255) * f); }
    void panel(float x, float y, float w, float h, int col) { rf.set(x, y, x + w, y + h); p.setShader(null); p.setColor(col); c.drawRoundRect(rf, h * 0.12f, h * 0.12f, p); }
    void bg() {
        p.setShader(null); p.setColor(PITCH); c.drawRect(0, 0, W, H, p);
        p.setColor(PITCH_L); int n = 10; float sh = H / (float) n;
        for (int i = 0; i < n; i += 2) c.drawRect(0, i * sh, W, (i + 1) * sh, p);
        p.setShader(new RadialGradient(W / 2f, H * 0.5f, Math.max(W, H) * 0.72f, 0x00000000, 0x55000000, Shader.TileMode.CLAMP));
        p.setColor(0xFFFFFFFF); c.drawRect(0, 0, W, H, p); p.setShader(null);
    }
    void header(String title) {
        float S2 = S(), bh = S2 * 0.115f, by = S2 * 0.045f, bcx = S2 * 0.045f + bh * 0.5f, bcy = by + bh * 0.5f;
        p.setShader(null); p.setColor(0x00000000); c.drawCircle(bcx, bcy, bh * 0.5f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, H * 0.0022f)); p.setColor(CHALK); c.drawCircle(bcx, bcy, bh * 0.5f, p); p.setStyle(Paint.Style.FILL);
        path.reset(); path.moveTo(bcx + bh * 0.12f, bcy - bh * 0.17f); path.lineTo(bcx - bh * 0.10f, bcy); path.lineTo(bcx + bh * 0.12f, bcy + bh * 0.17f); path.close();
        p.setColor(CHALK); c.drawPath(path, p);
        btns.add(new Btn(new RectF(S2 * 0.045f, by, S2 * 0.045f + bh * 1.4f, by + bh), new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } }));
        head(title, S2 * 0.045f + bh * 1.55f, by + bh * 0.70f, S2 * 0.55f, S2 * 0.055f, CHALK, Paint.Align.LEFT);
        currency();
    }
    void currency() {
        float S2 = S(); float pw = S2 * 0.40f, ph = S2 * 0.085f, px = W - S2 * 0.05f - pw, py = S2 * 0.04f;
        rf.set(px, py, px + pw, py + ph); p.setShader(null); p.setColor(CARD); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, H * 0.0016f)); p.setColor(EDGE); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p); p.setStyle(Paint.Style.FILL);
        p.setColor(COIN); c.drawCircle(px + ph * 0.42f, py + ph * 0.5f, ph * 0.24f, p);
        p.setColor(0x66A87A16); c.drawCircle(px + ph * 0.42f, py + ph * 0.5f, ph * 0.10f, p);
        line(String.valueOf(meta.coins()), px + pw * 0.23f, py + ph * 0.66f, pw * 0.26f, ph * 0.46f, TEXT, Paint.Align.LEFT);
        p.setColor(0x22000000); c.drawRect(px + pw * 0.52f, py + ph * 0.24f, px + pw * 0.525f, py + ph * 0.76f, p);
        icon(5, px + pw * 0.65f, py + ph * 0.5f, ph * 0.21f, MUTED);
        line(String.valueOf(meta.trophies()), px + pw * 0.95f, py + ph * 0.66f, pw * 0.24f, ph * 0.46f, TEXT, Paint.Align.RIGHT);
    }
    @Override protected void onDraw(Canvas canvas) {
        c = canvas; W = getWidth(); H = getHeight();
        long now = System.nanoTime(); float dt = Math.min(0.05f, (now - lastNs) / 1e9f); lastNs = now; anim += dt;
        btns = new ArrayList<Btn>();
        if (toastT > 0) toastT -= dt;
        for (int i = parts.size() - 1; i >= 0; i--) { Part q = parts.get(i); q.life -= dt; q.x += q.vx * dt; q.y += q.vy * dt; q.vy += (q.kind == 2 ? 500 : 120) * dt; if (q.life <= 0) parts.remove(i); }
        switch (screen) {
            case S_MENU: drawMenu(); break; case S_LADDER: drawLadder(); break; case S_SQUAD: drawSquad(); break;
            case S_MISSIONS: drawMissions(); break; case S_SETTINGS: drawSettings(); break; case S_CHALS: drawChals(); break;
            case S_TUT: drawTutScreen(); break; case S_CUP: drawCup(); break;
            case S_LEAGUE: drawLeague(); break; case S_STATS: drawStats(); break; case S_WELCOME: drawWelcome(); break;
            case S_MATCH: updateMatch(dt); drawMatch(); break; case S_RESULT: drawResult(); break;
        }
        if (toastT > 0) { float sz = fit(toast, W * 0.6f, S() * 0.075f); tp.setTextSize(sz); float tw = tp.measureText(toast) + 40; panel(W / 2 - tw / 2, H * 0.80f, tw, sz * 1.9f, 0xF2F1EADA); text(toast, W / 2, H * 0.80f + sz * 1.35f, sz, TEXT, Paint.Align.CENTER); }
        boolean inMatch = screen == S_MATCH; sfx.setTrack(inMatch ? 1 : 0); boolean cw = inMatch && !paused && !tutorial; if (cw != crowdOn) { crowdOn = cw; sfx.setCrowd(cw); }
        liveBtns = btns; invalidate();
    }

    // ---------------- MENU ----------------
    Sim menuSim; float menuAcc; boolean crowdOn;
    void menuWorld(float dt) {
        if (menuSim == null || menuSim.over || menuSim.time > 90f) { int o = rnd.nextInt(12); menuSim = meta.buildMatch(o, System.nanoTime()); menuSim.matchLen = 600f; menuSim.t[0].aiLevel = 6f; oppIdx = o; menuSim.moveX = menuSim.moveY = 0; }
        menuAcc += dt; int g2 = 0; while (menuAcc >= 1f / 60f && g2++ < 3) { menuAcc -= 1f / 60f; menuSim.step(1f / 60f); menuSim.events.clear(); }
        Sim keep = sim; sim = menuSim; try { drawWorld(menuSim); } finally { sim = keep; }
    }
    void drawMenu() {
        menuWorld(1f / 60f);
        p.setShader(null); p.setColor(0x66072011); c.drawRect(0, 0, W, H, p);
        float S2 = S(), M = S2 * 0.045f;
        float th = S2 * 0.072f, ty = S2 * 0.030f;
        crest(M + th * 0.52f, ty + th * 0.5f, th * 0.42f, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        head(meta.teamName(), M + th * 1.10f, ty + th * 0.70f, S2 * 0.34f, th * 0.52f, CHALK, Paint.Align.LEFT);
        currency();
        // featured fixture: the next match, set like a fixture in a programme
        final int nxt = Math.min(meta.ladderOpen(), Meta.LADDER.length - 1); Meta.Opp op = Meta.LADDER[nxt];
        float fx = M, fw = W - 2 * M, fy = S2 * 0.115f, fh = S2 * 0.190f;
        card(fx, fy, fw, fh);
        line("المباراة القادمة", fx + fw - S2 * 0.045f, fy + S2 * 0.045f, fw * 0.5f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
        float cr = S2 * 0.046f, cy2 = fy + S2 * 0.095f;
        crest(fx + fw * 0.84f, cy2, cr, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(fx + fw * 0.16f, cy2, cr, nxt % 6, op.color);
        line("أنت", fx + fw * 0.84f, cy2 + cr + S2 * 0.034f, fw * 0.26f, S2 * 0.026f, TEXT, Paint.Align.CENTER);
        line(op.name.replace(" (زعيم)", ""), fx + fw * 0.16f, cy2 + cr + S2 * 0.034f, fw * 0.30f, S2 * 0.026f, TEXT, Paint.Align.CENTER);
        num("VS", fx + fw * 0.50f, cy2 + S2 * 0.020f, S2 * 0.045f, CRIMSON, Paint.Align.CENTER);
        line("المرحلة " + (nxt + 1) + " من " + Meta.LADDER.length, fx + fw * 0.50f, cy2 + S2 * 0.060f, fw * 0.34f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
        button("العب", fx + fw - S2 * 0.42f, fy + fh + S2 * 0.022f, S2 * 0.42f, S2 * 0.088f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(nxt); } }); } });
        // modes as a fixture list, one row each - no tile grid
        String[] names = {"الدوري", "المسيرة", "الكأس", "التحديات", "الفريق", "الإحصاءات"};
        String[] subs = {"دوري النجوم · 8 فرق · 7 جولات", "سلّم الخصوم · 12 مرحلة", "كأس القوى · خروج المغلوب", "تحديات قصيرة بجوائز", "الاسم والطقم والشعار", "حصيلة مسيرتك"};
        Runnable[] acts = {go(S_LEAGUE), go(S_LADDER), go(S_CUP), go(S_CHALS), go(S_SQUAD), go(S_STATS)};
        int[] badges = {meta.lgOn() > 0 ? 1 : 0, 0, meta.cupStage() >= 0 ? 1 : 0, 0, 0, 0};
        float listY = S2 * 0.418f;
        float nbTop = H - M - S2 * 0.115f;
        float avail = nbTop - S2 * 0.014f - listY;
        float rowH = Math.min(S2 * 0.052f, avail / 6f - S2 * 0.008f);
        float gap = (avail - 6 * rowH) / 5f;
        for (int i = 0; i < 6; i++) {
            float ry = listY + i * (rowH + gap);
            rf.set(fx, ry, fx + fw, ry + rowH); p.setShader(null); p.setColor(i % 2 == 0 ? SAND : SAND2); c.drawRect(rf, p);
            float base = ry + rowH * 0.64f;
            num(String.valueOf(i + 1), fx + fw - S2 * 0.026f, base, Math.min(rowH * 0.66f, S2 * 0.046f), CRIMSON, Paint.Align.RIGHT);
            float nameRight = fx + fw - S2 * 0.082f;
            head(names[i], nameRight, base, fw * 0.30f, S2 * 0.032f, TEXT, Paint.Align.RIGHT);
            tp.setTextSize(S2 * 0.032f); tp.setFakeBoldText(true); float nw = tp.measureText(names[i]); tp.setFakeBoldText(false);
            float subRight = nameRight - nw - S2 * 0.026f;
            line(subs[i], subRight, base, Math.max(fw * 0.16f, subRight - (fx + S2 * 0.030f)), S2 * 0.020f, MUTED, Paint.Align.RIGHT);
            if (badges[i] > 0) { p.setColor(CRIMSON); c.drawCircle(fx + S2 * 0.016f, base - S2 * 0.006f, S2 * 0.007f, p); }
            btns.add(new Btn(new RectF(fx, ry, fx + fw, ry + rowH), acts[i]));
        }
        // bottom strip: missions, daily gift, settings
        float nbH = S2 * 0.115f, nbY = H - M - nbH, nw = (W - 2 * M) / 3f;
        rf.set(M, nbY, W - M, nbY + nbH); p.setColor(0xCC0F3D20); c.drawRect(rf, p);
        p.setColor(CHALK_X); c.drawRect(M, nbY, W - M, nbY + Math.max(2f, S2 * 0.002f), p);
        int open = 0; for (int i = 0; i < 3; i++) if (meta.missionDone(i) && !meta.missionClaimed(i)) open++;
        navItem("المهام", W - M - nw, nbY, nw, nbH, 7, open, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.ensureDay(Meta.today()); screen = S_MISSIONS; } }); } });
        navItem("هدية اليوم", W - M - 2 * nw, nbY, nw, nbH, 12, meta.giftReady() ? 1 : 0, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.claimGift()) { say("+" + meta.giftAmount() + " عملة"); sfx.play(Sfx.WIN); } else say("استلمت هدية اليوم"); } }); } });
        navItem("الإعدادات", M, nbY, nw, nbH, 8, 0, go(S_SETTINGS));
    }
    void navItem(String label, float x, float y, float w, float h, int ic, int badge, Runnable a) {
        float cx2 = x + w / 2f, iy = y + h * 0.38f, ir = h * 0.17f;
        icon(ic, cx2, iy, ir, CHALK_D);
        line(label, cx2, y + h * 0.80f, w * 0.86f, h * 0.20f, CHALK_D, Paint.Align.CENTER);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) { p.setColor(ACCENT); c.drawCircle(cx2 + ir * 1.5f, iy - ir * 0.8f, h * 0.09f, p); }
    }
    void tile(String label, float x, float y, float w, float h, int col, int ic, Runnable a, int badge) {
        card(x, y, w, h, col);
        float ir = h * 0.17f, ix = x + w - h * 0.44f;
        icon(ic, ix, y + h * 0.5f, ir, TEXT);
        line(label, x + w - h * 0.84f, y + h * 0.61f, w - h * 1.2f, h * 0.27f, TEXT, Paint.Align.RIGHT);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) { p.setColor(ACCENT); c.drawCircle(x + h * 0.22f, y + h * 0.26f, h * 0.075f, p); }
    }
    void pill(String label, float x, float y, float w, float h, int col, int ic, Runnable a, int badge) {
        rf.set(x, y, x + w, y + h); p.setShader(null); p.setColor(col); c.drawRoundRect(rf, h * 0.30f, h * 0.30f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, h * 0.025f)); p.setColor(0x2EFFFFFF); c.drawRoundRect(rf, h * 0.30f, h * 0.30f, p); p.setStyle(Paint.Style.FILL);
        icon(ic, x + h * 0.44f, y + h * 0.5f, h * 0.20f, 0xFFFFFFFF);
        line(label, x + w - h * 0.22f, y + h * 0.63f, w - h * 0.95f, h * 0.32f, 0xFFFFFFFF, Paint.Align.RIGHT);
        btns.add(new Btn(new RectF(x, y, x + w, y + h), a));
        if (badge > 0) { p.setColor(RED); c.drawCircle(x + w * 0.88f, y + h * 0.20f, h * 0.16f, p); text(String.valueOf(badge), x + w * 0.88f, y + h * 0.20f + h * 0.06f, h * 0.19f, 0xFFFFFFFF, Paint.Align.CENTER); }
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
        float listY = S2 * 0.215f, botY = H - S2 * 0.080f, gap = S2 * 0.008f;
        float rowH = Math.min(S2 * 0.072f, (botY - listY - (n - 1) * gap) / n);
        int doneCount = 0;
        for (int i = 0; i < n; i++) {
            final int ci = i; Meta.Chal k = Meta.CHALS[i]; boolean done = meta.chalDone(i); if (done) doneCount++;
            float ry = listY + i * (rowH + gap), base = ry + rowH * 0.63f;
            rf.set(M, ry, M + fw, ry + rowH); p.setShader(null); p.setColor(i % 2 == 0 ? SAND : SAND2); c.drawRect(rf, p);
            float rr = rowH * 0.29f, rcx = M + fw - S2 * 0.042f;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, rr * 0.13f)); p.setColor(done ? CRIMSON : PITCH_D);
            c.drawCircle(rcx, base - S2 * 0.008f, rr, p); p.setStyle(Paint.Style.FILL);
            num(done ? "✓" : String.valueOf(i + 1), rcx, base + rr * 0.22f, rr * 1.10f, done ? CRIMSON : TEXT, Paint.Align.CENTER);
            float nameRight = rcx - rr - S2 * 0.028f;
            head(k.name, nameRight, base, fw * 0.30f, S2 * 0.030f, TEXT, Paint.Align.RIGHT);
            tp.setTextSize(S2 * 0.030f); tp.setFakeBoldText(true); float nw = tp.measureText(k.name); tp.setFakeBoldText(false);
            float subRight = nameRight - nw - S2 * 0.026f;
            line(k.desc, subRight, base, Math.max(fw * 0.20f, subRight - (M + S2 * 0.150f)), S2 * 0.020f, MUTED, Paint.Align.RIGHT);
            p.setColor(COIN); c.drawCircle(M + S2 * 0.045f, base - S2 * 0.010f, S2 * 0.015f, p);
            num("+" + k.coins, M + S2 * 0.068f, base, S2 * 0.026f, COIN, Paint.Align.LEFT);
            btns.add(new Btn(new RectF(M, ry, M + fw, ry + rowH), new Runnable() { public void run() { click(new Runnable() { public void run() { startChallenge(ci); } }); } }));
        }
        line("أنجزت " + doneCount + " من " + n, W / 2, H - S2 * 0.042f, W * 0.6f, S2 * 0.028f, CHALK_D, Paint.Align.CENTER);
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
        float S2 = S(), M = S2 * 0.045f, tw = W - 2 * M, tx = M, rowH = S2 * 0.0435f, y0 = S2 * 0.170f;
        float tableH = rowH * 13 + S2 * 0.012f;
        card(tx, y0, tw, tableH, SAND);
        float nameR = tx + tw - S2 * 0.035f, cStyle = tx + tw * 0.30f, cState = tx + tw * 0.12f;
        line("الفريق", nameR, y0 + rowH * 0.68f, tw * 0.4f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
        line("الأسلوب", cStyle, y0 + rowH * 0.68f, tw * 0.2f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
        line("الحالة", cState, y0 + rowH * 0.68f, tw * 0.16f, S2 * 0.024f, MUTED, Paint.Align.CENTER);
        p.setColor(0x22000000); c.drawRect(tx + S2 * 0.02f, y0 + rowH * 0.84f, tx + tw - S2 * 0.02f, y0 + rowH * 0.84f + Math.max(1f, S2 * 0.0015f), p);
        for (int i = 0; i < Meta.LADDER.length; i++) {
            final int idx = i; Meta.Opp o = Meta.LADDER[i];
            boolean unlocked = i <= open, done = i < open, boss = o.boss > 0;
            float ry = y0 + rowH * (i + 1) + S2 * 0.005f;
            if (i == open) { rf.set(tx + S2 * 0.012f, ry, tx + tw - S2 * 0.012f, ry + rowH * 0.94f); p.setColor(0x22C0392B); c.drawRoundRect(rf, rowH * 0.3f, rowH * 0.3f, p); }
            p.setColor(unlocked ? o.color : 0xFFB9B3A1); c.drawCircle(tx + tw - S2 * 0.085f, ry + rowH * 0.5f, rowH * 0.26f, p);
            text(String.valueOf(i + 1), tx + tw - S2 * 0.085f, ry + rowH * 0.60f, rowH * 0.30f, 0xFFFFFFFF, Paint.Align.CENTER);
            line(o.name.replace(" (زعيم)", ""), tx + tw - S2 * 0.13f, ry + rowH * 0.60f, tw * 0.36f, S2 * 0.026f, unlocked ? TEXT : MUTED, Paint.Align.RIGHT);
            line(Meta.STYLE_NAMES[o.style] + " · " + Sim.Arena.of(i).name, cStyle, ry + rowH * 0.60f, tw * 0.22f, S2 * 0.021f, unlocked ? MUTED : 0xFF9A9584, Paint.Align.CENTER);
            String st = done ? "أُنجز" : (unlocked ? "العب" : (boss ? "زعيم" : "مقفل"));
            int stc = done ? ACCENT : (unlocked ? TEXT : (boss ? CRIMSON : 0xFF9A9584));
            line(st, cState, ry + rowH * 0.60f, tw * 0.14f, S2 * 0.022f, stc, Paint.Align.CENTER);
            if (unlocked) btns.add(new Btn(new RectF(tx, ry, tx + tw, ry + rowH * 0.94f), new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(idx); } }); } }));
        }
        float cy = y0 + tableH + S2 * 0.030f, ch = S2 * 0.105f;
        card(M, cy, W - 2 * M, ch);
        final int nxt = Math.min(open, Meta.LADDER.length - 1);
        Meta.Opp op = Meta.LADDER[nxt];
        line("المرحلة " + (nxt + 1) + " من " + Meta.LADDER.length + " · ضد " + op.name.replace(" (زعيم)", ""), W - M - S2 * 0.04f, cy + ch * 0.44f, (W - 2 * M) * 0.55f, S2 * 0.028f, TEXT, Paint.Align.RIGHT);
        line(Meta.STYLE_NAMES[op.style] + " · " + Sim.Arena.of(nxt).name, W - M - S2 * 0.04f, cy + ch * 0.76f, (W - 2 * M) * 0.55f, S2 * 0.022f, MUTED, Paint.Align.RIGHT);
        button("العب", M + S2 * 0.03f, cy + ch * 0.18f, S2 * 0.36f, ch * 0.64f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { startMatch(nxt); } }); } });
    }

    // ---------------- CUP ----------------
    void teamBox(float x, float y, float w, float h, int ladderIdx, boolean you, boolean alive, boolean hl, String ph) {
        card(x, y, w, h, hl ? 0xFFFBF3E2 : ((alive && ph == null) ? CARD : SAND2));
        if (hl) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, S() * 0.0025f)); p.setColor(ACCENT); rf.set(x, y, x + w, y + h); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); }
        if (ph != null) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, S() * 0.0018f)); p.setColor(0xFFCBC2AC);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{S() * 0.007f, S() * 0.006f}, 0));
            c.drawCircle(x + h * 0.5f, y + h / 2, h * 0.25f, p);
            p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
            line(ph, x + w - h * 0.25f, y + h * 0.64f, w - h * 1.05f, S() * 0.020f, MUTED, Paint.Align.RIGHT);
            return;
        }
        int col = you ? Meta.KIT_COLOR[meta.kit()] : (ladderIdx >= 0 ? Meta.LADDER[ladderIdx].color : 0xFFCBC2AC);
        if (you) crest(x + h * 0.5f, y + h / 2, h * 0.32f, meta.crest(), alive ? col : 0xFFCBC2AC); else { p.setColor(alive ? col : 0xFFCBC2AC); c.drawCircle(x + h * 0.5f, y + h / 2, h * 0.28f, p); }
        String nm = you ? meta.teamName() : (ladderIdx >= 0 ? Meta.LADDER[ladderIdx].name.replace(" (زعيم)", "") : "؟");
        line(nm, x + w - h * 0.25f, y + h * 0.64f, w - h * 1.05f, S() * 0.022f, alive ? TEXT : MUTED, Paint.Align.RIGHT);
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
            button("ابدأ الكأس", (W - w * 0.50f) / 2f, y0c + hc + S() * 0.04f, w * 0.50f, S() * 0.105f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cupStart(); } }); } });
            return;
        }
        int[] b = meta.cupBracket();
        float bw = W * 0.27f, bh = S() * 0.060f;
        float cx0 = W * 0.045f, cx1 = W * 0.365f, cx2 = W * 0.685f;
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
            button("العب", M2 + S() * 0.03f, fy + fh * 0.18f, S() * 0.36f, fh * 0.64f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { startCupMatch(); } }); } });
        } else {
            line(st == 3 ? "أنت بطل الكأس" : "خرجت من الكأس", W - M2 - S() * 0.04f, fy + fh * 0.44f, (W - 2 * M2) * 0.55f, S() * 0.030f, st == 3 ? COIN : DANGER, Paint.Align.RIGHT);
            line("كؤوسك: " + meta.kv.get("cups", 0), W - M2 - S() * 0.04f, fy + fh * 0.76f, (W - 2 * M2) * 0.55f, S() * 0.022f, MUTED, Paint.Align.RIGHT);
            button("كأس جديد", M2 + S() * 0.03f, fy + fh * 0.18f, S() * 0.40f, fh * 0.64f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cupStart(); } }); } });
        }
    }
    void startCupMatch() { mode = 2; oppIdx = meta.cupOpp(); Sim s = meta.buildMatch(oppIdx, System.nanoTime()); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s); }

    // ---------------- SQUAD ----------------
    void drawSquad() {
        bg(); header("الفريق والقوى");
        String[] tabs = {"اللاعبون", "القوى", "المظهر", "الهوية"};
        float S2 = S(), M = S2 * 0.045f, g = S2 * 0.02f, tw = (W - 2 * M - 3 * g) / 4f, th = S2 * 0.095f, ty = S2 * 0.185f;
        for (int i = 0; i < 4; i++) { final int ti = i; button(tabs[i], W - M - (i + 1) * tw - i * g, ty, tw, th, tab == i ? ACCENT : CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { tab = ti; } }); } }); }
        if (tab == 0) squadPlayers(); else if (tab == 1) squadPowers(); else if (tab == 2) squadLook(); else squadIdentity();
    }
    boolean inLineup(int ch) { for (int i = 0; i < 5; i++) if (meta.lineup(i) == ch) return true; return false; }
    void squadPlayers() {
        float S2 = S(), M = S2 * 0.045f, g = S2 * 0.018f;
        float panelW = S2 * 0.40f, areaW = W - 2 * M - panelW - S2 * 0.03f;
        float cw = (areaW - 3 * g) / 4f, chh = S2 * 0.165f, y0 = S2 * 0.315f;
        for (int i = 0; i < 12; i++) {
            int col = i % 4, row = i / 4; float x = W - M - cw - col * (cw + g), y = y0 + row * (chh + g); final int ci = i;
            boolean own = meta.owned(i);
            card(x, y, cw, chh, selChar == i ? 0xF21B2A3E : CARD);
            if (inLineup(i)) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(ACCENT); rf.set(x, y, x + cw, y + chh); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); }
            float br = chh * 0.16f, bcx = x + cw - chh * 0.30f, bcy = y + chh * 0.32f;
            p.setColor(own ? (Meta.CHARS[i].role == 0 ? COIN : Meta.CHARS[i].role == 1 ? ACCENT : Meta.CHARS[i].role == 2 ? 0xFF4FA3F7 : 0xFFE0625A) : 0xFF3B4553);
            c.drawCircle(bcx, bcy, br, p);
            float tx = x + cw - chh * 0.58f;
            line(Meta.CHARS[i].name, tx, y + chh * 0.36f, cw - chh * 0.7f, chh * 0.24f, own ? TEXT : 0xFF8A93A0, Paint.Align.RIGHT);
            line(Meta.ROLE_NAMES[Meta.CHARS[i].role] + (own ? " · م" + meta.level(i) : ""), tx, y + chh * 0.64f, cw - chh * 0.7f, chh * 0.17f, MUTED, Paint.Align.RIGHT);
            line(own ? "بطاقات " + meta.cards(i) : "غير مملوك", tx, y + chh * 0.88f, cw - chh * 0.7f, chh * 0.15f, own ? MUTED : COIN, Paint.Align.RIGHT);
            btns.add(new Btn(new RectF(x, y, x + cw, y + chh), new Runnable() { public void run() { click(new Runnable() { public void run() { selChar = ci; } }); } }));
        }
        final int ch = selChar; float[] st = meta.stats(ch);
        float px = M, py = S2 * 0.315f, ph = H - py - S2 * 0.06f;
        card(px, py, panelW, ph, 0xFF101823);
        line(Meta.CHARS[ch].name, px + panelW - S2 * 0.035f, py + S2 * 0.075f, panelW * 0.9f, S2 * 0.055f, TEXT, Paint.Align.RIGHT);
        line(Meta.ROLE_NAMES[Meta.CHARS[ch].role] + " · المستوى " + meta.level(ch), px + panelW - S2 * 0.035f, py + S2 * 0.125f, panelW * 0.9f, S2 * 0.030f, MUTED, Paint.Align.RIGHT);
        String[] sn = {"السرعة", "التسديد", "الدفاع", "الحراسة"};
        for (int i = 0; i < 4; i++) {
            float byy = py + S2 * 0.185f + i * S2 * 0.070f;
            line(sn[i], px + panelW - S2 * 0.035f, byy + S2 * 0.030f, S2 * 0.20f, S2 * 0.030f, MUTED, Paint.Align.RIGHT);
            float bw2 = panelW * 0.52f, bx2 = px + S2 * 0.035f;
            rf.set(bx2, byy + S2 * 0.010f, bx2 + bw2, byy + S2 * 0.028f); p.setColor(0x22000000); c.drawRoundRect(rf, S2 * 0.010f, S2 * 0.010f, p);
            rf.set(bx2, byy + S2 * 0.010f, bx2 + bw2 * Math.min(1f, st[i] / 12f), byy + S2 * 0.028f); p.setColor(ACCENT); c.drawRoundRect(rf, S2 * 0.010f, S2 * 0.010f, p);
        }
    }
    void squadPowers() {
        float rh = S() * 0.105f;
        for (int i = 0; i < 6; i++) {
            final int pi = i; float y = S() * 0.24f + i * (rh + S() * 0.01f);
            panel(W * 0.02f, y, W * 0.96f, rh, SAND2);
            boolean own = meta.powerOwned(i);
            p.setColor(own ? (meta.equipped(i) ? CRIMSON : PITCH_D) : 0xFF9A9584); c.drawCircle(W * 0.07f, y + rh / 2, rh * 0.36f, p);
            text(String.valueOf(i + 1), W * 0.07f, y + rh * 0.65f, rh * 0.4f, 0xFFFFFFFF, Paint.Align.CENTER);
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
            panel(x, y, s, s * 1.15f, meta.kit() == i ? SAND : SAND2); if (meta.kit() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.004f)); p.setColor(CRIMSON); rf.set(x, y, x + s, y + s * 1.15f); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); } p.setColor(Meta.KIT_COLOR[i]); c.drawCircle(x + s / 2, y + s * 0.45f, s * 0.3f, p);
            text(Meta.KIT_NAME[i], x + s / 2, y + s * 0.95f, s * 0.17f, TEXT, Paint.Align.CENTER); text(meta.kitOwned(i) ? (meta.kit() == i ? "مختار" : "ملكك") : Meta.KIT_COST[i] + " ع", x + s / 2, y + s * 1.1f, s * 0.14f, meta.kitOwned(i) ? MUTED : COIN, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(x, y, x + s, y + s * 1.15f), new Runnable() { public void run() { click(new Runnable() { public void run() { if (!meta.buyOrSelectKit(k)) say("لا تكفي العملات"); } }); } })); }
        head("الكرات", W * 0.97f, S() * 0.645f, W * 0.3f, S() * 0.040f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < 4; i++) { final int k = i; float x = W * 0.12f + i * W * 0.17f, y = S() * 0.68f, s = W * 0.14f;
            panel(x, y, s, s * 1.15f, meta.ball() == i ? SAND : SAND2); if (meta.ball() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.004f)); p.setColor(CRIMSON); rf.set(x, y, x + s, y + s * 1.15f); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); } drawBall(x + s / 2, y + s * 0.4f, s * 0.28f, anim, i);
            text(Meta.BALL_NAME[i], x + s / 2, y + s * 0.88f, s * 0.17f, TEXT, Paint.Align.CENTER); text(meta.ballOwned(i) ? (meta.ball() == i ? "مختارة" : "ملكك") : Meta.BALL_COST[i] + " ع", x + s / 2, y + s * 1.07f, s * 0.14f, meta.ballOwned(i) ? MUTED : COIN, Paint.Align.CENTER);
            btns.add(new Btn(new RectF(x, y, x + s, y + s * 1.15f), new Runnable() { public void run() { click(new Runnable() { public void run() { if (!meta.buyOrSelectBall(k)) say("لا تكفي العملات"); } }); } })); }
    }

    void squadIdentity() {
        head("اسم الفريق", W * 0.97f, S() * 0.30f, W * 0.3f, S() * 0.046f, CHALK, Paint.Align.RIGHT);
        panel(W * 0.3f, S() * 0.33f, W * 0.4f, S() * 0.12f, SAND2); head(meta.teamName(), W / 2, S() * 0.33f + S() * 0.085f, W * 0.36f, S() * 0.056f, TEXT, Paint.Align.CENTER);
        button("السابق", W * 0.735f, S() * 0.345f, W * 0.13f, S() * 0.09f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() - 1); } }); } });
        button("التالي", W * 0.135f, S() * 0.345f, W * 0.13f, S() * 0.09f, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTeamName(meta.teamNameIdx() + 1); } }); } });
        head("الشعار", W * 0.97f, S() * 0.585f, W * 0.3f, S() * 0.046f, CHALK, Paint.Align.RIGHT);
        for (int i = 0; i < 6; i++) { final int k = i; float s = W * 0.12f, x = W * 0.1f + i * W * 0.14f, y = S() * 0.63f;
            panel(x, y, s, s, meta.crest() == i ? SAND : SAND2); if (meta.crest() == i) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, S() * 0.004f)); p.setColor(CRIMSON); rf.set(x, y, x + s, y + s); c.drawRoundRect(rf, RAD, RAD, p); p.setStyle(Paint.Style.FILL); } crest(x + s / 2, y + s / 2, s * 0.34f, i, Meta.KIT_COLOR[meta.kit()]);
            btns.add(new Btn(new RectF(x, y, x + s, y + s), new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setCrest(k); } }); } })); }
    }
    // ---------------- MISSIONS ----------------
    void drawMissions() {
        bg(); header("المهام اليومية");
        float S2 = S(), M = S2 * 0.045f, fw = W - 2 * M;
        float listY = S2 * 0.215f, rowH = S2 * 0.190f, gap = S2 * 0.022f;
        for (int i = 0; i < 3; i++) {
            final int mi = i; float ry = listY + i * (rowH + gap);
            card(M, ry, fw, rowH);
            boolean done = meta.missionDone(i), cl = meta.missionClaimed(i);
            float bw = S2 * 0.290f, bx = M + S2 * 0.040f;
            p.setColor(CRIMSON); c.drawRect(M + fw - Math.max(3f, S2 * 0.006f), ry + rowH * 0.18f, M + fw, ry + rowH * 0.82f, p);
            line("مهمة " + (i + 1), M + fw - S2 * 0.045f, ry + rowH * 0.26f, fw * 0.4f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
            wrapCap(meta.missionText(i), M + fw - S2 * 0.045f, ry + rowH * 0.50f, fw - bw - S2 * 0.12f, S2 * 0.036f, TEXT, S2 * 0.046f, 2);
            float frac = Math.min(1f, meta.missionProgress(i) / (float) meta.mTarget[i]);
            float pw = S2 * 0.150f, px = bx + bw + S2 * 0.048f, ph = S2 * 0.040f, py = ry + rowH * 0.72f;
            rf.set(px, py, px + pw, py + ph); p.setColor(0x18000000); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p);
            if (frac > 0) { rf.set(px, py, px + Math.max(ph, pw * frac), py + ph); p.setColor(done ? CRIMSON : PITCH_D); c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p); }
            num(meta.missionProgress(i) + " / " + meta.mTarget[i], px + pw + S2 * 0.022f, py + ph * 0.5f + S2 * 0.012f, S2 * 0.032f, done ? CRIMSON : TEXT, Paint.Align.LEFT);
            button(cl ? "تم" : "خذ " + meta.mReward[i], bx, ry + rowH * 0.24f, bw, rowH * 0.52f, (done && !cl) ? ACCENT : CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { if (meta.claim(mi)) { say("+" + meta.mReward[mi] + " عملة"); sfx.play(Sfx.WIN); } } }); } });
        }
        line("تتجدد المهام كل يوم", W / 2, H - S2 * 0.045f, W * 0.6f, S2 * 0.028f, CHALK_D, Paint.Align.CENTER);
    }
    float y0p(float v) { return v; }
    int setRow = 0;
    String lenLabel(int sec) { return sec == 60 ? "دقيقة" : sec == 90 ? "دقيقة ونصف" : sec == 120 ? "دقيقتان" : "ثلاث دقائق"; }
    void setItem(int idx, String label, String val, boolean on, final Runnable act) {
        float S2 = S(), M = S2 * 0.045f, gx2 = S2 * 0.03f, w = (W - 2 * M - gx2) / 2f, h = S2 * 0.118f; int col = setRow / 5, row = setRow % 5; float x = (col == 0) ? (W - M - w) : M, y = S2 * 0.21f + row * (h + S2 * 0.018f);
        setRow++;
        card(x, y, w, h);
        line(label, x + w - W * 0.03f, y + h * 0.62f, w * 0.60f, S() * 0.026f, TEXT, Paint.Align.RIGHT);
        button(val, x + S2 * 0.03f, y + h * 0.20f, S2 * 0.34f, h * 0.60f, CARD2, act);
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
    }

    // ---------------- MATCH ----------------
    void startMatch(int idx) { mode = 0; oppIdx = idx; Sim s = meta.buildMatch(idx, System.nanoTime()); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s); }
    void startChallenge(int ci) { mode = 1; chalIdx = ci; oppIdx = Meta.CHALS[ci].opp; Sim s = meta.buildChallenge(ci, System.nanoTime()); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s); }
    void restart() { if (mode == 1) startChallenge(chalIdx); else if (mode == 2) startCupMatch(); else if (mode == 3) startLeagueMatch(); else startMatch(oppIdx); }
    void beginMatch(Sim s) {
        sim = s; screen = S_MATCH; paused = false; acc = 0; resultPlayed = false; result = null; parts.clear(); trailN = 0;
        joyId = -1; chargeId = -1; charging = false; sim.moveX = sim.moveY = 0; shakeT = 0; bannerT = 0; matchT = 0;
        comm = ""; commT = 0; commIn = 0; halfDone = false; bannerSub = null;
        introT = 1.7f; sim.pause = Math.max(sim.pause, 1.7f);
        introComp = mode == 1 ? "تحدّي · " + Meta.CHALS[chalIdx].name : mode == 2 ? "كأس القوى · " + Meta.CUP_ROUNDS[Math.max(0, Math.min(2, meta.cupStage()))] : mode == 3 ? "دوري النجوم · الجولة " + (meta.lgRound() + 1) + " من " + (Meta.LG_N - 1) : "المسيرة · المرحلة " + (oppIdx + 1) + " من " + Meta.LADDER.length;
        sfx.startMusic();
        String oppName = mode == 1 ? "تحدّي " + Meta.CHALS[chalIdx].name : Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        commentary("انطلاق المباراة · " + meta.teamName() + " ضد " + oppName);
    }

    boolean diveOn; float[] dvx = new float[2], dvy = new float[2], dvr = new float[2];
    // ---- instant replay ----
    static final int RF = 150, PF = 21;
    float[][] recBuf = new float[RF][10 * PF + 6]; int recN = 0; float[][] rep; int repN = 0; float repLen = 0;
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
    float[] liveSave = new float[10 * PF + 6]; Sim.Player liveOwner;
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
        r3.view = meta.cam();
        if (!paused && !tutorial && !sim.over) {
            applyJoy(); matchT += dt; acc += dt; int guard = 0;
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
            case Sim.E_TACKLE: sfx.play(Sfx.TACKLE); burst(bx, by, 14, 0xFFD7CCC8, 140, 0.5f, 0); shake(0.15f, 7);
                if (e.team == 1 && rnd.nextFloat() < 0.5f) commentary("افتكاك قوي من الخصم"); break;
            case Sim.E_SAVE: sfx.play(Sfx.SAVE); sfx.play(Sfx.OOH); burst(bx, by, 12, 0xFF80D8FF, 150, 0.5f, 1); shake(0.12f, 6); commentary(e.team == 0 ? "تصدّي رائع من حارس الخصم!" : "حارسك ينقذ الموقف!"); break;
            case Sim.E_POWER: sfx.play(Sfx.POWER); bannerText = Meta.POWER_NAMES[e.arg] + (e.team == 0 ? "!" : " (الخصم)"); bannerCol = e.team == 0 ? 0xFF80D8FF : 0xFFFFAB91; bannerT = 1.2f; bigBanner = false; shake(0.2f, 6);
                if (e.arg == Sim.P_FREEZE) for (Sim.Player q : s.t[1 - e.team].p) if (q.frozen > 0) burst(sX(q.x, 2f, q.y), sY(q.x, 2f, q.y), 16, 0xFFB3E5FC, 180, 0.7f, 1);
                break;
            case Sim.E_HIT: sfx.play(Sfx.HIT); burst(bx, by, 24, 0xFFFF9800, 260, 0.7f, 1); shake(0.3f, 12); break;
            case Sim.E_WHISTLE: sfx.play(Sfx.WHISTLE); break;
            case Sim.E_HALF: sfx.play(Sfx.WHISTLE); sfx.setCrowdLevel(0.5f); bannerText = "نهاية الشوط الأول"; bannerSub = s.t[0].goals + " - " + s.t[1].goals; bannerCol = 0xFFFFFFFF; bannerT = 1.6f; bigBanner = false;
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
        result = mode == 1 ? meta.finishChallenge(chalIdx, sim) : mode == 2 ? meta.finishCup(sim) : mode == 3 ? meta.finishLeague(sim) : meta.finishMatch(oppIdx, sim); sfx.play(result.win ? Sfx.WIN : Sfx.LOSE); screen = S_RESULT;
        if (result.win) confetti(0xFFFFD54F);
        if (mode == 3 && result.extra == null) { int rr = meta.lgRound(); result.extra = "المركز " + meta.lgPos() + " في الدوري بعد " + Meta.rounds(rr); }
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
        else if (s.pause > 0 && s.goalFlash <= 0 && introT <= 0) { String t = s.pause > 0.6f ? "جاهز!" : "انطلق!"; text(t, W / 2, S() * 0.5f, S() * 0.12f, CHALK_D, Paint.Align.CENTER); }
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
            for (int i = 0; i < 2; i++) { float dy = i == 0 ? -Sim.DIVE_OFF : Sim.DIVE_OFF; if (!r3.proj(k.x + 1.5f, 1.4f, k.y + dy, PJ)) { ok = false; break; } dvx[i] = PJ[0]; dvy[i] = PJ[1]; dvr[i] = Math.max(S() * 0.05f, r3.worldToPx(1.8f, PJ[2])); }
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
        p.setShader(null); p.setColor(q.team == 0 ? 0xF2F1EADA : 0xE8E3DAC4); c.drawRoundRect(rf, bh * 0.5f, bh * 0.5f, p);
        p.setColor(q.team == 0 ? CRIMSON : 0xFF6B7A5E);
        c.drawRect(rf.left + bh * 0.5f, rf.bottom - Math.max(2f, fs * 0.11f), rf.right - bh * 0.5f, rf.bottom, p);
        text(label, tx, y - fs * 0.80f, fs, 0xFF16281B, Paint.Align.CENTER);
    }

    void groundRing(float wx, float wz, float rad, int col, float strokeW) {
        path.reset(); boolean first = true;
        for (int i = 0; i <= 24; i++) { float a = (float) (i * Math.PI * 2 / 24); if (!r3.proj(wx + (float) Math.cos(a) * rad, 0.1f, wz + (float) Math.sin(a) * rad, PJ)) continue;
            if (first) { path.moveTo(PJ[0], PJ[1]); first = false; } else path.lineTo(PJ[0], PJ[1]); }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(strokeW); p.setColor(col); c.drawPath(path, p); p.setStyle(Paint.Style.FILL);
    }

    void drawIntro(Sim s) {
        float a = Math.min(1f, Math.min(introT * 2.2f, (1.7f - introT) * 3.5f));
        if (a <= 0.01f) return;
        p.setShader(null); p.setColor(((int) (140 * a) << 24)); c.drawRect(0, 0, W, H, p);
        float cw = Math.min(W * 0.66f, S() * 1.55f), ch = S() * 0.34f, cx = (W - cw) / 2f, cy = (H - ch) / 2f;
        panel(cx, cy, cw, ch, ((int) (250 * a) << 24) | (SAND & 0xFFFFFF));
        p.setColor((((int) (255 * a)) << 24) | (CRIMSON & 0xFFFFFF));
        rf.set(cx, cy, cx + cw, cy + Math.max(3f, S() * 0.007f)); c.drawRect(rf, p);
        head(introComp, W / 2, cy + ch * 0.24f, cw * 0.84f, S() * 0.032f, ((int) (255 * a) << 24) | (TEXT & 0xFFFFFF), Paint.Align.CENTER);
        String oppName = mode == 1 ? Meta.CHALS[chalIdx].name : Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        crest(cx + cw * 0.78f, cy + ch * 0.50f, S() * 0.045f, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(cx + cw * 0.22f, cy + ch * 0.50f, S() * 0.045f, oppIdx % 6, Meta.LADDER[oppIdx].color);
        head(meta.teamName(), cx + cw * 0.78f, cy + ch * 0.70f, cw * 0.34f, S() * 0.030f, ((int) (255 * a) << 24) | (TEXT & 0xFFFFFF), Paint.Align.CENTER);
        head(oppName, cx + cw * 0.22f, cy + ch * 0.70f, cw * 0.34f, S() * 0.030f, ((int) (255 * a) << 24) | (TEXT & 0xFFFFFF), Paint.Align.CENTER);
        num("VS", W / 2, cy + ch * 0.60f, S() * 0.055f, ((int) (255 * a) << 24) | (CRIMSON & 0xFFFFFF), Paint.Align.CENTER);
        line(Sim.Arena.of(s.arena.id).name + " · " + Meta.STYLE_NAMES[Meta.LADDER[oppIdx].style], W / 2, cy + ch * 0.88f, cw * 0.8f, S() * 0.024f, ((int) (210 * a) << 24) | (MUTED & 0xFFFFFF), Paint.Align.CENTER);
    }

    void drawCommentary(Sim s) {
        if (paused || s.pause > 0 || commT <= 0 || comm.length() == 0) return;
        commT -= 1f / 60f;
        float a = Math.min(1f, Math.min(commT * 2f, (3.6f - commT) * 4f));
        float bw = Math.min(W * 0.50f, S() * 1.14f), bh = S() * 0.080f, bx = (W - bw) / 2f - S() * 0.045f, by = H - S() * 0.128f;
        panel(bx, by, bw, bh, ((int) (225 * a) << 24) | (SAND & 0xFFFFFF));
        p.setColor((((int) (255 * a)) << 24) | (CRIMSON & 0xFFFFFF)); c.drawCircle(bx + bw - bh * 0.42f, by + bh * 0.5f, bh * 0.16f, p);
        line("مباشر", bx + bw - bh * 0.42f, by + bh * 0.62f, bh * 0.55f, bh * 0.20f, ((int) (255 * a) << 24) | (CHALK & 0xFFFFFF), Paint.Align.CENTER);
        head(comm, bx + bw - bh * 0.85f, by + bh * 0.64f, bw - bh * 1.6f, bh * 0.38f, ((int) (255 * a) << 24) | (TEXT & 0xFFFFFF), Paint.Align.RIGHT);
    }
    void drawBanner(Sim s) {
        if (bannerT <= 0 || bannerText == null) return;
        float k = bigBanner ? Math.min(1f, (2f - bannerT) * 4f) : Math.min(1f, (1.2f - bannerT) * 6f); float a = Math.min(1f, bannerT * 2f);
        if (bigBanner) {
            float bw = W * 0.60f, bh = S() * 0.28f, bx = (W - bw) / 2f, by = S() * 0.32f;
            panel(bx, by, bw, bh, ((int) (250 * a) << 24) | (SAND & 0xFFFFFF));
            p.setColor((((int) (255 * a)) << 24) | (CRIMSON & 0xFFFFFF));
            rf.set(bx + bw - S2W() * 0.014f, by, bx + bw, by + bh); c.drawRect(rf, p);
            rf.set(bx, by, bx + bw, by + Math.max(3f, S() * 0.008f)); c.drawRect(rf, p);
            float size = fit(bannerText, bw * 0.80f, S() * 0.125f) * (0.85f + 0.15f * (float) Math.sin(Math.min(1f, k) * Math.PI / 2));
            tp.setTypeface(tHead); tp.setTextSize(size); tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor((((int) (255 * a)) << 24) | (TEXT & 0xFFFFFF)); c.drawText(bannerText, W / 2, by + bh * 0.50f, tp);
            tp.setTypeface(tBody);
            if (bannerSub != null) num(bannerSub, W / 2, by + bh * 0.84f, S() * 0.075f, ((int) (255 * a) << 24) | (CRIMSON & 0xFFFFFF), Paint.Align.CENTER);
            return;
        }
        float size = S() * 0.090f * (0.5f + 0.5f * (float) Math.sin(Math.min(1f, k) * Math.PI / 2));
        float y = S() * 0.34f;
        size = fit(bannerText, W * 0.88f, size);
        tp.setTextSize(size); tp.setTextAlign(Paint.Align.CENTER); tp.setColor(((int) (200 * a) << 24)); c.drawText(bannerText, W / 2 + 4, y + 5, tp);
        tp.setColor((((int) (255 * a)) << 24) | (CHALK & 0xFFFFFF)); c.drawText(bannerText, W / 2, y, tp);
    }

    // ----- stadium -----
    void initCrowd() {
        if (crowdN > 0 && crowdW == (int) W) return; crowdW = (int) W; crowdN = 0; Random r = new Random(11);
        for (int row = 0; row < 7; row++) for (int i = 0; i < 150; i++) { if (crowdN >= crowdX.length) break; crowdX[crowdN] = (i + (row % 2) * 0.5f) / 150f * W; crowdY[crowdN] = row; crowdC[crowdN] = r.nextInt(8); crowdP[crowdN] = r.nextFloat() * 6.28f; crowdN++; }
    }
    static final int[] CROWD = {0xFFE53935, 0xFF1E88E5, 0xFFFDD835, 0xFFFFFFFF, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF90A4AE};
    void drawSky(Sim s) {
        int a = s.arena.id % 4; int c1 = a == 3 ? 0xFF080A1A : (a == 2 ? 0xFF241426 : (a == 1 ? 0xFF0B1A2A : 0xFF0A1220)), c2 = a == 3 ? 0xFF1A1740 : (a == 2 ? 0xFF5A2E2A : (a == 1 ? 0xFF1B3A55 : 0xFF16283C));
        p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(0, 0, 0, S() * 0.55f, c1, c2, Shader.TileMode.CLAMP)); c.drawRect(-50, -50, W + 50, S() * 0.55f, p); p.setShader(null);
        if (a == 3) { p.setColor(0xCCFFFFFF); for (int i = 0; i < 40; i++) c.drawCircle((i * 197 % 1000) / 1000f * W, (i * 89 % 100) / 100f * S() * 0.12f, 2 + i % 3, p); p.setColor(0xFFB39DDB); c.drawCircle(W * 0.85f, S() * 0.07f, S() * 0.045f, p); }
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
        float bh = S2 * 0.112f;
        p.setShader(null); p.setColor(SAND); c.drawRect(0, 0, W, bh, p);
        p.setColor(CRIMSON); c.drawRect(0, bh - Math.max(3f, S2 * 0.006f), W, bh, p);
        float cr = bh * 0.26f;
        float hcx = S2 * 0.152f, acx = W - S2 * 0.054f;
        crest(hcx, bh * 0.50f, cr, meta.crest(), Meta.KIT_COLOR[meta.kit()]);
        crest(acx, bh * 0.50f, cr, oppIdx % 6, Meta.LADDER[oppIdx].color);
        String homeName = meta.teamName(), awayName = mode == 1 ? "تحدّي" : Meta.LADDER[oppIdx].name.replace(" (زعيم)", "");
        head(homeName, hcx + cr + S2 * 0.020f, bh * 0.58f, S2 * 0.26f, bh * 0.30f, TEXT, Paint.Align.LEFT);
        head(awayName, acx - cr - S2 * 0.020f, bh * 0.58f, S2 * 0.26f, bh * 0.30f, TEXT, Paint.Align.RIGHT);
        num(String.valueOf(s.t[0].goals), W / 2f - S2 * 0.070f, bh * 0.80f, bh * 0.74f, TEXT, Paint.Align.CENTER);
        num("-", W / 2f, bh * 0.72f, bh * 0.44f, MUTED, Paint.Align.CENTER);
        num(String.valueOf(s.t[1].goals), W / 2f + S2 * 0.070f, bh * 0.80f, bh * 0.74f, TEXT, Paint.Align.CENTER);
        int tl = (int) Math.ceil(s.timeLeft());
        String clk = (tl / 60) + ":" + (tl % 60 < 10 ? "0" : "") + (tl % 60);
        float cw2 = S2 * 0.150f, cx2 = W / 2f - cw2 / 2f, cy2 = bh;
        rf.set(cx2, cy2, cx2 + cw2, cy2 + S2 * 0.042f); p.setColor(s.golden ? COIN : CRIMSON); c.drawRect(rf, p);
        num(clk, W / 2f, cy2 + S2 * 0.033f, S2 * 0.038f, CHALK, Paint.Align.CENTER);
        // pause: chalk ring on the bar, far left
        float pr2 = S2 * 0.029f, pcx = S2 * 0.030f + pr2, pcy = bh * 0.50f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, S2 * 0.0035f)); p.setColor(TEXT);
        c.drawCircle(pcx, pcy, pr2, p);
        p.setStrokeWidth(pr2 * 0.26f);
        c.drawLine(pcx - pr2 * 0.26f, pcy - pr2 * 0.40f, pcx - pr2 * 0.26f, pcy + pr2 * 0.40f, p);
        c.drawLine(pcx + pr2 * 0.26f, pcy - pr2 * 0.40f, pcx + pr2 * 0.26f, pcy + pr2 * 0.40f, p); p.setStyle(Paint.Style.FILL);
        btns.add(new Btn(new RectF(pcx - pr2, pcy - pr2, pcx + pr2, pcy + pr2), new Runnable() { public void run() { paused = true; } }));
        if (s.userTarget > 0) line("الهدف " + s.userTarget, S2 * 0.045f, bh + S2 * 0.088f, S2 * 0.34f, S2 * 0.030f, CHALK_D, Paint.Align.LEFT);
    }
    float[] pbxS() { float S2 = S(); return new float[]{S2 * 0.10f, S2 * 0.225f, S2 * 0.35f, S2 * 0.475f}; }
    float pr() { return S() * 0.058f; }
    float bigX() { return W - S() * 0.20f; } float bigY() { return H - S() * 0.24f; } float bigR() { return S() * 0.125f; }
    float lbX() { return W - S() * 0.40f; } float lbY() { return H - S() * 0.45f; } float lbR() { return S() * 0.078f; }
    float smX() { return W - S() * 0.42f; } float smY() { return H - S() * 0.15f; } float smR() { return S() * 0.095f; }
    float joyDX() { return S() * 0.175f; } float joyDY() { return H - S() * 0.235f; } float joyR() { return S() * 0.135f; }
    boolean hasBall(Sim s) { return s.active != null && s.ball.owner == s.active; }
    void ctlCircle(float x, float y, float r, boolean on, String label, float lblSize) {
        p.setShader(null); p.setColor(on ? 0x22122A18 : 0x14122A18); c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, r * 0.055f)); p.setColor(on ? CHALK : CHALK_X); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
        if (label.length() > 0) line(label, x, y + r * 0.30f, r * 1.5f, lblSize, CHALK, Paint.Align.CENTER);
    }
    void drawControls(Sim s) {
        boolean hb = hasBall(s);
        float jx = joyId != -1 ? joyOx : joyDX(), jy = joyId != -1 ? joyOy : joyDY(), R = joyR();
        p.setShader(null); p.setColor(0x14F7F9F2); c.drawCircle(jx, jy, R, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, R * 0.035f)); p.setColor(CHALK_X); c.drawCircle(jx, jy, R, p); p.setStyle(Paint.Style.FILL);
        p.setColor(joyId != -1 ? 0xEEF7F9F2 : 0xAAF7F9F2); c.drawCircle(jx + joyX * R * 0.6f, jy + joyY * R * 0.6f, R * 0.40f, p);
        float bx = bigX(), by = bigY(), br = bigR();
        String bl = hb ? "سدّد" : (s.active != null && s.active.isKeeper() ? "ارتمِ" : "اخطف");
        boolean dim = !hb && s.active != null && s.active.tackleCd > 0;
        ctlCircle(bx, by, br, hb, bl, br * 0.46f);
        if (dim) { p.setColor(0x880A0F17); c.drawCircle(bx, by, br, p); line(bl, bx, by + br * 0.30f, br * 1.5f, br * 0.46f, CHALK_D, Paint.Align.CENTER); }
        if (charging && hb) { float cx2 = chargeLob ? lbX() : bx, cy2 = chargeLob ? lbY() : by, rr2 = chargeLob ? lbR() : br;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(rr2 * 0.16f); p.setColor(ACCENT); rf.set(cx2 - rr2 * 1.2f, cy2 - rr2 * 1.2f, cx2 + rr2 * 1.2f, cy2 + rr2 * 1.2f);
            c.drawArc(rf, -90, 360f * Math.min(1f, chargeT / 0.45f), false, p); p.setStyle(Paint.Style.FILL); }
        ctlCircle(smX(), smY(), smR(), false, hb ? "مرّر" : "بدّل", smR() * 0.44f);
        ctlCircle(lbX(), lbY(), lbR(), false, "ارفع", lbR() * 0.44f);
        for (int i = 0; i < 4; i++) {
            int id = s.t[0].powers[i]; if (id < 0) continue;
            float x = pbxS()[i], y = H - S() * 0.52f, r = pr(); float cd = s.t[0].cd[i]; boolean off = s.userPowersOff || s.t[0].uses[i] <= 0;
            p.setShader(null); p.setColor(off ? 0x55122A18 : 0xCC122A18); c.drawCircle(x, y, r, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, r * 0.055f)); p.setColor(off ? CHALK_X : CHALK_D); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
            drawIcon(id, x, y, r * 0.56f, off ? CHALK_X : CHALK);
            if (cd > 0) { p.setColor(0xAA0A0F17); rf.set(x - r, y - r, x + r, y + r); c.drawArc(rf, -90, 360f * Math.min(1f, cd / 4f), true, p); }
            p.setColor(off ? 0xFF2E4A36 : ACCENT); c.drawCircle(x + r * 0.70f, y + r * 0.70f, r * 0.36f, p);
            text(String.valueOf(s.t[0].uses[i]), x + r * 0.70f, y + r * 0.70f + r * 0.17f, r * 0.44f, off ? CHALK_X : CHALK, Paint.Align.CENTER);
        }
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
        for (int i = 0; i < 4; i++) { if (s.t[0].powers[i] < 0) continue; if (Math.hypot(x - pbxS()[i], y - (H - S() * 0.52f)) < pr() * 1.35f) return i; }
        return -1;
    }
    void drawPause() {
        p.setShader(null); p.setColor(0xC9000000); c.drawRect(0, 0, W, H, p);
        float cw = W * 0.78f, ch = S() * 0.46f, cx = (W - cw) / 2, cy = S() * 0.27f;
        card(cx, cy, cw, ch, SAND);
        text("متوقف", cx + cw / 2, cy + S() * 0.075f, S() * 0.058f, TEXT, Paint.Align.CENTER);
        text("المباراة متوقفة", cx + cw / 2, cy + S() * 0.098f, S() * 0.024f, MUTED, Paint.Align.CENTER);
        float bw = cw * 0.80f, bx = cx + cw * 0.10f, bh = S() * 0.062f, by = cy + S() * 0.140f;
        button("استئناف", bx, by, bw, bh, GREEN, new Runnable() { public void run() { click(new Runnable() { public void run() { paused = false; } }); } });
        button("الكاميرا: " + Meta.CAM_NAMES[meta.cam()], bx, by + bh + S() * 0.018f, bw, bh, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.cycleCam(); } }); } });
        button("خروج بدون مكافأة", bx, by + 2 * (bh + S() * 0.018f), bw, bh, 0xFF3A1B1B, new Runnable() { public void run() { click(new Runnable() { public void run() { paused = false; sim = null; screen = mode == 1 ? S_CHALS : mode == 2 ? S_CUP : S_LADDER; } }); } });
        text("الخروج يلغي المكافأة ولا يحتسب فوزاً", cx + cw / 2, cy + ch - S() * 0.022f, S() * 0.020f, MUTED, Paint.Align.CENTER);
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
            panel(W * 0.05f, y, W * 0.9f, rh * 0.86f, SAND);
            p.setColor(CRIMSON); c.drawRect(W * 0.95f - Math.max(3f, S() * 0.006f), y + rh * 0.10f, W * 0.95f, y + rh * 0.76f, p);
            float ccx = W * 0.125f, ccy = y + rh * 0.43f, ccr = rh * 0.31f;
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(3f, ccr * 0.10f)); p.setColor(PITCH_D);
            c.drawCircle(ccx, ccy, ccr, p); p.setStyle(Paint.Style.FILL);
            line(labels[i], ccx, ccy + ccr * 0.32f, ccr * 1.8f, ccr * 0.62f, TEXT, Paint.Align.CENTER);
            wrapR(descs[i], W * 0.90f, y + rh * 0.28f, W * 0.70f, S() * 0.024f, MUTED, S() * 0.032f);
        }
        line("بدون الكرة: «سدّد» تصبح «اخطف» و«مرّر» تصبح «بدّل»", W / 2, S() * 0.795f, W * 0.8f, S() * 0.030f, CHALK, Paint.Align.CENTER);
        button("ابدأ المباراة", W * 0.3f, S() * 0.845f, W * 0.4f, S() * 0.105f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setTutorialDone(); if (pendingSim != null) beginMatch(pendingSim); pendingSim = null; } }); } });
    }
    void callout(String t, float tx, float ty, float lx, float ly) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5); p.setColor(0xFFFFEB3B); c.drawLine(lx, ly, tx, ty, p); p.setStyle(Paint.Style.FILL); c.drawCircle(tx, ty, 10, p);
        float sz = fit(t, W * 0.4f, S() * 0.042f); tp.setTextSize(sz); float w = tp.measureText(t) + 36; panel(lx - w / 2, ly - sz * 1.2f, w, sz * 1.8f, 0xF2F1EADA); text(t, lx, ly, sz, TEXT, Paint.Align.CENTER);
    }


    // ---------------- FIRST RUN ----------------
    void drawWelcome() {
        bg();
        float S2 = S(), M = S2 * 0.045f;
        head("ملعب القوى", W / 2, S2 * 0.112f, W * 0.7f, S2 * 0.080f, CHALK, Paint.Align.CENTER);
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
        button("ابدأ اللعب", W / 2 - W * 0.14f, H - S2 * 0.13f, W * 0.28f, S2 * 0.10f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.setOnboarded(); screen = S_MENU; } }); } });
    }

    // ---------------- LEAGUE ----------------
    void startLeagueMatch() { mode = 3; oppIdx = meta.lgOppIdx(); Sim s = meta.buildLeagueMatch(System.nanoTime()); if (!meta.tutorialDone()) { pendingSim = s; screen = S_TUT; } else beginMatch(s); }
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
                            "من يتصدّر بعد الجولة السابعة يأخذ الكأس وجائزة مالية"};
            for (int i = 0; i < pts.length; i++) line(pts[i], W / 2, y + S2 * (0.155f + i * 0.058f), w * 0.84f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
            int titles = meta.leagueTitles();
            line(titles > 0 ? "ألقابك في الدوري: " + titles : "لم تفز بلقب الدوري بعد", W / 2, y + h - S2 * 0.075f, w * 0.8f, S2 * 0.028f, titles > 0 ? ACCENT : MUTED, Paint.Align.CENTER);
            button("ابدأ الموسم", W / 2 - w * 0.25f, y + h + S2 * 0.04f, w * 0.50f, S2 * 0.105f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.leagueStart(); } }); } });
            return;
        }
        int[][] t = meta.lgTable();
        float tw = W - 2 * M, tx = M, rowH = S2 * 0.056f, y0 = S2 * 0.180f;
        float tableH = rowH * 9 + S2 * 0.012f;
        card(tx, y0, tw, tableH, SAND);
        float nameR = tx + tw - S2 * 0.035f;
        float cP = tx + tw * 0.50f, cGD = tx + tw * 0.33f, cPts = tx + tw * 0.15f, cPos = tx + S2 * 0.035f;
        line("الفريق", nameR, y0 + rowH * 0.66f, tw * 0.45f, S2 * 0.026f, MUTED, Paint.Align.RIGHT);
        line("لعب", cP, y0 + rowH * 0.66f, S2 * 0.065f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("+/-", cGD, y0 + rowH * 0.66f, S2 * 0.07f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("نقاط", cPts, y0 + rowH * 0.66f, S2 * 0.09f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        line("#", cPos, y0 + rowH * 0.66f, S2 * 0.05f, S2 * 0.026f, MUTED, Paint.Align.CENTER);
        p.setColor(0x22000000); c.drawRect(tx + S2 * 0.02f, y0 + rowH * 0.82f, tx + tw - S2 * 0.02f, y0 + rowH * 0.82f + Math.max(1f, S2 * 0.0015f), p);
        for (int i = 0; i < t.length; i++) {
            int[] row = t[i]; boolean me = row[0] == 0;
            float ry = y0 + rowH * (i + 1) + S2 * 0.006f;
            if (me) { rf.set(tx + S2 * 0.012f, ry, tx + tw - S2 * 0.012f, ry + rowH * 0.94f); p.setColor(0x22C0392B); c.drawRoundRect(rf, rowH * 0.3f, rowH * 0.3f, p); }
            line(String.valueOf(i + 1), cPos, ry + rowH * 0.66f, S2 * 0.05f, S2 * 0.030f, i == 0 ? COIN : MUTED, Paint.Align.CENTER);
            line(meta.lgName(row[0]), nameR, ry + rowH * 0.66f, tw * 0.44f, S2 * 0.030f, me ? ACCENT : TEXT, Paint.Align.RIGHT);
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
            button("موسم جديد", M + S2 * 0.03f, cy + ch * 0.18f, S2 * 0.42f, ch * 0.64f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { meta.leagueStart(); } }); } });
        } else {
            int r = meta.lgRound(); Meta.Opp op = Meta.LADDER[meta.lgOppIdx()];
            line("الجولة " + (r + 1) + " من " + (Meta.LG_N - 1) + " · ضد " + op.name.replace(" (زعيم)", ""), W - M - S2 * 0.04f, cy + ch * 0.44f, (W - 2 * M) * 0.55f, S2 * 0.030f, TEXT, Paint.Align.RIGHT);
            line(Meta.STYLE_NAMES[op.style] + " · " + Sim.Arena.of(meta.lgOppIdx()).name, W - M - S2 * 0.04f, cy + ch * 0.76f, (W - 2 * M) * 0.55f, S2 * 0.024f, MUTED, Paint.Align.RIGHT);
            button("العب", M + S2 * 0.03f, cy + ch * 0.18f, S2 * 0.40f, ch * 0.64f, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { startLeagueMatch(); } }); } });
        }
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
        float S2 = S(), g = S2 * 0.022f;
        float cw = W * 0.72f, ch = S2 * 0.90f, cx = (W - cw) / 2, cy = (H - ch) / 2;
        card(cx, cy, cw, ch, CARD);
        String t = r.win ? "فوز" : r.draw ? "تعادل" : "خسارة";
        int tc = r.win ? ACCENT : r.draw ? MUTED : DANGER;
        text(t, cx + cw / 2, cy + S2 * 0.098f, S2 * 0.085f, tc, Paint.Align.CENTER);
        text(r.goalsFor + " - " + r.goalsAgainst, cx + cw / 2, cy + S2 * 0.225f, S2 * 0.100f, TEXT, Paint.Align.CENTER);
        text(mode == 1 ? "تحدّي · " + Meta.CHALS[chalIdx].name : mode == 3 ? "دوري النجوم · الجولة " + meta.lgRound() + " من " + (Meta.LG_N - 1) : mode == 2 ? "كأس القوى" : Meta.LADDER[oppIdx].name.replace(" (زعيم)", ""), cx + cw / 2, cy + S2 * 0.288f, S2 * 0.030f, MUTED, Paint.Align.CENTER);
        float ry = cy + S2 * 0.348f, rh = S2 * 0.080f, rw = cw * 0.86f, rx = cx + cw * 0.07f;
        float halfW = (rw - S2 * 0.02f) / 2f;
        card(rx + rw - halfW, ry, halfW, rh, CARD2);
        card(rx, ry, halfW, rh, CARD2);
        p.setColor(COIN); c.drawCircle(rx + rw - rh * 0.42f, ry + rh * 0.5f, rh * 0.24f, p);
        line("العملات", rx + rw - rh * 0.85f, ry + rh * 0.42f, halfW * 0.55f, rh * 0.26f, MUTED, Paint.Align.RIGHT);
        line("+" + r.coins, rx + rw - rh * 0.85f, ry + rh * 0.80f, halfW * 0.55f, rh * 0.34f, COIN, Paint.Align.RIGHT);
        icon(5, rx + rh * 0.45f, ry + rh * 0.5f, rh * 0.22f, MUTED);
        line("الكؤوس", rx + rh * 0.85f, ry + rh * 0.42f, halfW * 0.55f, rh * 0.26f, MUTED, Paint.Align.LEFT);
        line((r.trophyDelta >= 0 ? "+" : "") + r.trophyDelta, rx + rh * 0.85f, ry + rh * 0.80f, halfW * 0.55f, rh * 0.34f, TEXT, Paint.Align.LEFT);
        float sy2 = ry + rh + S2 * 0.024f, sh2 = S2 * 0.070f, scw = rw / 3f;
        String[][] st = {{r.shotsFor + " - " + r.shotsAgainst, "التسديدات"}, {r.possFor + "%", "الاستحواذ"}, {r.savesFor + " - " + r.savesAgainst, "التصديات"}};
        for (int i = 0; i < 3; i++) {
            float sx = rx + rw - (i + 1) * scw;
            card(sx + S2 * 0.008f, sy2, scw - S2 * 0.016f, sh2, CARD2);
            line(st[i][0], sx + scw / 2, sy2 + sh2 * 0.52f, scw * 0.8f, sh2 * 0.40f, TEXT, Paint.Align.CENTER);
            line(st[i][1], sx + scw / 2, sy2 + sh2 * 0.84f, scw * 0.86f, sh2 * 0.20f, MUTED, Paint.Align.CENTER);
        }
        line("الرقم الأول لك والثاني للخصم", cx + cw / 2, sy2 + sh2 + S2 * 0.022f, cw * 0.6f, S2 * 0.018f, MUTED, Paint.Align.CENTER);
        float yy = sy2 + sh2 + S2 * 0.062f;
        if (r.extra != null) { text(r.extra, cx + cw / 2, yy, S2 * 0.032f, ACCENT, Paint.Align.CENTER); yy += S2 * 0.042f; }
        if (mode == 1 && r.chestCards == null) { text(r.win ? "أنجزت التحدي" : "حاول مجدداً", cx + cw / 2, yy, S2 * 0.030f, r.win ? ACCENT : MUTED, Paint.Align.CENTER); yy += S2 * 0.042f; }
        if (r.chestCards != null) {
            String[] tier = {"صندوق برونزي", "صندوق فضي", "صندوق ذهبي"};
            text(tier[r.chestTier], cx + cw / 2, yy, S2 * 0.026f, MUTED, Paint.Align.CENTER); yy += S2 * 0.040f;
            int[] cnt = new int[12]; for (int x : r.chestChars) cnt[x]++;
            StringBuilder sb = new StringBuilder(); for (int i = 0; i < 12; i++) if (cnt[i] > 0) sb.append(Meta.CHARS[i].name).append(" ×").append(cnt[i]).append("   ");
            line(sb.toString(), cx + cw / 2, yy, cw * 0.86f, S2 * 0.026f, TEXT, Paint.Align.CENTER); yy += S2 * 0.040f;
            if (r.unlockedNext && mode == 0) { text("فتحتَ الخصم التالي", cx + cw / 2, yy, S2 * 0.028f, ACCENT, Paint.Align.CENTER); yy += S2 * 0.040f; }
        }
        float bh = S2 * 0.090f, bw = (cw - 2 * g - 2 * (S2 * 0.035f)) / 3f, by = Math.min(cy + ch - S2 * 0.050f - bh, yy + S2 * 0.022f);
        float bx = cx + S2 * 0.035f;
        boolean hasNext = (mode == 3 && !meta.lgOver()) || (mode != 2 && mode != 3 && r.win && ((mode == 0 && oppIdx < Meta.LADDER.length - 1) || (mode == 1 && chalIdx < Meta.CHALS.length - 1)));
        if (hasNext) {
            button(mode == 3 ? "الجولة التالية" : "التالي", bx, by, bw, bh, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { if (mode == 1) startChallenge(chalIdx + 1); else if (mode == 3) startLeagueMatch(); else startMatch(oppIdx + 1); } }); } });
            button("إعادة", bx + bw + g, by, bw, bh, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { restart(); } }); } });
            button("القائمة", bx + 2 * (bw + g), by, bw, bh, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } });
        } else {
            button(mode == 2 ? "الكأس" : mode == 3 ? "الدوري" : "إعادة", bx, by, bw, bh, ACCENT, new Runnable() { public void run() { click(new Runnable() { public void run() { if (mode == 2) screen = S_CUP; else if (mode == 3) screen = S_LEAGUE; else restart(); } }); } });
            button("المسيرة", bx + bw + g, by, bw, bh, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = mode == 1 ? S_CHALS : mode == 3 ? S_LEAGUE : S_LADDER; } }); } });
            button("القائمة", bx + 2 * (bw + g), by, bw, bh, CARD2, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } });
        }
    }

    // ---------------- INPUT ----------------
    @Override public boolean onTouchEvent(MotionEvent e) {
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
    void drainEvents() { for (Sim.Ev ev : sim.events) handleEvent(ev); }
    void down(int id, float x, float y) {
        if (screen != S_MATCH) { hitButtons(x, y); return; }
        if (sim != null && !paused && replaying(sim)) { sim.pause = Math.min(sim.pause, 0.7f); rep = null; return; }
        if (paused) { hitButtons(x, y); return; }
        if (sim == null || sim.over) return;
        if (hitButtons(x, y)) return; // pause button
        int pw = hitPower(x, y);
        if (pw >= 0) { if (sim.usePower(0, pw)) { sfx.play(Sfx.CLICK); buzz(40); } drainEvents(); return; }
        if (diveOn && sim.active != null && sim.active.isKeeper() && Math.hypot(x - lbX(), y - lbY()) > lbR() * 1.25f && Math.hypot(x - bigX(), y - bigY()) > bigR() * 1.15f && Math.hypot(x - smX(), y - smY()) > smR() * 1.25f) {
            int dir = Math.hypot(x - dvx[1], y - dvy[1]) < Math.hypot(x - dvx[0], y - dvy[0]) ? 1 : -1;
            if (sim.keeperDive(dir)) buzz(60); drainEvents(); return;
        }
        if (Math.hypot(x - lbX(), y - lbY()) < lbR() * 1.25f) {
            if (hasBall(sim)) { chargeId = id; charging = true; chargeT = 0; chargeLob = true; }
            return;
        }
        if (Math.hypot(x - bigX(), y - bigY()) < bigR() * 1.15f) {
            if (hasBall(sim)) { chargeId = id; charging = true; chargeT = 0; chargeLob = false; }
            else if (sim.active != null && sim.active.isKeeper() && sim.keeperMode == 2) { if (sim.keeperDive(0)) buzz(60); drainEvents(); }
            else { if (sim.userTackle()) buzz(60); drainEvents(); }
            return;
        }
        if (Math.hypot(x - smX(), y - smY()) < smR() * 1.25f) {
            if (hasBall(sim)) { if (sim.userPass(wjx(), wjy())) buzz(30); }
            else { sim.userSwitch(); buzz(20); }
            drainEvents(); return;
        }
        if (x < W * 0.45f && joyId == -1) { joyId = id; joyOx = x; joyOy = y; joyX = joyY = 0; sim.moveX = sim.moveY = 0; }
    }
    float wjx() { return joyX * r3.rX + (-joyY) * r3.hfX; } float wjy() { return joyX * r3.rZ + (-joyY) * r3.hfZ; }
    void applyJoy() {
        if (sim == null) return; if (joyId == -1) { sim.moveX = sim.moveY = 0; return; }
        float jm = (float) Math.hypot(joyX, joyY), bst = Math.min(1.25f, 1f + 0.25f / Math.max(jm, 0.3f));
        sim.moveX = wjx() * bst; sim.moveY = wjy() * bst;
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
                if (chargeLob ? sim.userLob(Sim.clamp(chargeT / 0.45f, 0.35f, 1f), aim) : sim.userShoot(Sim.clamp(chargeT / 0.45f, 0.3f, 1f), aim)) buzz(50);
                drainEvents();
            }
            charging = false; chargeLob = false;
        }
    }
    // ---------------- lifecycle ----------------
    public void onPause2() { if (screen == S_MATCH && sim != null && !sim.over) paused = true; }
}

