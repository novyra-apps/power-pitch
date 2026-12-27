package ppitch;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;

/** Software 3D renderer: true perspective camera, near-plane clipped polygons for the stadium and pitch,
 *  and skeleton characters (3D joint positions, smooth capsule limbs) drawn far-to-near. */
public class Render3D {
    int vw, vh; float focal, cx0, cy0, zoom = 1f, shX, shY;
    float camX, camY, camZ;
    float flX = 30f, flZ = 30f;   // smoothed follow point for the behind-the-ball camera
    float rX, rZ, uX, uY, uZ, fX, fY, fZ;
    float smX = 50, smZ = 30; int view; float hfX, hfZ;
    float lkX = 50, lkY = 1, lkZ = 30; boolean camInit;
    Canvas c; Paint p; Path path;
    static final float NEAR = 1.2f;

    void setViewport(int w, int h) { vw = w; vh = h; cx0 = w / 2f; cy0 = h * 0.52f; focal = (h * 0.5f) / (float) Math.tan(Math.toRadians(25)); }

    /** view -1 = automatic (picks the angle for the moment), 0..4 = the angles the player picks. */
    void updateCamera(Sim s, float dt, float zoomT, float shakeX, float shakeY) {
        float bx = s.ball.owner != null ? s.ball.owner.x : s.ball.x;
        float bz = s.ball.owner != null ? s.ball.owner.y : s.ball.y;
        if (s.active != null && s.ball.owner == s.active) bx += s.active.fx * 6f;
        float want = Sim.clamp(bx, 30f, 70f);
        float wantZ = Sim.clamp(30f + (bz - 30f) * 0.30f, 24f, 36f);
        float k = Math.min(1f, dt * 4.5f);
        smX += (want - smX) * k; smZ += (wantZ - smZ) * k;
        float kf = Math.min(1f, dt * 5f);
        flX += (Sim.clamp(bx, 6f, 96f) - flX) * kf;
        flZ += (Sim.clamp(bz, 8f, 52f) - flZ) * kf;
        int v = view < 0 ? autoView(s) : view;
        float tx, ty, tz, lx, ly, lz;
        if (v == 1) { tx = smX; ty = 9.5f; tz = -13f; lx = smX; ly = 1.0f; lz = smZ + 6f; }
        else if (v == 2) { float cz = 30f + (smZ - 30f) * 0.25f; tx = -30f + (smX - 50f) * 0.15f; ty = 21f; tz = cz; lx = 56f + (smX - 50f) * 0.3f; ly = 0f; lz = cz; }
        else if (v == 3) { // high wide: most of the pitch on screen, easy to read the shape
            tx = Sim.clamp(flX - 30f, -26f, 46f); ty = 33f; tz = 30f + (flZ - 30f) * 0.30f;
            lx = flX + 8f; ly = 0f; lz = 30f + (flZ - 30f) * 0.55f;
        }
        else if (v == 5) { // side line: the move reads left to right across the frame
            tx = Sim.clamp(flX, 20f, 80f); ty = 13f; tz = -19f;
            lx = Sim.clamp(flX + 3f, 8f, 92f); ly = 1.2f; lz = 30f + (flZ - 30f) * 0.40f;
        }
        else if (v == 6) { // from above: every position on the pitch visible at once
            tx = Sim.clamp(flX - 2f, 6f, 94f); ty = 48f; tz = Sim.clamp(flZ, 10f, 50f) - 26f;
            lx = flX; ly = 0f; lz = flZ;
        }
        else if (v == 7) { // broadcast: the whole pitch, like watching a match on TV
            tx = 18f; ty = 40f; tz = -30f;
            lx = 52f; ly = 0f; lz = 30f;
        }
        else if (v == 4) { // tight follow: low, close, the ball fills the frame
            tx = Sim.clamp(flX - 13f, -10f, 74f); ty = 6.4f; tz = 30f + (flZ - 30f) * 0.62f;
            lx = flX + 12f; ly = 1.4f; lz = 30f + (flZ - 30f) * 0.80f;
        }
        else {
            // behind the ball, looking down the pitch: the goal you attack stays on screen
            tx = Sim.clamp(flX - 21f, -22f, 62f);
            ty = 9.6f + Sim.clamp((flX - tx) / 36f, 0f, 1f) * 3.2f;
            tz = 30f + (flZ - 30f) * 0.52f;
            lx = flX + 15f; ly = 1.6f; lz = 30f + (flZ - 30f) * 0.88f;
        }
        if (!camInit) { camX = tx; camY = ty; camZ = tz; lkX = lx; lkY = ly; lkZ = lz; camInit = true; }
        else {
            // a chosen angle tracks tightly; the automatic one glides so a switch is never a jump cut
            float kc = Math.min(1f, dt * (view >= 0 ? 9f : 2.6f));
            camX += (tx - camX) * kc; camY += (ty - camY) * kc; camZ += (tz - camZ) * kc;
            lkX += (lx - lkX) * kc; lkY += (ly - lkY) * kc; lkZ += (lz - lkZ) * kc;
        }
        lookAt(lkX, lkY, lkZ);
        zoom += (zoomT - zoom) * Math.min(1f, dt * 6f);
        shX = shakeX; shY = shakeY;
    }
    /** Automatic angle: tight and low in the attacking third, high and wide in midfield, behind the goal when defending. */
    int autoView(Sim s) {
        float bx = s.ball.owner != null ? s.ball.owner.x : s.ball.x;
        if (bx > 70f) return 4;
        if (bx < 30f) return 2;
        return 3;
    }
    void lookAt(float tx, float ty, float tz) {
        fX = tx - camX; fY = ty - camY; fZ = tz - camZ;
        float l = (float) Math.sqrt(fX * fX + fY * fY + fZ * fZ); fX /= l; fY /= l; fZ /= l;
        rX = fZ; rZ = -fX; l = (float) Math.sqrt(rX * rX + rZ * rZ); rX /= l; rZ /= l;
        hfX = fX; hfZ = fZ; float hl = (float) Math.sqrt(hfX * hfX + hfZ * hfZ); if (hl > 1e-4f) { hfX /= hl; hfZ /= hl; }
        uX = fY * rZ; uY = fZ * rX - fX * rZ; uZ = -fY * rX;
    }
    boolean proj(float x, float y, float z, float[] o) {
        float dx = x - camX, dy = y - camY, dz = z - camZ;
        float cz = dx * fX + dy * fY + dz * fZ; if (cz < NEAR) return false;
        float cx = dx * rX + dz * rZ, cy = dx * uX + dy * uY + dz * uZ;
        float f = focal * zoom / cz;
        o[0] = cx0 + cx * f + shX; o[1] = cy0 - cy * f + shY; o[2] = cz; return true;
    }
    float worldToPx(float w, float depth) { return w * focal * zoom / Math.max(NEAR, depth); }
    float depth(float x, float z) { return (x - camX) * fX + (z - camZ) * fZ; }

