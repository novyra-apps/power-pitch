import io

old = open('/home/sandbox/pp/src/ppitch/GameView.java', encoding='utf-8').read().split('\n')
menu = open('/home/sandbox/pp/parts/menu.txt', encoding='utf-8').read().rstrip('\n')
match = open('/home/sandbox/pp/parts/match.txt', encoding='utf-8').read().rstrip('\n')
inp = open('/home/sandbox/pp/parts/input.txt', encoding='utf-8').read().rstrip('\n')

fields = '''    static final int S_MENU = 0, S_LADDER = 1, S_SQUAD = 2, S_MISSIONS = 3, S_SETTINGS = 4, S_MATCH = 5, S_RESULT = 6, S_CHALS = 7;
    // AdMob rewarded TEST unit id (Google's public sample). No SDK is wired in this build: the ad is a placeholder screen.
    public static final String ADMOB_TEST_REWARDED = "ca-app-pub-3940256099942544/5224354917";

    final Meta meta; final Sfx sfx; final Vibrator vib;
    int screen = S_MENU, tab = 0, selChar = 0; int oppIdx = 0;
    int mode = 0, chalIdx = 0; // 0 = ladder match, 1 = challenge
    Sim sim; Meta.Result result; long lastNs; float acc; float anim;
    boolean paused, tutorial; int tutPage; float adTimer = -1; String toast = ""; float toastT;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF rf = new RectF(); final Path path = new Path();
    static class Btn { RectF r; Runnable a; Btn(RectF r, Runnable a) { this.r = r; this.a = a; } }
    List<Btn> btns = new ArrayList<Btn>(), liveBtns = new ArrayList<Btn>();
    static class Part { float x, y, vx, vy, life, max, size; int c, kind; }
    List<Part> parts = new ArrayList<Part>(); Random rnd = new Random(3);
    float W, H;
    // input: floating joystick (left half of screen) + charge-to-shoot big button
    int joyId = -1, chargeId = -1; float joyOx, joyOy, joyX, joyY; boolean charging; float chargeT;
    // match presentation state
    final float[][] trail = new float[12][3]; int trailN;
    float shakeT, shakeAmp, bannerT, matchT; String bannerText; int bannerCol; boolean bigBanner, hintsOn;
    // stadium crowd
    final float[] crowdX = new float[1050], crowdY = new float[1050], crowdP = new float[1050]; final int[] crowdC = new int[1050]; int crowdN, crowdW;
    boolean resultPlayed;
'''

ondraw = '''    @Override protected void onDraw(Canvas canvas) {
        c = canvas; W = getWidth(); H = getHeight();
        long now = System.nanoTime(); float dt = Math.min(0.05f, (now - lastNs) / 1e9f); lastNs = now; anim += dt;
        btns = new ArrayList<Btn>();
        if (toastT > 0) toastT -= dt;
        for (int i = parts.size() - 1; i >= 0; i--) { Part q = parts.get(i); q.life -= dt; q.x += q.vx * dt; q.y += q.vy * dt; q.vy += (q.kind == 2 ? 500 : 120) * dt; if (q.life <= 0) parts.remove(i); }
        switch (screen) {
            case S_MENU: drawMenu(); break; case S_LADDER: drawLadder(); break; case S_SQUAD: drawSquad(); break;
            case S_MISSIONS: drawMissions(); break; case S_SETTINGS: drawSettings(); break; case S_CHALS: drawChals(); break;
            case S_MATCH: updateMatch(dt); drawMatch(); break; case S_RESULT: drawResult(); break;
        }
        if (adTimer >= 0) { adTimer -= dt; drawAd(); if (adTimer < 0) { meta.addCoins(50); say("+50 عملة"); sfx.play(Sfx.WIN); } }
        if (toastT > 0 && adTimer < 0) { float sz = fit(toast, W * 0.8f, H * 0.055f); tp.setTextSize(sz); float tw = tp.measureText(toast) + 40; panel(W / 2 - tw / 2, H * 0.86f, tw, sz * 1.9f, 0xDD000000); text(toast, W / 2, H * 0.86f + sz * 1.35f, sz, 0xFFFFFFFF, Paint.Align.CENTER); }
        liveBtns = btns; invalidate();
    }
'''