    // ---------- near-plane clipped polygon ----------
    final float[] bufA = new float[48], bufB = new float[48];
    void poly(float[] v, int n, int col) {
        // to view space
        for (int i = 0; i < n; i++) {
            float dx = v[i * 3] - camX, dy = v[i * 3 + 1] - camY, dz = v[i * 3 + 2] - camZ;
            bufA[i * 3] = dx * rX + dz * rZ; bufA[i * 3 + 1] = dx * uX + dy * uY + dz * uZ; bufA[i * 3 + 2] = dx * fX + dy * fY + dz * fZ;
        }
        int m = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n; float za = bufA[i * 3 + 2], zb = bufA[j * 3 + 2];
            boolean ia = za >= NEAR, ib = zb >= NEAR;
            if (ia) { bufB[m * 3] = bufA[i * 3]; bufB[m * 3 + 1] = bufA[i * 3 + 1]; bufB[m * 3 + 2] = za; m++; }
            if (ia != ib) { float t = (NEAR - za) / (zb - za);
                bufB[m * 3] = bufA[i * 3] + (bufA[j * 3] - bufA[i * 3]) * t; bufB[m * 3 + 1] = bufA[i * 3 + 1] + (bufA[j * 3 + 1] - bufA[i * 3 + 1]) * t; bufB[m * 3 + 2] = NEAR; m++; }
        }
        if (m < 3) return;
        float f = focal * zoom; path.rewind();
        for (int i = 0; i < m; i++) { float z = bufB[i * 3 + 2]; float sx = cx0 + bufB[i * 3] * f / z + shX, sy = cy0 - bufB[i * 3 + 1] * f / z + shY; if (i == 0) path.moveTo(sx, sy); else path.lineTo(sx, sy); }
        path.close(); p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(col); c.drawPath(path, p);
    }
    final float[] qv = new float[12];
    void quad(float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz, int col) {
        qv[0] = ax; qv[1] = ay; qv[2] = az; qv[3] = bx; qv[4] = by; qv[5] = bz; qv[6] = cx; qv[7] = cy; qv[8] = cz; qv[9] = dx; qv[10] = dy; qv[11] = dz; poly(qv, 4, col);
    }
    void flat(float x1, float z1, float x2, float z2, float y, int col) { quad(x1, y, z1, x2, y, z1, x2, y, z2, x1, y, z2, col); }
    void strip(float ax, float az, float bx, float bz, float w, int col) {
        float dx = bx - ax, dz = bz - az; float l = (float) Math.sqrt(dx * dx + dz * dz); if (l < 1e-5f) return;
        float px = -dz / l * w / 2f, pz = dx / l * w / 2f;
        quad(ax - px, 0.05f, az - pz, bx - px, 0.05f, bz - pz, bx + px, 0.05f, bz + pz, ax + px, 0.05f, az + pz, col);
    }
    void ring(float cx, float cz, float rad, float w, int col) {
        int seg = 28; float px0 = cx + rad, pz0 = cz;
        for (int i = 1; i <= seg; i++) { float a = (float) (i * Math.PI * 2 / seg); float x = cx + (float) Math.cos(a) * rad, z = cz + (float) Math.sin(a) * rad; strip(px0, pz0, x, z, w, col); px0 = x; pz0 = z; }
    }
    final float[] P1 = new float[3], P2 = new float[3];
    /** Round-capped limb between 3D points with outline. */
    void cap(float x1, float y1, float z1, float x2, float y2, float z2, float w, int col) {
        if (!proj(x1, y1, z1, P1) || !proj(x2, y2, z2, P2)) return;
        float wp = worldToPx(w, (P1[2] + P2[2]) * 0.5f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setShader(null);
        p.setStrokeWidth(wp + Math.max(2f, wp * 0.22f)); p.setColor(shade(col, 0.45f)); c.drawLine(P1[0], P1[1], P2[0], P2[1], p);
        p.setStrokeWidth(wp); p.setColor(col); c.drawLine(P1[0], P1[1], P2[0], P2[1], p);
        p.setStrokeWidth(wp * 0.32f); p.setColor(shade(col, 1.22f)); c.drawLine(P1[0] - wp * 0.14f, P1[1] - wp * 0.1f, P2[0] - wp * 0.14f, P2[1] - wp * 0.1f, p);
        p.setStrokeCap(Paint.Cap.BUTT); p.setStyle(Paint.Style.FILL);
    }
    void line3(float x1, float y1, float z1, float x2, float y2, float z2, float px, int col) {
        if (!proj(x1, y1, z1, P1) || !proj(x2, y2, z2, P2)) return;
        p.setStyle(Paint.Style.STROKE); p.setShader(null); p.setStrokeWidth(px); p.setColor(col); c.drawLine(P1[0], P1[1], P2[0], P2[1], p); p.setStyle(Paint.Style.FILL);
    }
    void ball3(float x, float y, float z, float r, int col, int rim) {
        if (!proj(x, y, z, P1)) return; float rp = worldToPx(r, P1[2]);
        p.setStyle(Paint.Style.FILL); p.setShader(new RadialGradient(P1[0] - rp * 0.3f, P1[1] - rp * 0.35f, rp * 1.5f, shade(col, 1.25f), shade(col, 0.7f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(P1[0], P1[1], rp, p); p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1.5f, rp * 0.12f)); p.setColor(rim); c.drawCircle(P1[0], P1[1], rp, p); p.setStyle(Paint.Style.FILL);
    }
    void shadow(float x, float z, float rx, float rz, int col) {
        for (int i = 0; i < 12; i++) { float a = (float) (i * Math.PI * 2 / 12); qv[0] = 0; }
        float[] v = new float[36]; for (int i = 0; i < 12; i++) { float a = (float) (i * Math.PI * 2 / 12); v[i * 3] = x + (float) Math.cos(a) * rx; v[i * 3 + 1] = 0.04f; v[i * 3 + 2] = z + (float) Math.sin(a) * rz; }
        poly(v, 12, col);
    }
    static int shade(int col, float f) {
        int a = (col >>> 24) & 0xFF; int r = Math.min(255, (int) (((col >> 16) & 0xFF) * f)), g = Math.min(255, (int) (((col >> 8) & 0xFF) * f)), b = Math.min(255, (int) ((col & 0xFF) * f));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // ---------- scene ----------
    static final int[] GRASS1 = {0xFF35C457, 0xFF35C457, 0xFF35C457, 0xFF35C457};
    static final int[] GRASS2 = {0xFF1E9A3C, 0xFF1E9A3C, 0xFF1E9A3C, 0xFF1E9A3C};
    static final int[] APRON = {0xFF17782F, 0xFF17782F, 0xFF17782F, 0xFF17782F};
    static final int[] LINE = {0xFFF4FFF4, 0xFFF4FFF4, 0xFFF4FFF4, 0xFFF4FFF4};
    static final int[] CROWD = {0xFFE53935, 0xFF1E88E5, 0xFFFDD835, 0xFFF5F5F5, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF90A4AE};

    void scene(Canvas cv, Paint pp, Path pa, int arena, float anim, float excite) {
        c = cv; p = pp; path = pa; int a = arena % 4;
        stadium(a, anim, excite);
        // pitch
        flat(-90, -60, 190, 120, -0.03f, 0xFF1A2438); flat(-28, -16, 128, 76, -0.01f, 0xFF2B3550); flat(-16, -12, 116, 76, 0f, APRON[a]);
        for (int i = 0; i < 12; i++) flat(i * 100f / 12f, 0, (i + 1) * 100f / 12f, 60, 0.01f, i % 2 == 0 ? GRASS1[a] : GRASS2[a]);
        // finer mowing bands (cross cut) and soft floodlight pools / edge shading
        for (int j = 0; j < 6; j++) flat(0, j * 10f, 100, j * 10f + 5f, 0.012f, 0x0F000000 | (j % 2 == 0 ? 0x000000 : 0xFFFFFF) & 0x0);
        for (int j = 0; j < 6; j += 2) flat(0, j * 10f, 100, j * 10f + 10f, 0.014f, 0x14000000);
        flat(0, 0, 100, 4f, 0.016f, 0x26000000); flat(0, 56f, 100, 60f, 0.016f, 0x26000000);
        flat(0, 0, 6f, 60, 0.016f, 0x1E000000); flat(94f, 0, 100, 60, 0.016f, 0x1E000000);
        int lc = LINE[a]; float w = 0.32f;
        strip(0, 0, 100, 0, w, lc); strip(100, 0, 100, 60, w, lc); strip(100, 60, 0, 60, w, lc); strip(0, 60, 0, 0, w, lc);
        strip(50, 0, 50, 60, w, lc); ring(50, 30, 8f, w, lc);
        float[][] bx = {{0, 14, 14, 46}, {100, 14, 86, 46}, {0, 24, 5, 36}, {100, 24, 95, 36}};
        for (float[] b : bx) { strip(b[0], b[1], b[2], b[1], w, lc); strip(b[2], b[1], b[2], b[3], w, lc); strip(b[2], b[3], b[0], b[3], w, lc); }
        flat(49.6f, 29.6f, 50.4f, 30.4f, 0.06f, lc);
        // low ad boards along the near touchline and behind the goal lines
        for (int i = 0; i < 9; i++) { float x = -4 + i * 12f; int bc = new int[]{0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF6A1B9A}[(i + 2) % 4];
            quad(x, 0, -3.2f, x + 11.6f, 0, -3.2f, x + 11.6f, 0.9f, -3.2f, x, 0.9f, -3.2f, bc);
            quad(x + 0.4f, 0.55f, -3.25f, x + 11.2f, 0.55f, -3.25f, x + 11.2f, 0.75f, -3.25f, x + 0.4f, 0.75f, -3.25f, 0xFFFFFFFF); }
        goalBack(0); goalBack(1);
    }
    void stadium(int a, float anim, float excite) {
        int wall = a == 3 ? 0xFF1C1650 : 0xFF1B2A44;
        int t1 = a == 3 ? 0xFF3A3190 : 0xFF2E4466, t2 = a == 3 ? 0xFF2F2878 : 0xFF263A5A;
        // far stand: back wall and 3 raked tiers
        quad(-30, 0, 86, 130, 0, 86, 130, 17, 86, -30, 17, 86, wall);
        float wave = excite > 0 ? 9f : 2.0f, amp = excite > 0 ? 0.5f : 0.08f;
        Random r = new Random(5);
        for (int k = 2; k >= 0; k--) {
            float z0 = 66f + k * 6.2f, y0 = 0.4f + k * 3.6f;
            quad(-30, y0 - 3.6f, z0, 130, y0 - 3.6f, z0, 130, y0, z0, -30, y0, z0, shade(wall, 0.9f)); // riser
            quad(-30, y0, z0, 130, y0, z0, 130, y0 + 3.4f, z0 + 6.2f, -30, y0 + 3.4f, z0 + 6.2f, k % 2 == 0 ? t1 : t2); // rake
            for (int row = 0; row < 3; row++) {
                float u = 0.2f + row * 0.28f; float zz = z0 + 6.2f * u, yy = y0 + 3.4f * u + 0.5f;
                for (float x = -26; x < 126; x += 1.55f) { int cc = CROWD[r.nextInt(8)]; float ph = r.nextFloat() * 6.28f; float xx = x + r.nextFloat() * 0.5f;
                    float bob = (float) Math.sin(anim * wave + ph) * amp;
                    if (!proj(xx, yy + bob + 0.55f, zz, P1)) continue; float rp = worldToPx(0.5f, P1[2]);
                    p.setColor(shade(cc, 0.62f)); c.drawCircle(P1[0], P1[1] + rp * 0.9f, rp * 0.95f, p);
                    p.setColor(shade(cc, 0.85f)); c.drawCircle(P1[0], P1[1], rp * 0.62f, p); }
            }
        }
        // ad boards in front of the far stand
        for (int i = 0; i < 9; i++) { float x = -4 + i * 12f; int bc = new int[]{0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF6A1B9A}[i % 4];
            quad(x, 0, 62.2f, x + 11.6f, 0, 62.2f, x + 11.6f, 1.5f, 62.2f, x, 1.5f, 62.2f, bc); }
        // light towers
        for (int k = 0; k < 2; k++) { float fx = k == 0 ? -20 : 120; cap(fx, 0, 70, fx, 22, 70, 0.9f, 0xFF445468);
            if (proj(fx, 22.5f, 70, P1)) { float rr = worldToPx(9f, P1[2]); p.setShader(new RadialGradient(P1[0], P1[1], rr, 0x88FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(P1[0], P1[1], rr, p); p.setShader(null); }
            cap(fx - 2.5f, 22.5f, 70, fx + 2.5f, 22.5f, 70, 1.4f, 0xFFECEFF1); }
        // side stands (outer to inner)
        for (int side = 0; side < 2; side++) {
            float dir = side == 0 ? -1 : 1; float x0 = side == 0 ? -3 : 103;
            for (int k = 2; k >= 0; k--) {
                float xa = x0 + dir * (k * 5.2f), ya = k * 3.2f, xb = xa + dir * 5.2f;
                quad(xa, ya, -6, xa, ya, 66, xb, ya + 3.2f, 66, xb, ya + 3.2f, -6, k % 2 == 0 ? t1 : t2);
                quad(xa, 0, -6, xa, 0, 66, xa, ya, 66, xa, ya, -6, shade(wall, 0.9f));
                for (int row = 0; row < 2; row++) { float u = 0.3f + row * 0.4f; float xx = xa + dir * 5.2f * u, yy = ya + 3.2f * u + 0.5f;
                    for (float z = -4; z < 65; z += 1.7f) { int cc = CROWD[r.nextInt(8)]; float ph = r.nextFloat() * 6.28f; float bob = (float) Math.sin(anim * wave + ph) * amp;
                        if (!proj(xx, yy + bob + 0.55f, z + r.nextFloat() * 0.5f, P1)) continue; float rp = worldToPx(0.5f, P1[2]);
                        p.setColor(shade(cc, 0.62f)); c.drawCircle(P1[0], P1[1] + rp * 0.9f, rp * 0.95f, p);
                        p.setColor(shade(cc, 0.85f)); c.drawCircle(P1[0], P1[1], rp * 0.62f, p); } }
            }
        }
    }
    void goalBack(int side) {
        float gx = side == 0 ? 0 : 100, dir = side == 0 ? -1 : 1; float z1 = 30 - Sim.GOAL_HALF, z2 = 30 + Sim.GOAL_HALF, h = 2.7f, dep = 3.2f;
        quad(gx + dir * dep, 0, z1, gx + dir * dep, h * 0.85f, z1, gx + dir * dep, h * 0.85f, z2, gx + dir * dep, 0, z2, 0x30FFFFFF);
        quad(gx, h, z1, gx + dir * dep, h * 0.85f, z1, gx + dir * dep, h * 0.85f, z2, gx, h, z2, 0x26FFFFFF);
        quad(gx, 0, z2, gx, h, z2, gx + dir * dep, h * 0.85f, z2, gx + dir * dep, 0, z2, 0x22FFFFFF);
        quad(gx, 0, z1, gx + dir * dep, 0, z1, gx + dir * dep, h * 0.85f, z1, gx, h, z1, 0x22FFFFFF);
        for (int i = 0; i <= 8; i++) { float z = z1 + (z2 - z1) * i / 8f; line3(gx + dir * dep, 0, z, gx + dir * dep, h * 0.85f, z, 1.2f, 0x66FFFFFF); line3(gx, h, z, gx + dir * dep, h * 0.85f, z, 1.2f, 0x55FFFFFF); }
        for (int i = 1; i < 4; i++) line3(gx + dir * dep, h * 0.85f * i / 4f, z1, gx + dir * dep, h * 0.85f * i / 4f, z2, 1.2f, 0x55FFFFFF);
    }
    void goalFront() {
        for (int side = 0; side < 2; side++) {
            float gx = side == 0 ? 0 : 100; float z1 = 30 - Sim.GOAL_HALF, z2 = 30 + Sim.GOAL_HALF, h = 2.7f;
            cap(gx, 0, z1, gx, h, z1, 0.22f, 0xFFF5F5F5); cap(gx, 0, z2, gx, h, z2, 0.22f, 0xFFF5F5F5); cap(gx, h, z1, gx, h, z2, 0.22f, 0xFFF5F5F5);
        }
    }

    // ---------- characters ----------
    int hairStyle = 0; // 0 = mixed, 1..4 forced
    static final float PH = 2.05f;   // player height in metres; the pitch is in metres too (goal 2.7)
    void player(Canvas cv, Paint pp, Path pa, Sim.Player q, int kit, int shorts, int sock, int skin, int hair, float anim, boolean cel) {
        c = cv; p = pp; path = pa;
        float H = q.giant > 0 ? 2.85f : PH, k = H / PH;
        float fx = q.fx, fz = q.fy; float fl = (float) Math.sqrt(fx * fx + fz * fz);
        if (fl < 0.1f) { fx = q.team == 0 ? 1 : -1; fz = 0; fl = 1; } fx /= fl; fz /= fl;
        float sx = -fz, sz = fx;
        float run = Math.min(1f, (float) Math.hypot(q.vx, q.vy) / 9f);
        float sw = (float) Math.sin(q.runPh) * run;
        float kick = q.kickT > 0 ? q.kickT / 0.3f : 0f;
        float diveK = q.isKeeper() && q.diveT > 0 ? Math.min(1f, (0.9f - q.diveT) * 4f) * Math.min(1f, q.diveT * 3f) : 0;
        float slideK = q.slideT > 0 ? Math.min(1f, (0.55f - q.slideT) * 5f) * Math.min(1f, q.slideT * 5f) : 0;
        float ax = 0, ay = 1, az = 0, rootY = 0;
        if (diveK > 0.02f) { float an = diveK * 1.3f, cs = (float) Math.cos(an), sn = (float) Math.sin(an) * q.diveDir; ax = sx * sn; ay = cs; az = sz * sn; rootY = diveK * 0.5f; }
        else if (slideK > 0.02f) { float an = slideK * 1.25f, cs = (float) Math.cos(an), sn = (float) Math.sin(an); ax = fx * sn; ay = cs; az = fz * sn; }
        boolean lying = diveK > 0.4f || slideK > 0.4f;
        float bob = lying ? 0 : (float) Math.abs(Math.sin(q.runPh)) * 0.035f * run * k; if (cel) bob = (float) Math.abs(Math.sin(anim * 9)) * 0.22f;
        float gx = q.x, gy = rootY + bob, gz = q.y;
        shadow(q.x, q.y, 0.60f * k, 0.40f * k, 0x42000000);
        // joints, measured up the body axis (0 = grass, 1 = top of head)
        float hipX = gx + ax * 0.500f * H, hipY = gy + ay * 0.500f * H, hipZ = gz + az * 0.500f * H;
        float cstX = gx + ax * 0.705f * H, cstY = gy + ay * 0.705f * H, cstZ = gz + az * 0.705f * H;
        float shX = gx + ax * 0.800f * H, shY = gy + ay * 0.800f * H, shZ = gz + az * 0.800f * H;
        float nkX = gx + ax * 0.845f * H, nkY = gy + ay * 0.845f * H, nkZ = gz + az * 0.845f * H;
        float hdX = gx + ax * 0.920f * H, hdY = gy + ay * 0.920f * H, hdZ = gz + az * 0.920f * H;
        int far = depth(gx + sx, gz + sz) > depth(gx - sx, gz - sz) ? 1 : -1;
        float swA = lying ? 0 : sw, kA = lying ? 0 : kick;
        int trim = ((kit >> 16 & 255) + (kit >> 8 & 255) + (kit & 255)) > 560 ? shade(kit, 0.55f) : 0xFFF7F7F7;
        // far arm, both legs, then the kit over them
        arm(far, shX, shY, shZ, ax, ay, az, sx, sz, fx, fz, H, swA, cel, kit, skin, q.isKeeper());
        leg(far, hipX, hipY, hipZ, ax, ay, az, sx, sz, fx, fz, H, swA, kA, lying, q.runPh, run, sock, skin);
        leg(-far, hipX, hipY, hipZ, ax, ay, az, sx, sz, fx, fz, H, swA, kA, lying, q.runPh, run, sock, skin);
        // shorts
        cap(hipX + ax * 0.040f * H, hipY + ay * 0.040f * H, hipZ + az * 0.040f * H,
            hipX - ax * 0.082f * H, hipY - ay * 0.082f * H, hipZ - az * 0.082f * H, 0.330f * k, shorts);
        // shirt: waist, chest, shoulder line, collar
        cap(hipX + ax * 0.035f * H, hipY + ay * 0.035f * H, hipZ + az * 0.035f * H, cstX, cstY, cstZ, 0.330f * k, kit);
        cap(cstX, cstY, cstZ, shX, shY, shZ, 0.400f * k, kit);
        cap(shX - sx * 0.155f * k, shY - ay * 0.010f * H, shZ - sz * 0.155f * k,
            shX + sx * 0.155f * k, shY - ay * 0.010f * H, shZ + sz * 0.155f * k, 0.150f * k, kit);
        cap(shX, shY, shZ, nkX, nkY, nkZ, 0.115f * k, trim);
        // number on the back of the shirt
        boolean back = depth(cstX + fx * 0.4f * k, cstZ + fz * 0.4f * k) > depth(cstX, cstZ);
        float numY = gy + ay * 0.625f * H;
        if (back && !lying && proj(cstX + fx * 0.22f * k, numY, cstZ + fz * 0.22f * k, P1)) {
            float ts = worldToPx(0.34f * k, P1[2]);
            if (ts > 9f) {
                p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(ts); p.setFakeBoldText(true);
                p.setShader(null); p.setColor(trim == 0xFFF7F7F7 ? 0xDD1A1A1A : 0xEEFFFFFF);
                c.drawText(String.valueOf(q.num), P1[0], P1[1] + ts * 0.34f, p); p.setFakeBoldText(false);
            }
        }
        arm(-far, shX, shY, shZ, ax, ay, az, sx, sz, fx, fz, H, swA, cel, kit, skin, q.isKeeper());
        // head
        boolean toCam = depth(hdX + fx * 0.1f * k, hdZ + fz * 0.1f * k) < depth(hdX, hdZ);
        float hr = 0.113f * k;
        if (proj(hdX, hdY, hdZ, P1)) {
            float hx = P1[0], hy = P1[1], rp = worldToPx(hr, P1[2]);
            float fxp = 0, fyp = 0; if (proj(hdX + fx * 0.06f * k, hdY - 0.01f * H, hdZ + fz * 0.06f * k, P2)) { fxp = P2[0] - hx; fyp = P2[1] - hy; }
            int st = hairStyle > 0 ? hairStyle - 1 : (q.num + q.team) % 4;
            p.setStyle(Paint.Style.FILL);
            if (!toCam) { skinHead(hx + fxp * 0.7f, hy + fyp * 0.7f, rp * 0.88f, skin); hairHead(hx, hy - rp * 0.05f, rp * 1.03f, hair); }
            else {
                hairHead(hx - fxp * 0.15f, hy - rp * 0.08f, rp * 1.03f, hair);
                skinHead(hx + fxp, hy + fyp + rp * 0.05f, rp * 0.85f, skin);
                float ex = rp * 0.30f, ey = hy + fyp - rp * 0.05f, er = rp * 0.15f;
                p.setColor(0xFFFFFFFF); c.drawCircle(hx + fxp - ex, ey, er, p); c.drawCircle(hx + fxp + ex, ey, er, p);
                p.setColor(0xFF1B1B1B); c.drawCircle(hx + fxp - ex + fxp * 0.06f, ey, er * 0.55f, p); c.drawCircle(hx + fxp + ex + fxp * 0.06f, ey, er * 0.55f, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1.2f, rp * 0.07f)); p.setColor(shade(skin, 0.5f));
                c.drawLine(hx + fxp - ex * 1.5f, ey - er * 1.5f, hx + fxp - ex * 0.5f, ey - er * 1.7f, p);
                c.drawLine(hx + fxp + ex * 0.5f, ey - er * 1.7f, hx + fxp + ex * 1.5f, ey - er * 1.5f, p);
                c.drawArc(hx + fxp - ex * 0.8f, hy + fyp + rp * 0.20f, hx + fxp + ex * 0.8f, hy + fyp + rp * 0.55f, 20, 140, false, p);
                p.setStyle(Paint.Style.FILL);
                if (st == 3) { p.setColor(shade(hair, 0.9f)); c.drawArc(hx + fxp - rp * 0.7f, hy + fyp - rp * 0.1f, hx + fxp + rp * 0.7f, hy + fyp + rp * 0.95f, 10, 160, true, p); p.setColor(skin); c.drawArc(hx + fxp - rp * 0.45f, hy + fyp + rp * 0.15f, hx + fxp + rp * 0.45f, hy + fyp + rp * 0.6f, 0, 180, true, p); }
            }
            if (st == 2) { p.setColor(kit); c.drawRect(hx - rp * 0.95f, hy - rp * 0.52f, hx + rp * 0.95f, hy - rp * 0.26f, p); }
        }
    }
    void skinHead(float x, float y, float r, int skin) {
        p.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.4f, shade(skin, 1.15f), shade(skin, 0.78f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(x, y, r, p); p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1.2f, r * 0.12f)); p.setColor(shade(skin, 0.45f)); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL);
    }
    void hairHead(float x, float y, float r, int hair) {
        p.setColor(shade(hair, 1.0f)); c.drawArc(x - r, y - r, x + r, y + r, 180, 180, true, p);
        p.setColor(hair); c.drawCircle(x, y - r * 0.05f, r * 0.9f, p); p.setColor(shade(hair, 1.3f)); c.drawCircle(x - r * 0.25f, y - r * 0.4f, r * 0.3f, p);
    }
    void leg(int sgn, float hipX, float hipY, float hipZ, float ax, float ay, float az, float sx, float sz, float fx, float fz, float H,
             float swA, float kA, boolean lying, float ph, float run, int sock, int skin) {
        float k = H / PH;
        float hX = hipX + sx * 0.105f * k * sgn, hZ = hipZ + sz * 0.105f * k * sgn;
        float ftX, ftY, ftZ;
        if (lying) { ftX = hipX - ax * 0.62f * k + sx * 0.11f * k * sgn; ftY = Math.max(0.10f, hipY * 0.35f); ftZ = hipZ - az * 0.62f * k + sz * 0.11f * k * sgn; }
        else {
            float swing = (sgn < 0 ? -swA : swA) * 0.34f * k + (sgn > 0 ? kA * 0.62f * k : 0);
            float lift = Math.max(0, (float) Math.cos(ph + (sgn < 0 ? 3.14f : 0))) * 0.10f * k * run + (sgn > 0 ? kA * 0.24f * k : 0);
            ftX = hipX + fx * swing + sx * 0.105f * k * sgn; ftY = Math.max(0.05f, hipY - 0.475f * H) + lift; ftZ = hipZ + fz * swing + sz * 0.105f * k * sgn;
        }
        float kX = (hX + ftX) / 2f + fx * 0.06f * k, kY = (hipY + ftY) / 2f, kZ = (hZ + ftZ) / 2f + fz * 0.06f * k;
        cap(hX, hipY, hZ, kX, kY, kZ, 0.175f * k, skin);
        cap(kX, kY, kZ, ftX, ftY, ftZ, 0.125f * k, skin);
        cap(kX + (ftX - kX) * 0.06f, kY + (ftY - kY) * 0.06f, kZ + (ftZ - kZ) * 0.06f, ftX, ftY, ftZ, 0.135f * k, sock);
        cap(ftX, ftY, ftZ, ftX + fx * 0.20f * k, Math.max(0.05f, ftY - 0.02f * k), ftZ + fz * 0.20f * k, 0.115f * k, 0xFF15161A);
    }
    void arm(int sgn, float shX, float shY, float shZ, float ax, float ay, float az, float sx, float sz, float fx, float fz, float H, float swA, boolean cel, int kit, int skin, boolean gk) {
        float k = H / PH;
        float sX = shX + sx * 0.215f * k * sgn, sY = shY - ay * 0.01f * H, sZ = shZ + sz * 0.195f * k * sgn;
        float hx, hy, hz;
        if (cel) { hx = sX + sx * 0.20f * k * sgn; hy = sY + 0.60f * k; hz = sZ + sz * 0.20f * k * sgn; }
        else {
            float swing = (sgn < 0 ? swA : -swA) * 0.26f * k;
            hx = sX + fx * swing - ax * 0.52f * k + sx * 0.03f * k * sgn;
            hy = sY - ay * 0.52f * k;
            hz = sZ + fz * swing - az * 0.52f * k + sz * 0.03f * k * sgn;
        }
        float eX = (sX + hx) / 2f + fx * 0.05f * k, eY = (sY + hy) / 2f, eZ = (sZ + hz) / 2f + fz * 0.05f * k;
        cap(sX, sY, sZ, sX + (eX - sX) * 0.45f, sY + (eY - sY) * 0.45f, sZ + (eZ - sZ) * 0.45f, 0.120f * k, kit);
        cap(sX + (eX - sX) * 0.40f, sY + (eY - sY) * 0.40f, sZ + (eZ - sZ) * 0.40f, eX, eY, eZ, 0.100f * k, skin);
        cap(eX, eY, eZ, hx, hy, hz, 0.090f * k, skin);
        ball3(hx, hy, hz, 0.055f * k, gk ? 0xFFFFEE58 : skin, shade(gk ? 0xFFFFEE58 : skin, 0.5f));
    }
    static float[] BV;
    static void initBall() { if (BV != null) return; float t = (float) ((1 + Math.sqrt(5)) / 2);
        float[][] v = {{-1, t, 0}, {1, t, 0}, {-1, -t, 0}, {1, -t, 0}, {0, -1, t}, {0, 1, t}, {0, -1, -t}, {0, 1, -t}, {t, 0, -1}, {t, 0, 1}, {-t, 0, -1}, {-t, 0, 1}};
        BV = new float[36]; for (int i = 0; i < 12; i++) { float l = (float) Math.sqrt(v[i][0] * v[i][0] + v[i][1] * v[i][1] + v[i][2] * v[i][2]); for (int k = 0; k < 3; k++) BV[i * 3 + k] = v[i][k] / l; } }
    static final int[] BALL_A = {0xFFFFFFFF, 0xFFFFA726, 0xFFE1F5FE, 0xFFFFE082};
    static final int[] BALL_B = {0xFF2B363C, 0xFFB71C1C, 0xFF0277BD, 0xFF8D6E00};
    void ball(Canvas cv, Paint pp, Path pa, Sim.Ball b, int skin) {
        c = cv; p = pp; path = pa; initBall();
        float R = 0.190f; float bx = b.x, by = R + Math.max(0, b.z), bz = b.y;
        if (b.owner != null) { bx = b.owner.x + b.owner.fx * 1.0f; bz = b.owner.y + b.owner.fy * 1.0f; by = R; }
        shadow(bx, bz, R * (1.3f - Math.min(0.7f, b.z * 0.05f)), R * 0.8f, 0x66000000);
        ring(bx, bz, 0.85f, 0.10f, b.z > 1.5f ? 0xCCFFEB3B : 0x99FFFFFF);
        if (b.z > 1.2f) line3(bx, 0.05f, bz, bx, by - R, bz, 2f, 0x77FFFFFF);
        if (!proj(bx, by, bz, P1)) return; float rp = worldToPx(R, P1[2]); float x = P1[0], y = P1[1];
        p.setStyle(Paint.Style.FILL); p.setShader(new RadialGradient(x - rp * 0.3f, y - rp * 0.35f, rp * 1.5f, 0xFFFFFFFF, shade(BALL_A[skin % 4], 0.62f), Shader.TileMode.CLAMP)); p.setColor(0xFFFFFFFF); c.drawCircle(x, y, rp, p); p.setShader(null);
        float rot = b.x * 0.35f + b.y * 0.2f, cs = (float) Math.cos(rot), sn = (float) Math.sin(rot), tc = 0.9f, ts = 0.43f;
        p.setColor(BALL_B[skin % 4]);
        for (int i = 0; i < 12; i++) { float vx = BV[i * 3], vy = BV[i * 3 + 1], vz = BV[i * 3 + 2];
            float x1 = vx * cs + vz * sn, z1 = -vx * sn + vz * cs; float y2 = vy * tc - z1 * ts, z2 = vy * ts + z1 * tc;
            if (z2 < 0.05f) continue; c.drawCircle(x + x1 * rp * 0.92f, y - y2 * rp * 0.92f, rp * 0.27f * (0.5f + z2 * 0.5f), p); }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2.5f, rp * 0.16f)); p.setColor(0xFF1A1024); c.drawCircle(x, y, rp, p); p.setStrokeWidth(Math.max(1.5f, rp * 0.07f)); p.setColor(0xCCFFFFFF); c.drawCircle(x, y, rp * 1.14f, p); p.setStyle(Paint.Style.FILL);
        p.setColor(0x88FFFFFF); c.drawCircle(x - rp * 0.34f, y - rp * 0.40f, rp * 0.22f, p);
    }
    void rocket(Canvas cv, Paint pp, Path pa, Sim.Rocket r) {
        c = cv; p = pp; path = pa;
        float dx = r.vx, dz = r.vy; float l = (float) Math.sqrt(dx * dx + dz * dz); if (l < 0.01f) { dx = 1; dz = 0; l = 1; } dx /= l; dz /= l;
        float y = 1.4f; shadow(r.x, r.y, 1.2f, 0.6f, 0x44000000);
        cap(r.x - dx * 1.3f, y, r.y - dz * 1.3f, r.x + dx * 1.3f, y, r.y + dz * 1.3f, 0.55f, 0xFFECEFF1);
        cap(r.x + dx * 1.2f, y, r.y + dz * 1.2f, r.x + dx * 2.0f, y, r.y + dz * 2.0f, 0.35f, 0xFFE53935);
        cap(r.x - dx * 1.5f, y, r.y - dz * 1.5f, r.x - dx * 2.6f, y, r.y - dz * 2.6f, 0.4f, 0xFFFF9800);
    }
}