result = '''    // ---------------- RESULT ----------------
    void drawResult() {
        bg(); Meta.Result r = result; if (r == null) return;
        String t = r.win ? "فوز!" : r.draw ? "تعادل" : "خسارة"; text(t, W / 2, H * 0.2f, H * 0.16f, r.win ? 0xFFFFD54F : (r.draw ? 0xFFB0BEC5 : 0xFFFF8A80), Paint.Align.CENTER);
        text(r.goalsFor + " - " + r.goalsAgainst, W / 2, H * 0.34f, H * 0.12f, 0xFFFFFFFF, Paint.Align.CENTER);
        text("+" + r.coins + " عملة" + (mode == 0 ? "   " + (r.trophyDelta >= 0 ? "+" : "") + r.trophyDelta + " كأس" : ""), W / 2, H * 0.44f, H * 0.055f, 0xFFFFE082, Paint.Align.CENTER);
        if (mode == 1) text(r.win ? "أنجزت التحدي!" : "حاول مجدداً لإنجاز التحدي", W / 2, H * 0.51f, H * 0.05f, 0xFF80DEEA, Paint.Align.CENTER);
        if (r.chestCards != null) {
            float yy = mode == 1 ? H * 0.59f : H * 0.53f;
            String[] tier = {"صندوق برونزي", "صندوق فضي", "صندوق ذهبي"}; text(tier[r.chestTier] + ": " + r.chestCards.length + " بطاقات", W / 2, yy, H * 0.05f, 0xFF80DEEA, Paint.Align.CENTER);
            int[] cnt = new int[12]; for (int x : r.chestChars) cnt[x]++; StringBuilder sb = new StringBuilder(); for (int i = 0; i < 12; i++) if (cnt[i] > 0) sb.append(Meta.CHARS[i].name).append(" ×").append(cnt[i]).append("   ");
            text(sb.toString(), W / 2, yy + H * 0.07f, fit(sb.toString(), W * 0.9f, H * 0.045f), 0xFFFFFFFF, Paint.Align.CENTER);
            if (r.unlockedNext && mode == 0) text("فتحتَ الخصم التالي!", W / 2, yy + H * 0.14f, H * 0.05f, 0xFF81C784, Paint.Align.CENTER);
        }
        float bw = W * 0.25f;
        button("إعادة", W * 0.08f, H * 0.78f, bw, H * 0.12f, 0xFF2E7BE8, new Runnable() { public void run() { click(new Runnable() { public void run() { restart(); } }); } });
        if (r.win && ((mode == 0 && oppIdx < Meta.LADDER.length - 1) || (mode == 1 && chalIdx < Meta.CHALS.length - 1)))
            button("التالي", W * 0.375f, H * 0.78f, bw, H * 0.12f, 0xFF1E9E5A, new Runnable() { public void run() { click(new Runnable() { public void run() { if (mode == 1) startChallenge(chalIdx + 1); else startMatch(oppIdx + 1); } }); } });
        button("القائمة", W * 0.67f, H * 0.78f, bw, H * 0.12f, 0xFF455A7C, new Runnable() { public void run() { click(new Runnable() { public void run() { screen = S_MENU; } }); } });
        for (Part q : parts) { p.setColor(q.c); c.drawRect(q.x, q.y, q.x + q.size, q.y + q.size * 0.6f, p); }
    }
'''

out = []
out += old[0:14]            # 1-14: imports + class decl
out += fields.split('\n')   # replaces 15-34
out += old[34:38]           # 35-38: constructor
out += old[38:67]           # 39-67: helpers through currency
out += ondraw.split('\n')   # replaces 69-84 (onDraw)
out += menu.split('\n')     # replaces 85-112 (MENU + drawAd)
out += old[112:233]         # 113-233: LADDER, SQUAD, MISSIONS, SETTINGS
out += match.split('\n')    # replaces 234-370 (MATCH)
out += result.split('\n')   # replaces 371-389 (RESULT)
out += inp.split('\n')      # replaces 390-442 (INPUT)
out += old[442:]            # 443-end: lifecycle + closing brace

src = '\n'.join(out)
# ladder label overlap fix
src = src.replace('text("زعيم", x + cw / 2, y + ch * 0.82f', 'text("زعيم", x + cw / 2, y + ch * 0.80f')
src = src.replace('text(i < open ? "✓" : "", x + cw / 2, y + ch * 0.84f', 'text(i < open ? "✓" : "", x + cw / 2, y + ch * 0.80f')
src = src.replace('text("مقفل", x + cw / 2, y + ch * 0.9f', 'text("مقفل", x + cw / 2, y + ch * 0.94f')

open('/home/sandbox/pp/src/ppitch/GameView.java', 'w', encoding='utf-8').write(src)
print('assembled', len(src), 'bytes')
