package com.nxr;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.util.Log;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class MainActivity extends Activity {
  static final String T = "NXR";
  static final String[] KEYS = {"DialModeValue","ShutterSpeedValue","ApertureValue","ISOValue","EVValue","DriveValue","WBValue","MeteringValue","QualityValue","TouchAF","AFAreaValue"};
  static final String[] PKEYS = {"DialModeValue","ShutterSpeedValue","ApertureValue","ISOValue","EVValue"};
  static final String[] MENU = {"WBValue","MeteringValue","QualityValue"};
  static final String[] MENUACT = {"SetWB","SetMetering","SetQuality"};
  static final String[] MENULBL = {"White balance","Metering","Quality"};
  static final String[] OPT = {"grid","hist","freeze","restore","volkey","hq","guideauto"};
  static final String[] OPTLBL = {"Grid lines on live view","Histogram on live view","Freeze the frame for 1 sec after a shot","Put settings back after a reconnect","Volume keys fire the shutter","Larger live view (from next Connect)","Presets choose the composition guide"};
  final boolean[] opt = {false, false, true, true, true, true, true};
  // touch focus: tapped point in percent of the picture (as the old Samsung app sends it), and the focus cells from MULTIAF
  static final String[] TOUCHM = {"Off","Touch AF","One Touch Shot"};
  static final String[] TOUCHL = {"Off","Touch AF","1-Touch Shot"};   // shown on screen; TOUCHM is what the camera is sent
  volatile int tapPX = -1, tapPY, tapState, tapGen; volatile boolean tapBusy;   // tapState 0 focusing, 1 locked, 2 failed
  volatile String afCells; volatile float afX0 = 31, afY0 = 27; volatile long afUntil;
  final Map<String,String> want = new HashMap<>();   // settings as last known, re-sent after a reconnect
  // focus stack, phone-side: the camera has no lens-step command, so the stack is one touchAF + Shot per tapped point
  volatile boolean stackOn; final int[] stX = new int[9], stY = new int[9], stS = new int[9]; volatile int stN;
  volatile int brkN = 0, brkStep = 3; volatile int[] histo; Aids aids;
  static final String[] EXP = {"ShutterSpeedValue","ApertureValue","ISOValue","EVValue"};
  static final String[] EXPACT = {"SetShutterSpeed","SetAperture","SetISO","SetEV"};
  static final String BRK = "Bracket";
  static final String[] CELLS = {"ShutterSpeedValue","ApertureValue","ISOValue","EVValue","WBValue","MeteringValue","QualityValue",BRK};
  static final String[] LABELS = {"Shutter","Aperture","ISO","EV","WB","Metering","Quality","Bracket"};
  static final String[] MODES = {"Auto","P","A","S","M"};
  static final String[] BRKITEMS = {"Off","3 \u00d7 \u2153","3 \u00d7 1","3 \u00d7 2","5 \u00d7 1"};   // shots x stops apart
  static final int[][] BRKV = {{0, 3}, {3, 1}, {3, 3}, {3, 6}, {5, 3}};
  final Map<String,List<String>> opts = new HashMap<>();
  final Map<String,String> cur = new HashMap<>();
  Network net; volatile boolean run; volatile int gen;
  String phoneIp, camIp; ServerSocket srv; int srvPort;
  PrintWriter file;
  final Map<String,String> ctrl = new LinkedHashMap<>();
  final Map<String,String> svcType = new LinkedHashMap<>();
  Handler ui = new Handler(Looper.getMainLooper());
  WifiManager.MulticastLock mlock;
  final StringBuilder logBuf = new StringBuilder();

  // ---------- themes ----------
  static class Th { String name; boolean light; int bg, bar, card, sel, text, dim, accent, badge, shutter;
    Th(String n, boolean l, int bg, int bar, int card, int sel, int text, int dim, int accent, int badge, int shutter) {
      name = n; light = l; this.bg = bg; this.bar = bar; this.card = card; this.sel = sel; this.text = text; this.dim = dim; this.accent = accent; this.badge = badge; this.shutter = shutter; } }
  static final Th[] TH = {
    new Th("Dark",     false, 0xff161a21, 0xff222933, 0xff262d38, 0xff11151b, 0xfff2f4f7, 0xff69727f, 0xfff0b429, 0xffe0243a, 0xfff2f4f7),
    new Th("Light",    true,  0xfff3f1ec, 0xffffffff, 0xffffffff, 0xfff1eadb, 0xff1e232b, 0xffa3a7ad, 0xffb97a00, 0xffd8243a, 0xff1e232b),
    new Th("Top plate", false, 0xff1c1d1f, 0xff141516, 0xff27282b, 0xff141516, 0xffebe7de, 0xff8c8a84, 0xffff7a1a, 0xffe0243a, 0xffebe7de),   // charcoal, cream, one orange mark (design 1)
    new Th("Tropical", true,  0xfff1f0ea, 0xffcfe5e3, 0xffffffff, 0xfff5ecc4, 0xff0b3550, 0xff937f5c, 0xff0478a6, 0xffe2553f, 0xff0369a6),   // sampled from a beach picture: white sand, pale sea, canopy yellow, bamboo, drape blue
  };
  int thIdx = 0;
  Th th() { return TH[thIdx]; }

  // ---------- typeface: Barlow Condensed (SIL Open Font Licence) on every screen. Menus use three text sizes only: 15, 18, 21 ----------
  static Typeface F4, F5, F6;
  static float step(float sp) { return sp <= 13 ? 15 : sp <= 16 ? 18 : sp <= 19 ? 21 : sp; }
  static Typeface pick(Typeface tf) { return F4 == null || tf == Typeface.MONOSPACE ? tf : tf != null && tf.isBold() ? F6 : F4; }
  static class FT extends TextView {
    FT(Context c) { super(c); if (F4 != null) super.setTypeface(F4); }
    @Override public void setTypeface(Typeface tf) { super.setTypeface(tf == F5 ? tf : pick(tf)); }
    @Override public void setTextSize(float sp) { super.setTextSize(step(sp)); }
  }
  static class FE extends EditText {
    FE(Context c) { super(c); if (F4 != null) super.setTypeface(F4); }
    @Override public void setTypeface(Typeface tf) { super.setTypeface(pick(tf)); }
    @Override public void setTextSize(float sp) { super.setTextSize(step(sp)); }
  }
  static void raw(TextView v, float sp) { v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); }   // main-screen sizes, outside the three menu steps
  static int mix(int a, int b, float f) { int r = 0xff000000; for (int sh = 0; sh <= 16; sh += 8) r |= Math.round(((a >> sh) & 255) * (1 - f) + ((b >> sh) & 255) * f) << sh; return r; }
  static final String[] PLATE = {"shutter","aperture","ISO","EV","white balance","metering","quality","bracket"};

  // ---------- composition guides: twelve line sets drawn over live view and over a gallery photo (phone-side, nothing goes into the photo) ----------
  static final String[] GUIDES = {"Off","Rule of thirds","Golden ratio grid","Fibonacci spiral","Golden triangles","Diagonals","Centre cross","Square grid","Vanishing point","Horizon lines","Dynamic symmetry","Crop frames","Safe margin"};
  static final String[] GSHORT = {"Off","Thirds","Golden grid","Spiral","Triangles","Diagonals","Centre","Grid","Vanishing","Horizon","Dynamic","Crop","Margin"};
  static final int[] GVAR = {1, 1, 1, 4, 2, 1, 1, 1, 5, 3, 1, 3, 2};   // how many forms each guide has (hold the Guide button to step through them)
  static final String[] GCOLN = {"White","Black","Yellow"}; static final int[] GCOLV = {0xffffff, 0x000000, 0xffd60a};
  static final int[] TPLG = {0, 1, 1, 1, 1, 9, 8, 2, 3, 9, 2, 2, 7, 5, 6, 9, 1, 6, 3, 7, 6};   // guide each built-in preset switches to, by preset number
  int gIdx, gVar, gCol, galG, galGV; boolean gBold; TextView presetV, ladderV, guideV, lensV;
  volatile String actName, actId, actSnap;   // preset applied in this connection, and the settings it left (to show "adjusted")
  final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
  static String gname(int g, int v) {
    if (g == 11) return "Crop " + new String[]{"1:1", "4:5", "16:9"}[v % 3];
    if (g == 12) return "Margin " + (v % 2 == 0 ? "5%" : "10%");
    return GSHORT[g];
  }
  void gl(Canvas c, float w, float h, float x1, float y1, float x2, float y2) { c.drawLine(w * x1, h * y1, w * x2, h * y2, gp); }
  void gm(Canvas c, float w, float h, boolean m, float x1, float y1, float x2, float y2) { if (m) { x1 = 1 - x1; x2 = 1 - x2; } gl(c, w, h, x1, y1, x2, y2); }
  // L, T, w, h = where the picture sits on the canvas. Lines are given in fractions of the picture.
  void drawGuide(Canvas c, int g, int var, float L, float T, float w, float h) {
    if (g <= 0 || g >= GUIDES.length || w <= 1 || h <= 1) return;
    final int al = gBold ? 0xe6 : 0xa6, base = (al << 24) | GCOLV[gCol], shadow = gCol == 1 ? 0x80ffffff : 0x90000000;
    gp.setStyle(Paint.Style.STROKE); gp.setStrokeWidth(dp(gBold ? 2 : 1)); gp.setColor(base); gp.setShadowLayer(dp(1.5f), 0, 0, shadow);
    final float ar = w / h, a2 = ar * ar, u0 = 1f / (a2 + 1f), v0 = a2 / (a2 + 1f);
    c.save(); c.clipRect(L, T, L + w, T + h); c.translate(L, T);
    switch (g) {
      case 1: case 2: { float a = g == 1 ? 1f / 3f : 0.382f; gl(c, w, h, a, 0, a, 1); gl(c, w, h, 1 - a, 0, 1 - a, 1); gl(c, w, h, 0, a, 1, a); gl(c, w, h, 0, 1 - a, 1, 1 - a); break; }
      case 3: {   // golden rectangle cut into squares, a quarter turn in each; stretched to the picture's shape
        final boolean fx = (var & 1) != 0, fy = (var & 2) != 0; final float PHI = 1.618034f;
        float x = 0, y = 0, rw = PHI, rh = 1; android.graphics.Path pa = new android.graphics.Path(); boolean first = true;
        for (int k = 0; k < 9; k++) {
          float s, cx, cy, a0, d1x, d1y, d2x, d2y;
          switch (k % 4) {
            case 0: s = rh; cx = x + s; cy = y + s; a0 = 180; d1x = x + s; d1y = y; d2x = x + s; d2y = y + rh; x += s; rw -= s; break;
            case 1: s = rw; cx = x; cy = y + s; a0 = 270; d1x = x; d1y = y + s; d2x = x + rw; d2y = y + s; y += s; rh -= s; break;
            case 2: s = rh; cx = x + rw - s; cy = y; a0 = 0; d1x = cx; d1y = y; d2x = cx; d2y = y + rh; rw -= s; break;
            default: s = rw; cx = x + s; cy = y + rh - s; a0 = 90; d1x = x; d1y = cy; d2x = x + rw; d2y = cy; rh -= s; break;
          }
          float u1 = d1x / PHI, u2 = d2x / PHI, w1 = d1y, w2 = d2y; if (ar < 1) { float q = u1; u1 = w1; w1 = q; q = u2; u2 = w2; w2 = q; }   // upright picture: the spiral is laid along the long side
          if (fx) { u1 = 1 - u1; u2 = 1 - u2; } if (fy) { w1 = 1 - w1; w2 = 1 - w2; }
          gp.setAlpha(al / 2); gl(c, w, h, u1, w1, u2, w2); gp.setAlpha(al);
          for (int j = 0; j <= 12; j++) {
            double a = Math.toRadians(a0 + 90.0 * j / 12); float u = (float) (cx + s * Math.cos(a)) / PHI, v = (float) (cy + s * Math.sin(a));
            if (ar < 1) { float q = u; u = v; v = q; }
            if (fx) u = 1 - u; if (fy) v = 1 - v;
            if (first) { pa.moveTo(w * u, h * v); first = false; } else pa.lineTo(w * u, h * v);
          }
        }
        c.drawPath(pa, gp); break; }
      case 4: { boolean m = (var & 1) != 0; gm(c, w, h, m, 0, 1, 1, 0); gm(c, w, h, m, 0, 0, u0, v0); gm(c, w, h, m, 1, 1, 1 - u0, 1 - v0); break; }   // one diagonal, and the square-on lines to it from the other two corners
      case 5: { float d = Math.min(1f, 1f / ar), e = Math.min(1f, ar); gl(c, w, h, 0, 0, d, e); gl(c, w, h, 1, 0, 1 - d, e); gl(c, w, h, 0, 1, d, 1 - e); gl(c, w, h, 1, 1, 1 - d, 1 - e); break; }   // 45 degree lines from each corner
      case 6: { gl(c, w, h, 0.5f, 0, 0.5f, 1); gl(c, w, h, 0, 0.5f, 1, 0.5f); c.drawCircle(w / 2, h / 2, Math.min(w, h) * 0.04f, gp); break; }
      case 7: { int nx = ar >= 1 ? 6 : 4, ny = ar >= 1 ? 4 : 6; for (int i = 1; i < nx; i++) gl(c, w, h, i / (float) nx, 0, i / (float) nx, 1); for (int i = 1; i < ny; i++) gl(c, w, h, 0, i / (float) ny, 1, i / (float) ny); break; }
      case 8: {
        final float[][] pt = {{0.5f, 0.5f}, {1 / 3f, 1 / 3f}, {2 / 3f, 1 / 3f}, {2 / 3f, 2 / 3f}, {1 / 3f, 2 / 3f}}; float px = pt[var % 5][0], py = pt[var % 5][1];
        for (int i = 0; i < 4; i++) { float t = i / 4f; gl(c, w, h, px, py, t, 0); gl(c, w, h, px, py, 1, t); gl(c, w, h, px, py, 1 - t, 1); gl(c, w, h, px, py, 0, 1 - t); }
        c.drawCircle(w * px, h * py, Math.min(w, h) * 0.02f, gp); break; }
      case 9: { if (var % 3 != 2) gl(c, w, h, 0, 1 / 3f, 1, 1 / 3f); if (var % 3 != 1) gl(c, w, h, 0, 2 / 3f, 1, 2 / 3f); break; }
      case 10: {   // both diagonals, the four square-on lines to them from the corners, and the uprights and levels through their crossings
        float r = 1f / a2; gl(c, w, h, 0, 0, 1, 1); gl(c, w, h, 0, 1, 1, 0); gl(c, w, h, 0, 0, r, 1); gl(c, w, h, 1, 1, 1 - r, 0); gl(c, w, h, 1, 0, 1 - r, 1); gl(c, w, h, 0, 1, r, 0);
        gp.setAlpha(al / 2); gl(c, w, h, u0, 0, u0, 1); gl(c, w, h, 1 - u0, 0, 1 - u0, 1); gl(c, w, h, 0, v0, 1, v0); gl(c, w, h, 0, 1 - v0, 1, 1 - v0); gp.setAlpha(al); break; }
      case 11: {
        float r = new float[]{1f, 1.25f, 16f / 9f}[var % 3]; if (ar < 1) r = 1f / r;
        float fw = r < ar ? r / ar : 1f, fh = r < ar ? 1f : ar / r, x1 = (1 - fw) / 2, y1 = (1 - fh) / 2;
        gp.clearShadowLayer(); gp.setStyle(Paint.Style.FILL); gp.setColor(0x80000000);
        if (x1 > 0) { c.drawRect(0, 0, w * x1, h, gp); c.drawRect(w * (1 - x1), 0, w, h, gp); }
        if (y1 > 0) { c.drawRect(0, 0, w, h * y1, gp); c.drawRect(0, h * (1 - y1), w, h, gp); }
        gp.setStyle(Paint.Style.STROKE); gp.setColor(base); gp.setShadowLayer(dp(1.5f), 0, 0, shadow);
        c.drawRect(w * x1, h * y1, w * (1 - x1), h * (1 - y1), gp); break; }
      default: { float m = var % 2 == 0 ? 0.05f : 0.10f; c.drawRect(w * m, h * m, w * (1 - m), h * (1 - m), gp); break; }
    }
    c.restore(); gp.clearShadowLayer();
  }
  void guideSave() { getPreferences(MODE_PRIVATE).edit().putInt("guide", gIdx).putInt("guideVar", gVar).putInt("guideCol", gCol).putBoolean("guideBold", gBold).apply(); }
  void guideSet(int g, int v, String why) {
    gIdx = g; gVar = v; guideSave();
    log("Guide: " + GUIDES[g] + (GVAR[g] > 1 ? ", form " + (v + 1) + " of " + GVAR[g] : "") + " (" + why + "; phone-side, nothing sent)");
    if (settingsOpen) buildUi(); else applyUi();
  }
  boolean guideTurn() {
    if (GVAR[gIdx] < 2) { note(gIdx == 0 ? "Tap Guide to pick a guide first" : GUIDES[gIdx] + " has only one form"); return true; }
    guideSet(gIdx, (gVar + 1) % GVAR[gIdx], "Guide held"); return true;
  }
  static final String[] GUSE = {"No lines over the picture","General placing of subject and horizon","Like thirds, lines nearer the centre","Leads the eye in a curve to one subject","Scenes with strong diagonals","Subjects on the lines from the corners","Symmetry, reflections, straight-on buildings","Keeping verticals and horizons straight","Roads, corridors, light trails to one point","Sky-heavy or land-heavy frame","Diagonals with their crossing lines","See the final crop while shooting","Keeps the subject off the frame edge"};
  // small picture of one guide, drawn by the same code as the live view lines
  class GThumb extends View {
    final int g, v; final boolean on; final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
    GThumb(Context c, int g, int v, boolean on) { super(c); this.g = g; this.v = v; this.on = on; setLayerType(LAYER_TYPE_SOFTWARE, null); }
    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), r = dp(4), o = dp(1);
      bp.setStyle(Paint.Style.FILL); bp.setColor(0xff39414d); c.drawRoundRect(o, o, w - o, h - o, r, r, bp);
      int kc = gCol; boolean kb = gBold; gCol = 0; gBold = false;
      try { drawGuide(c, g, v, o, o, w - 2 * o, h - 2 * o); } finally { gCol = kc; gBold = kb; }
      if (g == 0) { bp.setStyle(Paint.Style.STROKE); bp.setStrokeWidth(dp(1)); bp.setColor(0x80ffffff); c.drawLine(w * 0.3f, h * 0.75f, w * 0.7f, h * 0.25f, bp); }
      bp.setStyle(Paint.Style.STROKE); bp.setStrokeWidth(dp(on ? 2 : 1)); bp.setColor(on ? th().accent : 0x40ffffff); c.drawRoundRect(o, o, w - o, h - o, r, r, bp);
    }
  }
  void pickGuide() {
    final Th t = th(); final Sheet sh = dlg("Guide: Tap one to use it"); final View[] curRow = {null};
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    for (int i = 0; i < GUIDES.length; i++) {
      final int g = i; final boolean cur = g == gIdx;
      LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(8), dp(8), dp(8), dp(8));
      if (cur) { row.setBackground(rr(t.sel, 10)); curRow[0] = row; }
      row.addView(new GThumb(this, g, cur ? gVar : 0, cur), new LinearLayout.LayoutParams(dp(90), dp(60)));
      LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPadding(dp(12), 0, 0, 0);
      TextView n = new FT(this); n.setText(GUIDES[g] + (cur ? "  \u00b7  in use" : "")); n.setTextSize(18); n.setTextColor(cur ? t.accent : t.text); tx.addView(n);
      TextView u = new FT(this); u.setText(GUSE[g]); u.setTextSize(15); u.setTextColor(t.dim); tx.addView(u);
      if (GVAR[g] > 1) {
        LinearLayout fr = new LinearLayout(this); fr.setOrientation(LinearLayout.HORIZONTAL); fr.setPadding(0, dp(6), 0, 0);
        for (int k = 0; k < GVAR[g]; k++) {
          final int v = k; GThumb ft = new GThumb(this, g, v, cur && v == gVar);
          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(39), dp(26)); lp.rightMargin = dp(5); fr.addView(ft, lp);
          ft.setOnClickListener(x -> { if (sh.d != null) sh.d.dismiss(); guideSet(g, v, "form picked from the Guide list"); });
        }
        tx.addView(fr);
      }
      row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
      row.setOnClickListener(x -> { if (sh.d != null) sh.d.dismiss(); guideSet(g, cur ? gVar : 0, "picked from the Guide list"); });
      LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2); rp.bottomMargin = dp(2); col.addView(row, rp);
    }
    final ScrollView sv = new ScrollView(this); sv.addView(col);
    sh.setView(sv).setNegativeButton("Close", null).show();
    if (curRow[0] != null) sv.post(() -> sv.scrollTo(0, Math.max(0, curRow[0].getTop() - dp(70))));   // open with the guide in use in view
  }
  int tplGuide(Tpl p) { try { int n = Integer.parseInt(p.id); return n >= 1 && n < TPLG.length ? TPLG[n] : 0; } catch (Exception e) { return 0; } }
  TextView toolChip() {
    TextView v = new FT(this); raw(v, 17); v.setMaxLines(1); v.setEllipsize(android.text.TextUtils.TruncateAt.END); v.setGravity(Gravity.CENTER_VERTICAL);
    v.setTextColor(th().text); return v;
  }

  // ---------- active preset on the main screen ----------
  // The values a preset leaves that you can change in its mode; the chip says "adjusted" once one of them differs.
  static String snap(Map<String,String> c, Map<String,List<String>> o) {
    String m = c.get("DialModeValue"); StringBuilder sb = new StringBuilder(String.valueOf(m));
    for (String k : EXP) if (!lockedIn(m, o, k) && !("M".equals(m) && k.equals("EVValue"))) sb.append('|').append(c.get(k));
    return sb.toString();
  }
  String snapNow() { synchronized (cur) { return snap(new HashMap<>(cur), new HashMap<>(opts)); } }
  void pickPreset() {
    loadTpls(); final List<String[]> own = presets(); final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>();
    it.add("Open the Presets page  \u203a\nPhotos, how-to steps, Edit"); act.add(() -> openTpl(true));
    for (final String[] p : own) { it.add(p[0] + "\nYours \u00b7 " + ownSummary(p)); act.add(() -> ownApply(p)); }
    for (final Tpl p : tpls) { it.add(p.title + "\n" + p.summary()); act.add(() -> tplApply(p)); }
    dlg(actName == null ? "Presets: Tap one to apply it" : "Presets (now " + actName + ")").setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).setNegativeButton("Close", null).show();
  }

  // ---------- ladder shot: the same scene at several steps of one setting, then the setting is put back ----------
  static final int[] LADN = {3, 5, 7}; static final float[] LADST = {1f / 3f, 1f, 2f}; static final String[] LADSTL = {"\u2153 stop", "1 stop", "2 stops"};
  // a value's place on a scale of stops (kind = position in EXP: 0 shutter, 1 aperture, 2 ISO, 3 EV)
  static double ladPos(String v, int kind) {
    double x = Tpl.val(v, kind); if (Double.isNaN(x)) return Double.NaN; if (kind == Tpl.EV) return x; if (x <= 0) return Double.NaN;
    double l = Math.log(x) / Math.log(2); return kind == Tpl.AV ? 2 * l : l;
  }
  static double ladInv(double p, int kind) { return kind == Tpl.EV ? p : Math.pow(2, kind == Tpl.AV ? p / 2 : p); }
  // n values st stops apart around cur, taken from the camera's own list; the run slides along when cur is near an end of the list
  static List<String> ladVals(List<String> l, String cur, int kind, int n, float st) {
    List<String> out = new ArrayList<>(); double b = ladPos(cur, kind); if (Double.isNaN(b) || l == null) return out;
    double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE;
    for (String x : l) { double p = ladPos(x, kind); if (!Double.isNaN(p)) { mn = Math.min(mn, p); mx = Math.max(mx, p); } }
    int a = -(n / 2);
    while (b + (a + n - 1) * st > mx + 0.17 && a > -(n - 1)) a--;
    while (b + a * st < mn - 0.17 && a < 0) a++;
    for (int i = a; i < a + n; i++) {
      double t = b + i * st; if (t < mn - 0.17 || t > mx + 0.17) continue;
      String v = i == 0 && l.contains(cur) ? cur : Tpl.nearest(l, ladInv(t, kind), kind);
      if (v != null && !out.contains(v)) out.add(v);
    }
    return out;
  }
  void pickLadder() {
    if (!linked()) { note(NC); return; }
    if (busy || tapBusy) { note("The camera is busy - try again in a moment"); return; }
    if (burstMode()) { note("Burst is on. Switch it off under Extras before a ladder."); return; }
    final Map<String,List<String>> o; final String mode; synchronized (cur) { o = new HashMap<>(opts); mode = cur.get("DialModeValue"); }
    final List<Integer> ks = new ArrayList<>();
    final Lens ladL = mounted(); final boolean ring = ladL != null && !ladL.af; if (ring) log("Ladder: " + ladL.name + " is selected (aperture ring), aperture left out of the choices");
    for (int i = 0; i < 4; i++) if (!lockedIn(mode, o, EXP[i]) && !("M".equals(mode) && i == 3) && !(ring && i == 1) && !Double.isNaN(ladPos(show(EXP[i]), i))) ks.add(i);
    if (ks.isEmpty()) { note("Ladder needs P, A, S or M mode and a value you can change"); return; }
    int def = "S".equals(mode) || "M".equals(mode) ? 0 : "A".equals(mode) ? 1 : 3;
    final String id = actName != null ? actId : null;
    if ("05".equals(id) || "12".equals(id) || "18".equals(id)) def = 3; else if ("09".equals(id) || "15".equals(id)) def = 2;
    final SharedPreferences sp = getPreferences(MODE_PRIVATE); final Th t = th();
    final int[] st = {Math.max(0, ks.indexOf(def)), Math.max(0, Math.min(2, sp.getInt("ladN", 1))), Math.max(0, Math.min(2, sp.getInt("ladS", 1)))};
    final List<List<String>> vals = new ArrayList<>(); vals.add(new ArrayList<String>());
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    final TextView pv = new FT(this); pv.setTextSize(16); pv.setTextColor(t.accent); pv.setPadding(0, 0, 0, dp(6));
    final TextView ex = new FT(this); ex.setTextSize(12); ex.setTextColor(t.dim); ex.setLineSpacing(dp(2), 1f);
    final Runnable upd = () -> {
      int k = ks.get(st[0]); String now = show(EXP[k]); List<String> v = ladVals(listFor(EXP[k], o), now, k, LADN[st[1]], LADST[st[2]]); vals.set(0, v);
      pv.setText(v.size() < 2 ? "No room to step from " + now : String.join("  \u00b7  ", v));
      ex.setText((k == 3 || "M".equals(mode) ? "Each photo comes out brighter or darker than the one before." : "In " + mode + " mode the camera rebalances the exposure, so the brightness stays and the look changes.")
        + " Afterwards " + LABELS[k].toLowerCase() + " goes back to " + now + "." + (timerSec > 0 ? " The " + timerSec + " s timer runs once, before the first photo." : "") + " The shutter button stops the run.");
    };
    String[] kl = new String[ks.size()]; for (int i = 0; i < kl.length; i++) kl[i] = LABELS[ks.get(i)];
    TextView l1 = cap("Step through"); l1.setPadding(0, dp(4), 0, dp(8)); col.addView(l1);
    chips(col, kl, st[0], i -> { st[0] = i; upd.run(); });
    TextView l2 = cap("Photos"); l2.setPadding(0, dp(4), 0, dp(8)); col.addView(l2);
    chips(col, new String[]{"3", "5", "7"}, st[1], i -> { st[1] = i; upd.run(); });
    TextView l3 = cap("Apart"); l3.setPadding(0, dp(4), 0, dp(8)); col.addView(l3);
    chips(col, LADSTL, st[2], i -> { st[2] = i; upd.run(); });
    TextView l4 = cap("This run"); l4.setPadding(0, dp(4), 0, dp(6)); col.addView(l4);
    col.addView(pv); col.addView(ex); upd.run();
    ScrollView sv = new ScrollView(this); sv.addView(col);
    dlg("Ladder: One scene, one setting stepped").setView(sv).setNegativeButton("Cancel", null).setPositiveButton("Start", (d, w) -> {
      sp.edit().putInt("ladN", st[1]).putInt("ladS", st[2]).apply();
      if (vals.get(0).size() < 2) { note("Ladder: no room to step from " + show(EXP[ks.get(st[0])]) + " - nothing sent"); return; }
      ladderRun(EXP[ks.get(st[0])], new ArrayList<>(vals.get(0)));
    }).show();
  }
  // Same safety rules as the interval run: nothing is sent until the previous shot was answered plus 1 s, and one unanswered command ends the run and drops the link.
  void ladderRun(final String key, final List<String> vals) {
    if (!linked()) { note(NC); return; }
    if (busy || tapBusy) { note("The camera is busy - try again in a moment"); return; }
    final int s0 = shotGen, g0 = gen, ts = timerSec, ki = Arrays.asList(EXP).indexOf(key), n = vals.size();
    final String baseV = show(key), action = EXPACT[ki], lab = LABELS[ki];
    busy = true; stopReq = false; ivShot = false; cancellable = true; refreshUi();
    new Thread(() -> {
      final List<String> done = new ArrayList<>(); boolean silent = false; String end = "";
      try {
        String dv = show("DriveValue");
        if (dv.toLowerCase().contains("continuous")) { log("Ladder: Burst is on, nothing sent"); note("Burst is on. Switch it off under Extras before a ladder."); return; }
        keep(true);
        log("--- Ladder: " + lab + " through " + vals + ", from " + baseV + ", timer " + ts + " s before the first photo ---");
        if (ts > 0) { for (int i = ts; i > 0; i--) { big(String.valueOf(i)); Thread.sleep(1000); if (stopped(s0, g0)) { log("Ladder: stopped in the countdown, nothing sent"); end = "Stopped before the first photo."; return; } } big(""); }
        for (int i = 0; i < n; i++) {
          if (i > 0) { long until = System.currentTimeMillis() + 1000; while (System.currentTimeMillis() < until && !stopped(s0, g0)) Thread.sleep(100); }
          if (stopped(s0, g0)) { log("Ladder stopped before photo " + (i + 1)); end = "Stopped after " + done.size() + " of " + n + "."; break; }
          String v = vals.get(i);
          small("Ladder " + (i + 1) + " of " + n + " \u00b7 " + lab + " " + v);
          boolean set; synchronized (stepLock) { set = v.equals(show(key)) || send(action, key, v); }
          if (!set) { log("Ladder: camera refused " + key + " " + v); end = "The camera refused " + v + ", so the run ended there."; break; }
          Thread.sleep(400);
          if (stopped(s0, g0)) { log("Ladder stopped after setting " + v + ", no Shot sent"); end = "Stopped after " + done.size() + " of " + n + "."; break; }
          if (doShot(dv, 0)) done.add(v); else { log("Ladder: Shot at " + v + " failed, run ended"); end = "The shot at " + v + " failed, so the run ended there."; break; }
        }
      } catch (Exception e) {
        silent = true;
        log("Ladder: no answer from the camera (" + e + "). Run ended after " + done.size() + " saved; nothing more is sent until you reconnect.");
        if (gen == g0 && linked()) { disconnect(); status("Camera not answering - ladder ended. If the camera is frozen, switch it off and on, then tap the red dot."); }
        note("Camera not answering - ladder ended, disconnected");
      } finally {
        String back = "";
        if (!silent && gen == g0 && linked() && !baseV.equals(show(key))) {
          try { Thread.sleep(600); synchronized (stepLock) { back = send(action, key, baseV) ? lab + " is back on " + baseV + "." : "The camera refused the return to " + baseV + ": " + lab.toLowerCase() + " is still on " + show(key) + "."; } }
          catch (Exception e) { back = "The return to " + baseV + " got no answer: check " + lab.toLowerCase() + " on the main screen."; }
          log("Ladder: " + back);
        }
        keep(false); busy = false; cancellable = false; stopReq = false; bigText = ""; smallText = ""; refreshUi();
        log("Ladder finished: " + done.size() + " of " + n + " saved " + done + ". " + end);
        final String fb = back, fe = end; final boolean fs = silent;
        if (!done.isEmpty() || !end.isEmpty()) ui.post(() -> {
          LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
          String[] ln = new String[done.size()]; for (int i = 0; i < ln.length; i++) ln[i] = lab + " " + done.get(i);
          tplBlock(col, "Photos taken, in order", ln.length == 0 ? new String[]{"None"} : ln, ln.length > 0);
          List<String> nt = new ArrayList<>(); if (!fe.isEmpty()) nt.add(fe); if (!fb.isEmpty()) nt.add(fb); if (fs) nt.add("The camera stopped answering, so the link was dropped.");
          if (!done.isEmpty()) nt.add("In the Gallery the last photo taken is shown first.");
          tplBlock(col, "Afterwards", nt.toArray(new String[0]), false);
          ScrollView sv = new ScrollView(this); sv.addView(col);
          dlg("Ladder: " + done.size() + " of " + n + " photos").setView(sv).setPositiveButton("Close", null).show();
        });
      }
    }).start();
  }

  // ---------- screen state ----------
  TextView statv, shotsv, hint, ovBig, ovSmall, focusv, timerV, ivV; ImageView img; View zoomBox, dot; final TextView[] modev = new TextView[5];
  final TextView[] cv = new TextView[8], cl = new TextView[8]; final LinearLayout[] cb = new LinearLayout[8];
  Dial dial; ShutterView shutter; TextView burstV; boolean fsLive; TextView fsBtn, fsVals;
  String sel = "ApertureValue";
  volatile String hintText = "Disconnected. Tap the red dot at the top left.";
  volatile boolean live, connecting, busy, cancellable;
  volatile int shotGen, shots = -1, maxZoom = 0, minZoom = 0, curZoom = -1, zTarget = -1; volatile boolean zDrag, zRun, zShow; volatile long zHideAt; SeekBar zsb; TextView zlab; View zoomBar; volatile String focus;
  volatile int timerSec = 0, ivSec = 0, ivCount = 0, ivDur = 0; volatile long holdUntil = 0; volatile int rto = 8000;
  volatile String bigText = "", smallText = "";
  Bitmap lastFrame;
  final Object stepLock = new Object();

  int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
  GradientDrawable rr(int color, float rdp) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(rdp)); return g; }
  // ---------- pop-out panels: one look for every menu, drawn from the theme (same type sizes as Settings) ----------
  Sheet dlg(String title) { return new Sheet(title); }
  TextView cap(String s) { TextView h = new FT(this); h.setText(s.toUpperCase()); h.setTextSize(12); h.setLetterSpacing(0.14f); h.setTextColor(th().accent); return h; }
  EditText field(String hint) {
    Th t = th(); EditText e = new FE(this); e.setSingleLine(true); e.setTextSize(18); e.setTextColor(t.text); e.setHintTextColor(t.dim); e.setHint(hint); e.setSelectAllOnFocus(true);
    GradientDrawable g = rr(t.sel, 10); g.setStroke(dp(1), (t.dim & 0x00ffffff) | 0x60000000); e.setBackground(g); e.setPadding(dp(14), dp(10), dp(14), dp(10)); e.setHighlightColor((t.accent & 0x00ffffff) | 0x55000000);
    if (Build.VERSION.SDK_INT >= 29) { GradientDrawable c = new GradientDrawable(); c.setColor(t.accent); c.setSize(dp(2), dp(22)); e.setTextCursorDrawable(c); }
    return e;
  }
  class Sheet {
    String title, sub, msg; String[] items; View custom; android.app.Dialog d;
    final String[] bl = new String[3]; final android.content.DialogInterface.OnClickListener[] bc = new android.content.DialogInterface.OnClickListener[3]; android.content.DialogInterface.OnClickListener ic;
    Sheet(String t) {
      int i = t.indexOf(" (now "), j = t.indexOf(": ");
      if (i > 0 && t.endsWith(")")) { title = t.substring(0, i); sub = "Now: " + t.substring(i + 6, t.length() - 1); }
      else if (j > 0) { title = t.substring(0, j); sub = t.substring(j + 2); }
      else title = t;
    }
    Sheet setItems(String[] it, android.content.DialogInterface.OnClickListener l) { items = it; ic = l; return this; }
    Sheet setMessage(String m) { msg = m; return this; }
    Sheet setView(View v) { custom = v; return this; }
    Sheet setNegativeButton(String s, android.content.DialogInterface.OnClickListener l) { bl[0] = s; bc[0] = l; return this; }
    Sheet setNeutralButton(String s, android.content.DialogInterface.OnClickListener l) { bl[1] = s; bc[1] = l; return this; }
    Sheet setPositiveButton(String s, android.content.DialogInterface.OnClickListener l) { bl[2] = s; bc[2] = l; return this; }
    TextView btn(final int k) {
      Th t = th(); TextView b = new FT(MainActivity.this); b.setText(bl[k]); b.setTextSize(15); b.setGravity(Gravity.CENTER); b.setMinHeight(dp(42)); b.setMinWidth(dp(72)); b.setPadding(dp(20), dp(10), dp(20), dp(10));
      if (k == 2) { b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(t.light ? 0xffffffff : t.bg); b.setBackground(rr(t.accent, 22)); } else b.setTextColor(k == 0 ? t.dim : t.text);
      b.setOnClickListener(v -> { d.dismiss(); if (bc[k] != null) bc[k].onClick(d, k == 2 ? -1 : k == 0 ? -2 : -3); });
      return b;
    }
    Sheet show() {
      final Th t = th(); final Context c = MainActivity.this;
      d = new android.app.Dialog(c); d.requestWindowFeature(Window.FEATURE_NO_TITLE);
      LinearLayout card = new LinearLayout(c); card.setOrientation(LinearLayout.VERTICAL);
      GradientDrawable bg = rr(t.card, 20); if (!t.light) bg.setStroke(dp(1), (t.dim & 0x00ffffff) | 0x50000000); card.setBackground(bg); card.setPadding(0, dp(20), 0, dp(bl[0] == null && bl[1] == null && bl[2] == null ? 10 : 16));
      TextView h = new FT(c); h.setText(title); h.setTextSize(18); h.setTextColor(t.text); h.setPadding(dp(22), 0, dp(22), 0); card.addView(h);
      if (sub != null) { TextView s2 = new FT(c); s2.setText(sub); s2.setTextSize(12); s2.setTextColor(t.dim); s2.setPadding(dp(22), dp(3), dp(22), 0); card.addView(s2); }
      View gap = new View(c); card.addView(gap, new LinearLayout.LayoutParams(-1, dp(12)));
      if (msg != null) { TextView m = new FT(c); m.setText(msg); m.setTextSize(15); m.setTextColor(t.text); m.setLineSpacing(dp(3), 1f); m.setPadding(dp(22), 0, dp(22), dp(8)); card.addView(m); }
      if (items != null) {
        LinearLayout col = new LinearLayout(c); col.setOrientation(LinearLayout.VERTICAL);
        TypedValue tv = new TypedValue(); getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        for (int i = 0; i < items.length; i++) {
          final int w = i; boolean cur = sub != null && sub.equals("Now: " + items[i]);
          if (i > 0) { View ln = new View(c); ln.setBackgroundColor((t.dim & 0x00ffffff) | 0x40000000); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1)); lp.setMargins(dp(22), 0, dp(22), 0); col.addView(ln, lp); }
          TextView r = new FT(c); r.setText(items[i]); r.setTextSize(16);
          { int nl = items[i].indexOf('\n'); if (nl > 0) { android.text.SpannableString ss = new android.text.SpannableString(items[i]); ss.setSpan(new android.text.style.RelativeSizeSpan(0.76f), nl, ss.length(), 0); ss.setSpan(new android.text.style.ForegroundColorSpan(t.dim), nl, ss.length(), 0); r.setText(ss); } } r.setTextColor(cur ? t.accent : t.text); r.setGravity(Gravity.CENTER_VERTICAL); r.setMinHeight(dp(52)); r.setPadding(dp(22), dp(10), dp(22), dp(10));
          if (tv.resourceId != 0) r.setBackgroundResource(tv.resourceId);
          r.setOnClickListener(v -> { d.dismiss(); if (ic != null) ic.onClick(d, w); });
          col.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
        ScrollView sv = new ScrollView(c); sv.addView(col); card.addView(sv, new LinearLayout.LayoutParams(-1, -2, 1));
      }
      if (custom != null) { FrameLayout f = new FrameLayout(c); f.setPadding(dp(22), 0, dp(22), 0); f.addView(custom, new FrameLayout.LayoutParams(-1, -2)); card.addView(f, new LinearLayout.LayoutParams(-1, -2, 1)); }
      if (bl[0] != null || bl[1] != null || bl[2] != null) {
        LinearLayout br = new LinearLayout(c); br.setGravity(Gravity.CENTER_VERTICAL); br.setPadding(dp(10), dp(14), dp(16), 0);
        if (bl[1] != null) br.addView(btn(1));
        br.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        if (bl[0] != null) br.addView(btn(0));
        if (bl[2] != null) br.addView(btn(2));
        card.addView(br, new LinearLayout.LayoutParams(-1, -2));
      }
      d.setContentView(card);
      Window w = d.getWindow();
      if (w != null) { w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0)); w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(440)), -2); w.setDimAmount(0.62f); w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); }
      d.show(); return this;
    }
  }

  void log(String s) {
    String line = new java.text.SimpleDateFormat("HH:mm:ss.SSS").format(new Date()) + " " + s;
    Log.i(T, s);
    try { if (file != null) { file.println(line); file.flush(); } } catch (Exception e) {}
    synchronized (logBuf) { logBuf.append(line).append('\n'); if (logBuf.length() > 80000) logBuf.delete(0, logBuf.length() - 60000); }
  }
  void status(String t) { hintText = t; refreshUi(); }
  void note(String t) { log("NOTE " + t); ui.post(() -> Toast.makeText(this, t, Toast.LENGTH_SHORT).show()); }
  void big(String t) { bigText = t; refreshUi(); }
  void small(String t) { smallText = t; refreshUi(); }
  boolean linked() { return !svcType.isEmpty(); }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    try { file = new PrintWriter(new FileWriter(new File(getExternalFilesDir(null), "nxr.log"), true)); } catch (Exception e) {}
    try { F4 = Typeface.createFromAsset(getAssets(), "fonts/BarlowCondensed-Regular.ttf"); F5 = Typeface.createFromAsset(getAssets(), "fonts/BarlowCondensed-Medium.ttf"); F6 = Typeface.createFromAsset(getAssets(), "fonts/BarlowCondensed-SemiBold.ttf"); }
    catch (Exception e) { F4 = F5 = F6 = null; }
    String tn = getPreferences(MODE_PRIVATE).getString("theme", "Dark");
    if (!getPreferences(MODE_PRIVATE).getBoolean("plate1", false)) { tn = "Top plate"; getPreferences(MODE_PRIVATE).edit().putString("theme", tn).putBoolean("plate1", true).apply(); }   // first start opens in the Top plate look; Settings -> Theme changes it
    String te = getIntent().getStringExtra("theme"); if (te != null) tn = te;
    for (int i = 0; i < TH.length; i++) if (TH[i].name.equalsIgnoreCase(tn)) thIdx = i;
    for (int i = 0; i < OPT.length; i++) opt[i] = getPreferences(MODE_PRIVATE).getBoolean("opt_" + OPT[i], opt[i]);
    { SharedPreferences gs = getPreferences(MODE_PRIVATE); gIdx = Math.max(0, Math.min(GUIDES.length - 1, gs.getInt("guide", opt[0] ? 1 : 0))); gVar = Math.max(0, gs.getInt("guideVar", 0)) % GVAR[gIdx]; gCol = Math.max(0, Math.min(2, gs.getInt("guideCol", 0))); gBold = gs.getBoolean("guideBold", false); }
    buildUi();
    log("NX Remote started (version " + VER + ", theme " + th().name + "). Join camera Wi-Fi, then tap the dot at the top left.");
    if (getIntent().getBooleanExtra("demo", false)) {
      log("DEMO values on screen (layout check only, NOT from the camera)");
      hintText = "Demo values - not from the camera";
      parseInfo("<DialModeValue><Supports><S>Auto</S><S>P</S><S>A</S><S>S</S><S>M</S></Supports><Default>M</Default></DialModeValue>"
        + "<ShutterSpeedValue><Supports><S>1/30</S><S>1/40</S><S>1/50</S><S>1/60</S><S>1/80</S><S>1/100</S><S>1/125</S><S>1/160</S><S>1/200</S><S>1/250</S><S>1/6000</S></Supports><Default>1/125</Default></ShutterSpeedValue>"
        + "<ApertureValue><Supports><S>F1.4</S><S>F2.0</S><S>F2.8</S><S>F4.0</S><S>F5.6</S><S>F8.0</S><S>F11</S></Supports><Default>F4.0</Default></ApertureValue>"
        + "<ISOValue><Supports><S>100</S><S>200</S><S>400</S><S>800</S></Supports><Default>200</Default></ISOValue>"
        + "<EVValue><Supports><S>-0.7</S><S>-0.3</S><S>0.0</S><S>+0.3</S></Supports><Default>-0.3</Default></EVValue>"
        + "<WBValue><Supports><S>Auto</S><S>Daylight</S><S>Cloudy</S><S>Fluorescent_W</S><S>Tungsten</S></Supports><Default>Daylight</Default></WBValue><MeteringValue><Supports><S>Multi</S><S>Center-weighted</S><S>Spot</S></Supports><Default>Multi</Default></MeteringValue><QualityValue><Supports><S>Super fine</S><S>Fine</S><S>Normal</S></Supports><Default>Super fine</Default></QualityValue>"
        + "<TouchAF><Supports><S>Off</S><S>Touch AF</S><S>AF Point</S><S>One Touch Shot</S></Supports><Default>Touch AF</Default></TouchAF><AFAreaValue><Supports><S>Selection AF</S><S>Multi AF</S></Supports><Default>Multi AF</Default></AFAreaValue>"
        + "<DriveValue><Supports><S>Single</S><S>Continuous</S><S>Timer (2sec)</S></Supports><Default>Single</Default></DriveValue><AVAILSHOTS>9512</AVAILSHOTS><DefaultFocusState>" + (getIntent().getBooleanExtra("focusdemo", false) ? "af" : "mf") + "</DefaultFocusState>");
      if (getIntent().getStringExtra("shotdemo") != null) {   // interval logic check against a stand-in server, NOT the camera
        svcType.put("urn:demo:service:ContentDirectory:1", getIntent().getStringExtra("shotdemo")); hintText = "TEST MODE - stand-in server, not the camera";
        ivSec = getIntent().getIntExtra("iv", 5); ivCount = getIntent().getIntExtra("ivc", 4); ivDur = getIntent().getIntExtra("ivd", 0);
        String dss = getIntent().getStringExtra("ss"); if (dss != null) synchronized (cur) { cur.put("ShutterSpeedValue", dss); }
        log("DEMO shot stand-in " + getIntent().getStringExtra("shotdemo") + ", interval " + ivSec + " s x " + ivCount + ", shutter " + dss);
      }
      if (getIntent().getBooleanExtra("rawdemo", false)) synchronized (cur) { cur.put("QualityValue", "RAW+Fine"); }
      if (getIntent().getStringExtra("stackdemo") != null) {   // focus stack logic check against the stand-in server, NOT the camera
        ivSec = 0; stackOn = true; Matcher sm = Pattern.compile("(\\d+)x(\\d+)").matcher(getIntent().getStringExtra("stackdemo"));
        while (sm.find() && stN < 9) { stX[stN] = Integer.parseInt(sm.group(1)); stY[stN] = Integer.parseInt(sm.group(2)); stN++; }
        synchronized (cur) { cur.put("TouchAF", getIntent().getBooleanExtra("stackoff", false) ? "Off" : "Touch AF"); }
        log("DEMO focus stack, " + stN + " points");
      }
      if (getIntent().getStringExtra("galdemo") != null) ui.post(this::openGallery);   // gallery layout and save check against a stand-in server, NOT the camera
      if (getIntent().getBooleanExtra("zoomdemo", false)) {   // layout check of the zoom slider, NOT from the camera
        Bitmap g = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888); g.eraseColor(0xff5a6470); lastFrame = g; live = true; img.setImageBitmap(g);
        maxZoom = 50; minZoom = 16; curZoom = 29; zShow = true; applyUi();
      }
      if (getIntent().getStringExtra("livedemo") != null) {   // layout check of the guides over a stand-in picture, NOT from the camera
        try { InputStream in = getAssets().open("tpl/" + getIntent().getStringExtra("livedemo")); Bitmap g = BitmapFactory.decodeStream(in); in.close(); lastFrame = g; live = true; img.setImageBitmap(g); applyUi(); log("DEMO live view picture " + getIntent().getStringExtra("livedemo") + " " + g.getWidth() + "x" + g.getHeight()); }
        catch (Exception e) { log("DEMO live view picture failed: " + e); }
      }
      if (getIntent().getBooleanExtra("focusdemo", false)) {   // layout check of the focus box and focus cells, NOT from the camera
        Bitmap g = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888); g.eraseColor(0xff5a6470); lastFrame = g; live = true; img.setImageBitmap(g);
        tapPX = 30; tapPY = 40; tapState = 1; afCells = "1x2,1x3,1x4,2x2,2x3,2x4,3x2,3x3,3x4,3x5,"; afUntil = Long.MAX_VALUE; applyUi();
      }
    }
  }

  // ---------- screen ----------
  // Red is kept for "not connected", errors and the Stop square. Selections use the theme's highlight colour.
  static final int RED = 0xffe0243a, GREEN = 0xff2fbf71, AMBER = 0xfff0b429;
  static final String NC = "Disconnected - tap the dot at the top left";

  void buildUi() {
    final Th t = th();
    if (fsLive && (galOpen || aboutOpen || eqOpen || tplOpen || settingsOpen)) { fsLive = false; setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT); }
    final int keepScroll = setSv != null ? setSv.getScrollY() : 0, keepTpl = tplSv != null ? tplSv.getScrollY() : 0;
    Window w = getWindow(); w.setStatusBarColor(t.bar); w.setNavigationBarColor(t.bg);
    w.getDecorView().setSystemUiVisibility(t.light ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0);
    Typeface thin = F4;
    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(t.bg);

    // slim top bar: connection dot (tap to connect / disconnect), small title, shots left
    FrameLayout bar = new FrameLayout(this); bar.setBackgroundColor(t.bar); bar.setPadding(dp(8), dp(2), dp(18), dp(2));
    LinearLayout cp = new LinearLayout(this); cp.setGravity(Gravity.CENTER_VERTICAL); cp.setPadding(dp(10), dp(10), dp(14), dp(10));
    dot = new View(this); cp.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
    statv = new FT(this); raw(statv, 16); statv.setLetterSpacing(0.04f); statv.setTextColor(t.text); statv.setMaxLines(1); statv.setPadding(dp(8), 0, 0, 0);
    cp.addView(statv); cp.setOnClickListener(v -> connectTap());
    bar.addView(cp, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.LEFT));
    shotsv = new FT(this); raw(shotsv, 16); shotsv.setLetterSpacing(0.04f); shotsv.setTextColor(t.text);
    bar.addView(shotsv, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.RIGHT));
    root.addView(bar);

    // live view with overlays (timer count, interval progress, focus state)
    FrameLayout fl = new FrameLayout(this); fl.setBackgroundColor(0xff000000);
    img = new ImageView(this); img.setScaleType(ImageView.ScaleType.FIT_CENTER);
    fl.addView(img, new FrameLayout.LayoutParams(-1, -1));
    aids = new Aids(this); fl.addView(aids, new FrameLayout.LayoutParams(-1, -1));
    hint = new FT(this); hint.setTextSize(14); hint.setTextColor(0xff9aa3ad); hint.setGravity(Gravity.CENTER); hint.setPadding(dp(24), 0, dp(24), 0);
    fl.addView(hint, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    ovBig = new FT(this); ovBig.setTextSize(110); ovBig.setTypeface(thin); ovBig.setTextColor(0xffffffff); ovBig.setShadowLayer(dp(6), 0, 0, 0xff000000);
    fl.addView(ovBig, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    ovSmall = new FT(this); ovSmall.setTextSize(14); ovSmall.setTextColor(0xffffffff); ovSmall.setBackground(rr(0xaa000000, 12)); ovSmall.setPadding(dp(10), dp(4), dp(10), dp(4));
    FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT); sp.setMargins(dp(10), dp(10), 0, 0);
    fl.addView(ovSmall, sp);
    focusv = new FT(this); focusv.setTextSize(12); focusv.setTextColor(0xffffffff); focusv.setBackground(rr(0xaa000000, 10)); focusv.setPadding(dp(9), dp(3), dp(9), dp(3));
    FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT); fp.setMargins(0, dp(10), dp(10), 0);
    fl.addView(focusv, fp); focusv.setOnClickListener(v -> pickTouch());
    fsBtn = new FT(this); fsBtn.setText("Full screen"); fsBtn.setTextSize(12); fsBtn.setTextColor(0xffffffff); fsBtn.setBackground(rr(0xaa000000, 10)); fsBtn.setPadding(dp(9), dp(3), dp(9), dp(3));
    fsBtn.setContentDescription("Full screen live view. Turn the phone sideways");
    FrameLayout.LayoutParams fq = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT); fq.setMargins(dp(10), dp(10), 0, 0);
    fl.addView(fsBtn, fq); fsBtn.setOnClickListener(v -> fsSet(true));
    LinearLayout zb = new LinearLayout(this);
    for (final String z : new String[]{"Wide", "Tele"}) {
      TextView zt = new FT(this); zt.setText(z.equals("Wide") ? "W" : "T"); zt.setTextSize(16); zt.setTextColor(0xffffffff); zt.setGravity(Gravity.CENTER);
      zt.setBackground(rr(0xaa000000, 20)); zt.setOnClickListener(v -> zoomTap(z));
      LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(dp(44), dp(40)); zp.setMargins(dp(6), 0, 0, 0); zb.addView(zt, zp);
    }
    FrameLayout.LayoutParams zl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT); zl.setMargins(0, 0, dp(10), dp(10));
    fl.addView(zb, zl); zoomBox = zb;
    // zoom slider: shown by W/T, sits left of them; the camera only has start/stop zoom, so zoomTo() chases the reported focal length
    LinearLayout zr = new LinearLayout(this); zr.setGravity(Gravity.CENTER_VERTICAL); zr.setBackground(rr(0xaa000000, 20)); zr.setPadding(dp(12), 0, dp(4), 0); zr.setClickable(true);
    zlab = new FT(this); zlab.setTextSize(13); zlab.setTextColor(0xffffffff); zr.addView(zlab, new LinearLayout.LayoutParams(dp(50), -2));
    zsb = new SeekBar(this); zsb.setThumbTintList(android.content.res.ColorStateList.valueOf(0xffffffff)); zsb.setProgressTintList(android.content.res.ColorStateList.valueOf(th().accent)); zsb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
    zsb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) zoomTo(minZoom + p); }
      public void onStartTrackingTouch(SeekBar b) { zDrag = true; }
      public void onStopTrackingTouch(SeekBar b) { zDrag = false; zoomTo(minZoom + b.getProgress()); } });
    zr.addView(zsb, new LinearLayout.LayoutParams(0, -2, 1));
    FrameLayout.LayoutParams zrl = new FrameLayout.LayoutParams(-1, dp(40), Gravity.BOTTOM); zrl.setMargins(dp(10), 0, dp(116), dp(10));
    fl.addView(zr, zrl); zoomBar = zr;
    root.addView(fl, new LinearLayout.LayoutParams(-1, Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 2 / 3 + dp(28)));   // shorter side: the screen may still be sideways when full screen closes

    // tool row: active preset (tap to switch), ladder shot, composition guide (tap = next, hold = flip / next form)
    LinearLayout tr = new LinearLayout(this); tr.setGravity(Gravity.CENTER_VERTICAL); tr.setPadding(dp(18), dp(6), dp(18), 0);
    presetV = toolChip(); ladderV = toolChip(); guideV = toolChip(); lensV = toolChip(); ladderV.setText("Ladder");
    lensV.setOnClickListener(v -> pickLens()); lensV.setContentDescription("Lens on the camera. Tap to pick it");
    presetV.setOnClickListener(v -> pickPreset()); ladderV.setOnClickListener(v -> pickLadder());
    guideV.setOnClickListener(v -> pickGuide()); guideV.setOnLongClickListener(v -> guideTurn());
    presetV.setContentDescription("Preset. Tap to pick one"); ladderV.setContentDescription("Ladder shot"); guideV.setContentDescription("Composition guide. Tap for the next, hold to flip");
    tr.addView(presetV, new LinearLayout.LayoutParams(0, dp(36), 1));
    LinearLayout.LayoutParams tl1 = new LinearLayout.LayoutParams(-2, dp(36)); tl1.setMargins(dp(16), 0, 0, 0); tr.addView(ladderV, tl1);
    LinearLayout.LayoutParams tl3 = new LinearLayout.LayoutParams(-2, dp(36)); tl3.setMargins(dp(16), 0, 0, 0); tr.addView(lensV, tl3);
    LinearLayout.LayoutParams tl2 = new LinearLayout.LayoutParams(-2, dp(36)); tl2.setMargins(dp(16), 0, 0, 0); tr.addView(guideV, tl2);
    root.addView(tr);

    // mode strip: one tap per mode
    LinearLayout ms = new LinearLayout(this); ms.setGravity(Gravity.CENTER_VERTICAL); ms.setPadding(dp(1), 0, dp(1), 0);
    { GradientDrawable mg = new GradientDrawable(); mg.setColor(t.sel); mg.setCornerRadius(dp(21)); mg.setStroke(dp(1), mix(t.bg, t.dim, 0.35f)); ms.setBackground(mg); }
    for (int i = 0; i < MODES.length; i++) {
      final String m = MODES[i];
      TextView mv = new FT(this); mv.setText(m); raw(mv, 19); mv.setTypeface(F5); mv.setGravity(Gravity.CENTER);
      mv.setOnClickListener(v -> setMode(m)); modev[i] = mv;
      LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, dp(34), 1); mp.setMargins(dp(3), 0, dp(3), 0); ms.addView(mv, mp);
    }
    LinearLayout.LayoutParams msp = new LinearLayout.LayoutParams(-1, dp(42)); msp.setMargins(dp(18), dp(8), dp(18), 0);
    root.addView(ms, msp);

    // exposure values, the dial for whichever value is selected, then white balance / metering / quality / bracket
    LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(-1, -2); c1.setMargins(dp(18), dp(12), dp(18), dp(4));
    root.addView(cellRow(0), c1);
    dial = new Dial(this);
    root.addView(dial, new LinearLayout.LayoutParams(-1, dp(62)));
    LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(-1, -2); c2.setMargins(dp(18), dp(6), dp(18), 0);
    root.addView(cellRow(4), c2);

    // bottom: timer + interval on the left, smaller shutter in the centre, settings on the right
    FrameLayout bot = new FrameLayout(this);
    shutter = new ShutterView(this);
    bot.addView(shutter, new FrameLayout.LayoutParams(dp(90), dp(90), Gravity.CENTER));
    LinearLayout lb = new LinearLayout(this); lb.setOrientation(LinearLayout.VERTICAL);
    timerV = new FT(this); ivV = new FT(this);
    for (TextView x : new TextView[]{timerV, ivV}) { raw(x, 17); x.setPadding(dp(8), dp(8), dp(8), dp(8)); x.setMaxLines(1); lb.addView(x); }
    timerV.setOnClickListener(v -> pickTimer()); ivV.setOnClickListener(v -> pickInterval());
    FrameLayout.LayoutParams lbp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.LEFT); lbp.setMargins(dp(10), 0, 0, 0);
    bot.addView(lb, lbp);
    // settings: plain text on the Interval line, mirrored on the right of the shutter
    LinearLayout rb = new LinearLayout(this); rb.setOrientation(LinearLayout.VERTICAL); rb.setGravity(Gravity.RIGHT);
    TextView sp0 = new FT(this); burstV = sp0; sp0.setOnClickListener(v -> pickExtras()); TextView sb = new FT(this); sb.setText("Settings"); sb.setTextColor(t.text);
    for (TextView x : new TextView[]{sp0, sb}) { raw(x, 17); x.setPadding(dp(8), dp(8), dp(8), dp(8)); x.setMaxLines(1); rb.addView(x); }
    sb.setOnClickListener(v -> openSettings(true));
    FrameLayout.LayoutParams sbp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.RIGHT); sbp.setMargins(0, 0, dp(10), 0);
    bot.addView(rb, sbp);
    root.addView(bot, new LinearLayout.LayoutParams(-1, 0, 1));

    FrameLayout all = new FrameLayout(this); all.addView(root, new FrameLayout.LayoutParams(-1, -1));
    if (galOpen) { setSv = null; tplSv = null; all.addView(buildGallery(), new FrameLayout.LayoutParams(-1, -1)); }
    else if (aboutOpen) all.addView(buildAbout(), new FrameLayout.LayoutParams(-1, -1));
    else if (eqOpen) all.addView(buildEq(), new FrameLayout.LayoutParams(-1, -1));
    else if (tplOpen) { all.addView(buildTpl(), new FrameLayout.LayoutParams(-1, -1)); final ScrollView s = tplSv; s.post(() -> s.scrollTo(0, keepTpl)); }
    else if (settingsOpen) { all.addView(buildSettings(), new FrameLayout.LayoutParams(-1, -1)); final ScrollView s = setSv; s.post(() -> s.scrollTo(0, keepScroll)); } else setSv = null;
    fsVals = null;
    if (fsLive) {   // full-screen live view, phone sideways: the same live box and shutter, moved into their own layer
      root.removeView(fl); bot.removeView(shutter);
      LinearLayout fs = new LinearLayout(this); fs.setBackgroundColor(0xff000000); fs.setClickable(true);
      fs.addView(fl, new LinearLayout.LayoutParams(0, -1, 1));
      FrameLayout st = new FrameLayout(this); st.setBackgroundColor(t.bg);
      TextView bk = new FT(this); bk.setText("Back"); raw(bk, 18); bk.setTextColor(t.text); bk.setGravity(Gravity.CENTER); bk.setPadding(dp(8), dp(14), dp(8), dp(14)); bk.setOnClickListener(v -> fsSet(false));
      st.addView(bk, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
      st.addView(shutter, new FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER));
      fsVals = new FT(this); raw(fsVals, 17); fsVals.setTextColor(t.text); fsVals.setGravity(Gravity.CENTER); fsVals.setPadding(0, 0, 0, dp(10));
      st.addView(fsVals, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
      fs.addView(st, new LinearLayout.LayoutParams(dp(116), -1));
      all.addView(fs, new FrameLayout.LayoutParams(-1, -1));
      w.getDecorView().setSystemUiVisibility((t.light ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0) | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    setContentView(all);
    if (lastFrame != null && live) img.setImageBitmap(lastFrame);
    applyUi();
  }

  // Top plate rows. base 0: shutter / aperture / ISO / EV as tall numbers with the name under each and a hairline between them.
  // base 4: white balance / metering / quality / bracket as a small name over the value. No card behind either row.
  LinearLayout cellRow(int base) {
    final boolean big = base == 0; final Th t = th();
    LinearLayout row = new LinearLayout(this);
    for (int k = 0; k < 4; k++) {
      final int i = base + k;
      if (big && k > 0) { View ln = new View(this); ln.setBackgroundColor(mix(t.bg, t.dim, 0.35f)); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), -1); lp.setMargins(0, dp(4), dp(10), dp(4)); row.addView(ln, lp); }
      LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(0, dp(2), dp(4), dp(2));
      TextView l = new FT(this); l.setText(PLATE[i]); raw(l, big ? 14 : 13); l.setMaxLines(1);
      TextView v = new FT(this); v.setTypeface(big ? F5 : null); v.setMaxLines(1); v.setIncludeFontPadding(false); v.setGravity(Gravity.LEFT | (big ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL));
      v.setAutoSizeTextTypeUniformWithConfiguration(big ? 20 : 12, big ? 46 : 17, 1, TypedValue.COMPLEX_UNIT_SP);
      if (big) { c.addView(v, new LinearLayout.LayoutParams(-1, dp(48))); c.addView(l, new LinearLayout.LayoutParams(-1, -2)); }
      else { c.addView(l, new LinearLayout.LayoutParams(-1, -2)); c.addView(v, new LinearLayout.LayoutParams(-1, dp(26))); }
      c.setOnClickListener(x -> cellTap(i));
      cv[i] = v; cl[i] = l; cb[i] = c;
      row.addView(c, new LinearLayout.LayoutParams(0, -2, !big && k == 3 ? 0.7f : 1));
    }
    return row;
  }
  CharSequence two(String label, String val, boolean on) {
    android.text.SpannableString s = new android.text.SpannableString(label + "  " + val);
    s.setSpan(new android.text.style.ForegroundColorSpan(th().dim), 0, label.length(), 0);
    s.setSpan(new android.text.style.ForegroundColorSpan(on ? th().accent : th().text), label.length(), s.length(), 0);
    return s;
  }

  // Which values the camera sets itself in each mode (standard P/A/S/M rules; Auto refusal was seen on the camera).
  static boolean lockedIn(String mode, Map<String,List<String>> o, String k) {
    List<String> l = o.get(k);
    if (l == null || l.isEmpty() || mode == null) return true;
    if (mode.equals("Auto")) return true;
    if (mode.equals("P")) return k.equals("ShutterSpeedValue") || k.equals("ApertureValue");
    if (mode.equals("A")) return k.equals("ShutterSpeedValue");
    if (mode.equals("S")) return k.equals("ApertureValue");
    return false;
  }
  // The list the dial shows for a cell: the camera's own list, or the phone-side bracketing choices.
  static List<String> listFor(String k, Map<String,List<String>> o) {
    if (k.equals(BRK)) return Arrays.asList(BRKITEMS);
    List<String> l = o.get(k), use = new ArrayList<>();
    if (l != null) for (String x : l) if (!x.isEmpty() && !x.equalsIgnoreCase("NA")) use.add(x);
    return use;
  }
  static boolean locked(String mode, Map<String,List<String>> o, String k) {
    if (k.equals(BRK)) return false;
    if (Arrays.asList(MENU).contains(k)) return listFor(k, o).isEmpty();
    return lockedIn(mode, o, k);
  }
  int brkIdx() { for (int i = 0; i < BRKV.length; i++) if (BRKV[i][0] == brkN && (brkN == 0 || BRKV[i][1] == brkStep)) return i; return 0; }

  void refreshUi() { ui.post(this::applyUi); }
  void applyUi() {
    if (dial == null) return;
    final Th t = th();
    Map<String,String> c; Map<String,List<String>> o;
    synchronized (cur) { c = new HashMap<>(cur); o = new HashMap<>(opts); }
    c.put(BRK, BRKITEMS[brkIdx()]);
    String mode = c.get("DialModeValue");
    if (locked(mode, o, sel)) for (String k : EXP) if (!lockedIn(mode, o, k)) { sel = k; break; }
    for (int i = 0; i < 8; i++) {
      String k = CELLS[i]; String v = c.get(k); boolean lk = locked(mode, o, k); boolean s = k.equals(sel) && !lk;
      cv[i].setText(v == null || v.equalsIgnoreCase("NA") ? "--" : v);
      cv[i].setTextColor(lk ? t.dim : (s ? t.accent : t.text)); cl[i].setTextColor(s ? t.text : t.dim);
    }
    List<String> ml = o.get("DialModeValue");
    for (int i = 0; i < MODES.length; i++) {
      boolean on = MODES[i].equals(mode), avail = ml != null && ml.contains(MODES[i]);
      modev[i].setBackground(on ? rr(t.text, 17) : null); modev[i].setTextColor(on ? t.bg : avail ? t.text : t.dim); modev[i].setTypeface(on && F6 != null ? Typeface.DEFAULT_BOLD : F5);
    }
    dot.setBackground(rr(live ? GREEN : connecting ? AMBER : RED, 5));
    statv.setText(live ? "Connected" : connecting ? "Connecting" : "Disconnected");
    shotsv.setText(shots < 0 ? "" : String.format(Locale.US, "%,d shots left", shots));
    if (burstV != null) { boolean bm = burstMode(); burstV.setText(two("Extras", bm && stackOn ? "Both" : bm ? "Burst" : stackOn ? "Stack" : "Off", bm || stackOn)); }
    timerV.setText(two("Timer", timerSec == 0 ? "Off" : timerSec + " s", timerSec != 0));
    if (presetV != null) {
      String an = actName; boolean adj = an != null && !snap(c, o).equals(actSnap);
      presetV.setText(two("Preset", an == null ? "Choose" : an + (adj ? " \u00b7 adjusted" : ""), an != null));
      guideV.setText(two("Guide", gname(gIdx, gVar), gIdx != 0));
      Lens lz = mounted(); lensV.setText(two("Lens", lz == null ? "Pick" : lz.zoom() ? lz.lo + "-" + lz.hi : lz.lo + " mm", lz != null));
    }
    ivV.setText(two("Interval", ivSec == 0 ? "Off" : ivSec + " s " + (ivDur > 0 ? "\u00b7 " + dur(ivDur) : ivCount == 0 ? "\u221e" : "\u00d7 " + ivCount), ivSec != 0));
    String tm = c.get("TouchAF"); focusv.setText(focus == null ? "" : stackOn ? focus.toUpperCase() + " \u00b7 Stack " + stN + (stN == 1 ? " point" : " points") : focus.toUpperCase() + (tm != null ? " \u00b7 " + (tm.equals("Off") ? "Touch off" : tm) : "")); focusv.setVisibility(live && focus != null ? View.VISIBLE : View.GONE);
    hint.setText(live ? "" : hintText);
    if (!live) img.setImageBitmap(null);
    ovBig.setText(bigText);
    ovSmall.setText(smallText); ovSmall.setVisibility(smallText.isEmpty() ? View.GONE : View.VISIBLE);
    zoomBox.setVisibility(live && maxZoom > 0 ? View.VISIBLE : View.GONE);
    zoomBar.setVisibility(live && maxZoom > minZoom && zShow ? View.VISIBLE : View.GONE);
    if (maxZoom > minZoom) { zsb.setMax(maxZoom - minZoom); boolean mv = zDrag || zRun; if (!mv && curZoom >= 0) zsb.setProgress(curZoom - minZoom); int zv = mv ? zTarget : curZoom; zlab.setText(zv < 0 ? "" : zv + " mm"); }
    shutter.set(linked(), busy && cancellable);
    if (fsBtn != null) fsBtn.setVisibility(live && !fsLive && smallText.isEmpty() ? View.VISIBLE : View.GONE);
    if (fsVals != null) { StringBuilder fb = new StringBuilder(mode == null ? "--" : mode); for (int i = 0; i < 4; i++) { String v = c.get(CELLS[i]); fb.append('\n').append(v == null || v.equalsIgnoreCase("NA") ? "--" : i == 2 ? "ISO " + v : i == 3 ? "EV " + v : v); } fsVals.setText(fb); }
    if (aids != null) aids.invalidate();
    List<String> l = listFor(sel, o);
    dial.set(l, l.indexOf(c.get(sel)), locked(mode, o, sel));
  }

  void cellTap(int i) {
    Map<String,List<String>> o; String mode;
    synchronized (cur) { o = new HashMap<>(opts); mode = cur.get("DialModeValue"); }
    if (locked(mode, o, CELLS[i])) { lockedNote(CELLS[i]); return; }
    sel = CELLS[i]; dial.pending = -1; applyUi();
  }
  void lockedNote(String key) {
    String mode = show("DialModeValue"); int i = Arrays.asList(CELLS).indexOf(key);
    if (!linked() && mode.equals("--")) note(NC);
    else if (i >= 4) note(LABELS[i] + ": the camera lists no values in " + mode + " mode");
    else note(LABELS[i] + " is set by the camera in " + mode + " mode. Pick another mode above.");
  }
  void setMode(final String v) {
    List<String> l; synchronized (cur) { l = opts.get("DialModeValue"); }
    if (!linked() || l == null || l.isEmpty()) { note(NC); return; }
    if (!l.contains(v)) { note("The camera does not offer mode " + v); return; }
    if (v.equals(show("DialModeValue"))) return;
    new Thread(() -> { synchronized (stepLock) { try {
      if (!sendMode(v)) note("Camera refused mode " + v);
    } catch (Exception e) { log("SetDialMode failed: " + e); note("No answer from camera for mode " + v); } } }).start();
  }

  // ---------- full-screen live view: phone sideways, picture as large as the screen allows ----------
  void fsSet(boolean on) {
    if (on == fsLive) return;
    if (on && !live) { note(NC); return; }
    fsLive = on; setRequestedOrientation(on ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    log("Live view full screen " + (on ? "on (phone sideways)" : "off"));
    buildUi();
  }

  // ---------- settings page: full screen, label left, value or switch right ----------
  boolean settingsOpen; ScrollView setSv;
  void openSettings(boolean on) { settingsOpen = on; setSv = null; buildUi(); }
  @Override public void onBackPressed() { if (fsLive) fsSet(false); else if (galOpen) galBack(); else if (aboutOpen) openAbout(false); else if (eqOpen) openEq(false); else if (tplOpen) openTpl(false); else if (settingsOpen) openSettings(false); else super.onBackPressed(); }

  View buildSettings() {
    final Th t = th();
    LinearLayout pg = new LinearLayout(this); pg.setOrientation(LinearLayout.VERTICAL); pg.setBackgroundColor(t.bg); pg.setClickable(true);
    LinearLayout hb = new LinearLayout(this); hb.setGravity(Gravity.CENTER_VERTICAL); hb.setBackgroundColor(t.bar); hb.setPadding(dp(4), dp(2), dp(16), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(t.text); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4));
    back.setOnClickListener(v -> openSettings(false));
    TextView ht = new FT(this); ht.setText("Settings"); ht.setTextSize(18); ht.setTextColor(t.text);
    hb.addView(back); hb.addView(ht); hb.setOnClickListener(v -> openSettings(false));
    pg.addView(hb);
    ScrollView sv = new ScrollView(this); LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(16), 0, dp(16), dp(28));

    LinearLayout c;
    c = sect(body, "Connection");
    swRow(c, "Restore settings after reconnect", "Re-sends mode, shutter, aperture, ISO and EV", 3);
    valRow(c, "Gallery", "Photos on the camera's card. View them and save full-size copies to Pictures/NX Remote. Live view pauses while it is open", "Open", this::openGallery);

    c = sect(body, "Appearance");
    srow(c, "Theme", null);
    LinearLayout sw = new LinearLayout(this); sw.setPadding(0, 0, 0, dp(12));
    for (int i = 0; i < TH.length; i++) {
      final int ti = i; final Th x = TH[i];
      LinearLayout cell = new LinearLayout(this); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER_HORIZONTAL);
      FrameLayout box = new FrameLayout(this); GradientDrawable g = new GradientDrawable(); g.setColor(x.bg); g.setCornerRadius(dp(10)); g.setStroke(dp(i == thIdx ? 2 : 1), i == thIdx ? t.accent : t.dim); box.setBackground(g);
      View d = new View(this); d.setBackground(rr(x.accent, 8)); box.addView(d, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
      TextView nm = new FT(this); nm.setText(x.name); nm.setTextSize(12); nm.setTextColor(i == thIdx ? t.accent : t.text); nm.setGravity(Gravity.CENTER); nm.setPadding(0, dp(5), 0, 0);
      cell.addView(box, new LinearLayout.LayoutParams(-1, dp(46))); cell.addView(nm);
      cell.setOnClickListener(v -> { thIdx = ti; getPreferences(MODE_PRIVATE).edit().putString("theme", x.name).apply(); log("Theme set to " + x.name); buildUi(); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.setMargins(i == 0 ? 0 : dp(5), 0, i == TH.length - 1 ? 0 : dp(5), 0);
      sw.addView(cell, lp);
    }
    c.addView(sw);

    c = sect(body, "Focus");
    final boolean afLens = "af".equalsIgnoreCase(focus);
    srow(c, "Touch focus", afLens ? "Tap the picture to focus there. 1-Touch Shot also takes the photo." : "Camera reports manual focus - the tap is sent anyway and its answer shown");
    chips(c, TOUCHL, Math.max(0, Arrays.asList(TOUCHM).indexOf(show("TouchAF"))), i -> setTouch(TOUCHM[i]));
    srow(c, "Focus stack", "Tap up to 9 points on the picture, nearest first, then the shutter: one photo focused on each point. Tap a point again to remove it. Merge the photos on a computer.");
    chips(c, new String[]{"Off", "On"}, stackOn ? 1 : 0, i -> setStack(i == 1));
    Map<String,List<String>> fo; synchronized (cur) { fo = new HashMap<>(opts); }
    final List<String> al = listFor("AFAreaValue", fo);
    srow(c, "AF area", al.isEmpty() ? "The camera lists none in this mode" : "Where the camera looks for focus on a normal shot");
    if (!al.isEmpty()) chips(c, al.toArray(new String[0]), al.indexOf(show("AFAreaValue")), i -> setFocusValue("SetAFArea", "AFAreaValue", al.get(i)));

    c = sect(body, "Shooting");
    srow(c, "Bracketing", "Steps shutter speed in M, EV in P, A and S, then returns to the start value");
    chips(c, BRKITEMS, brkIdx(), i -> setValue(BRK, BRKITEMS[i]));
    final int np = presets().size();
    valRow(c, "Presets", "Starting settings for 20 techniques, each with an example photo. Your own saved sets are at the bottom of that page", np == 0 ? "Open" : "Open \u00b7 " + np + " saved", () -> openTpl(true));
    loadEq(); valRow(c, "Equipment", "Your lenses and cameras. Presets suggest a lens from this list, Edit on a preset picks another, and the Lens button on the main screen says which one is mounted", lenses.size() + (lenses.size() == 1 ? " lens" : " lenses"), () -> openEq(true));
    swRow(c, "Volume key shutter", "Either volume key fires the shutter or stops a run", 4);

    c = sect(body, "Live view");
    valRow(c, "Composition guide", "Lines over the picture for placing the subject. On the main screen, tap Guide to pick one from small pictures of the twelve; hold it to flip one or change its form. Nothing is drawn into the photo", GUIDES[gIdx], this::pickGuide);
    srow(c, "Guide lines", "White can vanish against a bright sky");
    chips(c, GCOLN, gCol, i -> { gCol = i; guideSave(); log("Guide lines " + GCOLN[i]); refreshUi(); });
    chips(c, new String[]{"Fine", "Bold"}, gBold ? 1 : 0, i -> { gBold = i == 1; guideSave(); log("Guide lines " + (gBold ? "bold" : "fine")); refreshUi(); });
    swRow(c, "Presets choose the guide", "Apply also switches to the guide that suits the technique", 6);
    swRow(c, "Histogram", "Brightness graph at the bottom left", 1);
    swRow(c, "Freeze-frame", "Hold the last frame for 1 second after a shot", 2);
    swRow(c, "Larger stream", "720 x 480, the largest the camera offers. Off gives 384 x 256. Applies on the next connect", 5);

    c = sect(body, "Support");
    valRow(c, "Re-read camera settings", "Asks the camera for its current values", "", () -> {
      if (!linked()) { note(NC); return; }
      new Thread(() -> { try { String r = soap("GetInfomation", "GPSINFO", "0"); log("<GetInfomation refresh> " + r); parseInfo(r); note("Settings re-read from the camera"); } catch (Exception e) { log("Refresh failed: " + e); note("No answer from camera"); } }).start();
    });
    valRow(c, "View log", "What the app sent and what the camera answered", "", this::showLog);

    c = sect(body, "About");
    valRow(c, "About NX Remote", "Who made it, the source code and the photo credits", "Version " + VER, () -> openAbout(true));

    sv.addView(body); pg.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1)); setSv = sv;
    return pg;
  }
  // ---------- about page: version, unofficial note, author, links, photo and font credits ----------
  static final String VER = "1.0", AUTHOR = "SarHaan@1104", SRC_URL = "https://github.com/fthomas616/nx-remote";
  static final String DONATE_URL = "https://ko-fi.com/sarhaan1104";   // donation page; the row is left out while this is empty
  boolean aboutOpen;
  void openAbout(boolean on) { aboutOpen = on; buildUi(); }
  void web(String u) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) { note("No browser found for " + u); } }
  View buildAbout() {
    final Th t = th();
    LinearLayout pg = new LinearLayout(this); pg.setOrientation(LinearLayout.VERTICAL); pg.setBackgroundColor(t.bg); pg.setClickable(true);
    LinearLayout hb = new LinearLayout(this); hb.setGravity(Gravity.CENTER_VERTICAL); hb.setBackgroundColor(t.bar); hb.setPadding(dp(4), dp(2), dp(16), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(t.text); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4));
    TextView ht = new FT(this); ht.setText("About"); ht.setTextSize(18); ht.setTextColor(t.text);
    hb.addView(back); hb.addView(ht); hb.setOnClickListener(v -> openAbout(false)); back.setOnClickListener(v -> openAbout(false));
    pg.addView(hb);
    ScrollView sv = new ScrollView(this); LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(16), 0, dp(16), dp(28));
    LinearLayout c = sect(body, "NX Remote");
    srow(c, "Version " + VER, "Remote control for the Samsung NX500 over the camera's own Wi-Fi");
    srow(c, "Unofficial", "Not made, approved or supported by Samsung. Samsung and NX are trademarks of Samsung Electronics. Use it at your own risk; it comes with no warranty");
    srow(c, "Made by " + AUTHOR, "Free and open source under the MIT licence");
    srow(c, "The author's kit", "An NX500 with the 16-50mm kit lens and an 85mm f/1.4, plus vintage Nikon and Tamron lenses on a Nikon F to NX mount adapter");
    srow(c, "Tested with", "An NX500 running the nx-patch mod. It uses only the camera's standard remote functions, so stock firmware should work too, but that is untried");
    valRow(c, "Source code", SRC_URL.replace("https://", ""), "Open", () -> web(SRC_URL));
    if (DONATE_URL.length() > 0) valRow(c, "Support the app", "It is free. If it is useful to you, a tip is welcome", "Open", () -> web(DONATE_URL));
    c = sect(body, "Example photos");
    try {
      InputStream in = getAssets().open("credits.json"); ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
      while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
      org.json.JSONArray a = new org.json.JSONArray(bo.toString("UTF-8"));
      for (int i = 0; i < a.length(); i++) { final org.json.JSONObject j = a.getJSONObject(i);
        valRow(c, j.optString("preset"), j.optString("artist") + ", " + j.optString("license") + "\n" + j.optString("file"), "Source", () -> web(j.optString("page"))); }
    } catch (Exception e) { srow(c, "Credits could not be read", String.valueOf(e)); }
    TextView ft = tplLine("The example photos come from Wikimedia Commons and were taken on other cameras. They are cropped and resized to fit; each stays under the licence named beside it. Source opens the photo's page, which needs an internet connection (the camera's Wi-Fi has none).", 12, t.dim);
    ft.setPadding(dp(6), dp(14), dp(6), 0); body.addView(ft);
    c = sect(body, "App icon");
    srow(c, "AI-generated picture", "Made for this app; no photographer or artist to credit");
    c = sect(body, "Lettering");
    srow(c, "Barlow Condensed", "By Jeremy Tribby, SIL Open Font License 1.1");
    sv.addView(body); pg.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    return pg;
  }
  LinearLayout sect(LinearLayout body, String title) {
    TextView h = new FT(this); h.setText(title.toUpperCase()); h.setTextSize(12); h.setLetterSpacing(0.14f); h.setTextColor(th().accent); h.setPadding(dp(6), dp(20), 0, dp(8)); body.addView(h);
    LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(rr(th().card, 14)); c.setPadding(dp(16), dp(2), dp(14), dp(2)); body.addView(c);
    return c;
  }
  LinearLayout srow(LinearLayout card, String label, String sub) {
    if (card.getChildCount() > 0) { View d = new View(this); d.setBackgroundColor((th().dim & 0x00ffffff) | 0x40000000); card.addView(d, new LinearLayout.LayoutParams(-1, dp(1))); }
    LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setMinimumHeight(dp(54)); r.setPadding(0, dp(10), 0, dp(10));
    LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
    TextView a = new FT(this); a.setText(label); a.setTextSize(16); a.setTextColor(th().text); tx.addView(a);
    if (sub != null) { TextView b = new FT(this); b.setText(sub); b.setTextSize(12); b.setTextColor(th().dim); b.setPadding(0, dp(2), dp(10), 0); tx.addView(b); }
    r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1)); card.addView(r);
    return r;
  }
  android.content.res.ColorStateList csl(int on, int off) { return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{on, off}); }
  void swRow(LinearLayout card, String label, String sub, final int oi) {
    final Th t = th(); LinearLayout r = srow(card, label, sub);
    final Switch s = new Switch(this); s.setChecked(opt[oi]);
    s.setThumbTintList(csl(t.accent, t.light ? 0xffffffff : 0xffc8ccd2)); s.setTrackTintList(csl((t.accent & 0x00ffffff) | 0x80000000, t.dim));
    s.setOnCheckedChangeListener((b, on) -> { opt[oi] = on; getPreferences(MODE_PRIVATE).edit().putBoolean("opt_" + OPT[oi], on).apply(); log("Option " + OPT[oi] + "=" + on); refreshUi(); });
    r.addView(s); r.setOnClickListener(v -> s.toggle());
  }
  void valRow(LinearLayout card, String label, String sub, String value, final Runnable act) {
    LinearLayout r = srow(card, label, sub);
    TextView v = new FT(this); v.setText(value + "  \u203a"); v.setTextSize(14); v.setTextColor(th().dim);
    r.addView(v); r.setOnClickListener(x -> act.run());
  }
  java.util.function.IntConsumer chips(LinearLayout card, final String[] labels, int selIdx, final java.util.function.IntConsumer on) {
    final Th t = th(); final TextView[] cs = new TextView[labels.length]; final int[] now = {selIdx};
    LinearLayout r = new LinearLayout(this); r.setPadding(0, 0, 0, dp(12)); r.setBaselineAligned(false);
    final Runnable paint = () -> { for (int j = 0; j < cs.length; j++) {
      GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(8));
      if (j == now[0]) g.setColor(t.accent); else { g.setColor(0); g.setStroke(dp(1), t.dim); }
      cs[j].setBackground(g); cs[j].setTextColor(j == now[0] ? t.bg : t.text); } };
    for (int i = 0; i < labels.length; i++) {
      final int ci = i; TextView c = new FT(this); c.setText(labels[i]); c.setTextSize(13); c.setGravity(Gravity.CENTER); c.setMaxLines(1); c.setPadding(dp(6), 0, dp(6), 0);
      c.setOnClickListener(v -> { now[0] = ci; paint.run(); on.accept(ci); }); cs[i] = c;
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36), 1); /* word width + an equal share of the spare row width */ lp.setMargins(i == 0 ? 0 : dp(3), 0, i == labels.length - 1 ? 0 : dp(3), 0);
      r.addView(c, lp);
    }
    paint.run(); card.addView(r);
    return i -> { now[0] = i; paint.run(); };
  }

  void connectTap() {
    if (connecting || live || linked()) disconnect();
    else new Thread(this::connectAll).start();
  }
  void disconnect() {
    run = false; gen++; svcType.clear(); ctrl.clear(); live = false; tapPX = -1; tapGen++; afCells = null; actName = null; actId = null;
    try { if (srv != null) srv.close(); } catch (Exception e) {}
    log("stopped"); status("Disconnected. Tap the red dot at the top left.");
  }

  @Override public boolean onKeyDown(int kc, KeyEvent e) {
    if (opt[4] && !galOpen && (kc == KeyEvent.KEYCODE_VOLUME_DOWN || kc == KeyEvent.KEYCODE_VOLUME_UP)) { if (e.getRepeatCount() == 0) { log("Volume key pressed: same as the shutter button"); if (burstMode() && linked() && !(busy && cancellable)) { volHold = true; burstDown(); } else shutterTap(); } return true; }
    return super.onKeyDown(kc, e);
  }
  @Override public boolean onKeyUp(int kc, KeyEvent e) {
    if (opt[4] && !galOpen && (kc == KeyEvent.KEYCODE_VOLUME_DOWN || kc == KeyEvent.KEYCODE_VOLUME_UP)) { if (volHold) { volHold = false; burstUp(); } return true; }
    return super.onKeyUp(kc, e);
  }
  void keep(boolean on) { try { Intent i = new Intent(this, KeepAlive.class); if (on) startService(i); else stopService(i); log("keep-awake service " + (on ? "started" : "stopped")); } catch (Exception e) { log("keep-awake service " + on + " failed: " + e); } }

  // ---------- shutter: single shot, phone-side timer, phone-side interval ----------
  boolean stopped(int s0, int g0) { return shotGen != s0 || gen != g0 || !linked(); }

  void shutterTap() {
    if (!linked()) { note(NC); return; }
    if (busy) {
      if (cancellable) {
        shotGen++;
        if (ivShot) {   // Stop during an interval shot: the run ends now, the shot already sent finishes by itself
          stopReq = true; cancellable = false;
          log("Stop tapped: interval run ended, the shot in progress finishes by itself, no more are sent");
          small("Stopped \u00b7 finishing the shot in progress"); note("Interval stopped. The shot in progress will finish.");
        } else log("Stop tapped: countdown / interval run cancelled");
      }
      else { log("Shot: a shot is already in progress, tap ignored"); if (stopReq) note("Stopped. Waiting for the camera to finish the last shot."); }
      return;
    }
    if (tapBusy) { log("Shot: tap focus still in progress, tap ignored"); return; }
    final int ts = timerSec, is = ivSec, ic = ivCount, idur = ivDur, s0 = shotGen, g0 = gen, bn = brkN, bs = brkStep;
    final boolean stk = stackOn && is == 0;
    if (stk && stN < 2) { log("Focus stack: " + stN + " points set, nothing sent"); note("Focus stack: tap at least 2 points on the picture first"); return; }
    busy = true; stopReq = false; ivShot = false; cancellable = ts > 0 || is > 0 || bn > 0 || stk; refreshUi();
    new Thread(() -> { try {
      String dv = show("DriveValue");
      if (dv.toLowerCase().contains("continuous")) { log("Shot: Burst is on - single shot / timer / interval / stack not sent"); note("Burst is on: hold the shutter. Tap Burst to switch it off."); return; }
      if (ts > 0) {
        log("--- Timer " + ts + " sec countdown (phone-side) ---");
        for (int i = ts; i > 0; i--) { big(String.valueOf(i)); Thread.sleep(1000); if (stopped(s0, g0)) { log("Timer cancelled, no shot sent"); return; } }
        big("");
      }
      if (stk) { if (bn > 0) log("Focus stack: bracketing is ignored during a stack"); stack(dv, s0, g0); return; }
      if (stackOn) log("Interval run: focus stack is ignored during an interval run");
      if (is == 0 && bn > 0) { bracket(bn, bs, dv, s0, g0); return; }
      if (is == 0) { if (!doShot(dv, ts)) note("Shot failed - see the log in Settings"); return; }
      if (bn > 0) log("Interval run: bracketing is ignored during an interval run");
      keep(true);
      log("--- Interval run: every " + is + " s, " + (idur > 0 ? "for " + dur(idur) : ic == 0 ? "until Stop" : ic + " shots") + " ---");
      // Dec 23 20:57 run: 10 s shutter with a 5 s interval sent frame 2 one ms after frame 1's answer and the camera hung (battery pull).
      // So: a frame is never sent until the previous one was answered plus GAP; one unanswered shot ends the run and drops the link.
      final long GAP = 1000, tRun = System.currentTimeMillis(), tEnd = idur > 0 ? tRun + idur * 1000L : Long.MAX_VALUE;
      { String ss = cur.get("ShutterSpeedValue"); float ex = 0;
        if (ss != null && ss.endsWith("\"")) try { ex = Float.parseFloat(ss.substring(0, ss.length() - 1)); } catch (Exception e) {}
        int est = (int) Math.ceil(ex + 1 + GAP / 1000f);
        if (ex > 0 && is < est) { log("Interval: " + is + " s is shorter than the " + ss + " exposure, frames will be about " + est + " s apart (next frame waits for the camera's answer + 1 s)"); note("Interval " + is + " s is shorter than the " + ss + " exposure: frames will be about " + est + " s apart"); } }
      int n = 0, ok = 0, fails = 0, skips = 0;
      while (ic == 0 || n < ic) {
        long t0 = System.currentTimeMillis();
        if (n > 0 && t0 >= tEnd) break;
        small("Shot " + (n + 1) + (ic == 0 ? "" : " of " + ic));
        boolean good; afSkip = false; stopSkip = false; Exception silent = null;
        ivShot = true; try { good = doShot(dv, 0, true); } catch (Exception e) { silent = e; good = false; } finally { ivShot = false; }
        if (silent != null) {
          log("Interval: shot " + (n + 1) + " got no answer from the camera (" + silent + "). Run ended after " + ok + " saved; nothing more is sent until you reconnect.");
          if (gen == g0 && linked()) { disconnect(); status("Camera not answering - interval ended. If the camera is frozen, switch it off and on, then tap the red dot."); }
          note("Camera not answering - interval ended, disconnected");
          return;
        }
        if (stopSkip) { log("Interval run stopped: " + n + " tried, " + ok + " saved, " + skips + " skipped (no focus)"); return; }
        n++;
        if (good) { ok++; fails = 0; }
        else if (afSkip) { skips++; log("Interval: frame " + n + " skipped, the camera could not focus (no Shot sent)"); note("Frame " + n + " skipped: no focus"); }
        else if (++fails >= 3) { log("Interval: 3 shots failed in a row, run ended"); note("Interval stopped: 3 shots failed in a row"); break; }
        if (ic != 0 && n >= ic) break;
        if (stopped(s0, g0)) { log("Interval run stopped: " + n + " tried, " + ok + " saved, " + skips + " skipped (no focus)" + (linked() ? "" : " - camera link lost")); return; }
        long next = Math.max(t0 + is * 1000L, System.currentTimeMillis() + GAP);
        if (next >= tEnd) { log("Interval: the set time of " + dur(idur) + " is up before the next frame"); break; }
        if (next > t0 + is * 1000L) log("Interval: frame " + n + " answered after " + (System.currentTimeMillis() - t0) + " ms; next frame held to " + GAP + " ms after the answer (interval " + is + " s)");
        while (true) {
          if (stopped(s0, g0)) { log("Interval run stopped: " + n + " tried, " + ok + " saved, " + skips + " skipped (no focus)" + (linked() ? "" : " - camera link lost")); return; }
          long left = next - System.currentTimeMillis(); if (left <= 0) break;
          small(ok + (ic == 0 ? "" : " of " + ic) + " taken \u00b7 next in " + ((left + 999) / 1000) + " s" + (idur > 0 ? " \u00b7 " + dur((int) Math.max(0, (tEnd - System.currentTimeMillis()) / 1000)) + " left" : ""));
          Thread.sleep(Math.min(left, 200));
        }
      }
      log("Interval run finished: " + n + " tried, " + ok + " saved, " + skips + " skipped (no focus)");
      note("Interval finished: " + ok + " photos" + (skips > 0 ? ", " + skips + " skipped (no focus)" : ""));
    } catch (Exception e) { log("Shot failed: " + e); note("Shot failed - see the log in Settings");
    } finally { if (is > 0) keep(false); busy = false; cancellable = false; stopReq = false; ivShot = false; bigText = ""; smallText = ""; refreshUi(); } }).start();
  }

  // ---------- burst: camera drive Continuous, hold the shutter ----------
  // Old Samsung app (LiveShutter.java): drive Continuous, finger down -> MULTIAF, on a focus lock with the finger still down StartShot (DriveValue ""),
  // finger up -> StopShot (DriveValue ""). It refuses Continuous with a RAW quality on the NX500 (FunctionManager). Same here, plus a time cap.
  static final int BURST_CAP = 3000;
  volatile boolean burstHeld, volHold; volatile int burstGen;
  boolean burstMode() { return show("DriveValue").toLowerCase().contains("continuous"); }
  void burstToggle() {
    if (!linked()) { note(NC); return; }
    if (busy || tapBusy) { log("Burst: busy, tap ignored"); return; }
    final boolean on = !burstMode();
    new Thread(() -> { synchronized (stepLock) { try {
      List<String> dl; synchronized (cur) { dl = opts.get("DriveValue"); }
      String target = null; if (dl != null) for (String d : dl) if (on ? d.toLowerCase().contains("continuous") : d.equals("Single")) target = d;
      if (target == null) { log("Burst: camera does not list drive " + (on ? "Continuous" : "Single") + " (" + dl + "), nothing sent"); note("Camera does not offer " + (on ? "continuous drive" : "Single drive")); return; }
      String q = show("QualityValue");
      if (on && q.toUpperCase().contains("RAW")) { log("Burst: quality is " + q + ", the camera does not take a burst with RAW, nothing sent"); note("Burst needs a JPEG-only quality. Quality is " + q + "."); return; }
      if (busy || tapBusy) return;
      if (!send("SetDrive", "DriveValue", target)) { log("Burst: camera refused SetDrive " + target); note("Camera refused drive " + target); return; }
      log("Burst " + (on ? "on" : "off") + ": camera drive is now " + show("DriveValue"));
      note(on ? "Burst on: hold the shutter, release to stop (" + (BURST_CAP / 1000) + " s at most)" : "Burst off");
    } catch (Exception e) { log("Burst: SetDrive failed: " + e); note("No answer from camera - see the log");
    } finally { refreshUi(); } } }).start();
  }
  void burstUp() { if (burstHeld) { burstHeld = false; log("Burst: shutter released"); } }
  void burstDown() {
    if (busy) { log("Burst: busy, press ignored"); return; }
    if (tapBusy) { log("Burst: tap focus still in progress, press ignored"); return; }
    final int g0 = gen; busy = true; cancellable = false; burstHeld = true; refreshUi();
    new Thread(() -> {
      boolean started = false; String gone = null;
      try {
        log("--- Burst: shutter held, MULTIAF then StartShot, StopShot on release or after " + BURST_CAP + " ms ---");
        if (timerSec > 0 || ivSec > 0 || brkN > 0 || stackOn) log("Burst: timer, interval, bracketing and focus stack are ignored during a burst");
        small("Burst \u00b7 focusing");
        boolean tap = tapPX >= 0, afOk;
        if (tap) { tapGen++; afOk = touchAf(tapPX, tapPY); }
        else {
          String af = soap("MULTIAF", null, null); log("<MULTIAF> " + af);
          Matcher fm = Pattern.compile("(?i)<AFSTATUS>([^<]*)<").matcher(unesc(af));
          String st = fm.find() ? fm.group(1).trim() : null;
          log("AFSTATUS=" + (st == null ? "not in reply" : st));
          showCells(st, tag(unesc(af), "MultiAFStartPos"));
          afOk = !af.startsWith("ERR") && !(st != null && (st.equals("AFFAIL") || st.equals("0")));
        }
        if (!afOk) { log("Burst: no focus lock, StartShot not sent"); note("Burst not started: no focus"); return; }
        if (!burstHeld) { log("Burst: released before focus finished, StartShot not sent"); note("Burst: keep the shutter held down"); return; }
        if (gen != g0 || !linked()) return;
        long t0 = System.currentTimeMillis();
        started = true; gone = "StartShot";
        String r = soap("StartShot", "DriveValue", ""); log("<StartShot> " + r);
        gone = null;
        if (r.startsWith("ERR")) { started = false; log("Burst: camera refused StartShot"); note("Camera refused the burst - see the log"); return; }
        small("Burst \u00b7 release to stop");
        while (burstHeld && gen == g0 && linked() && System.currentTimeMillis() - t0 < BURST_CAP) Thread.sleep(20);
        long held = System.currentTimeMillis() - t0;
        if (burstHeld) log("Burst: " + BURST_CAP + " ms cap reached with the shutter still held");
        if (gen != g0 || !linked()) { log("Burst: link went away during the burst, StopShot not sent"); started = false; return; }
        small("Burst \u00b7 stopping");
        started = false; gone = "StopShot"; rto = 15000;
        String r2; try { r2 = soap("StopShot", "DriveValue", ""); } finally { rto = 8000; }
        gone = null; log("<StopShot> " + r2 + "  (StartShot to StopShot sent: " + held + " ms)");
        if (r2.startsWith("ERR")) note("Camera refused StopShot - see the log");
        else { try { parseExtras(unesc(r2)); } catch (Exception e) {} note("Burst finished (" + (held / 100) / 10f + " s)"); }
        Thread.sleep(1000);   // same rule as interval: nothing more for 1 s after the camera's answer
      } catch (Exception e) {
        log("Burst: no answer from the camera" + (gone != null ? " to " + gone : "") + " (" + e + ")");
        if (started && gen == g0 && linked()) {   // StartShot went out unanswered: one StopShot so the camera is not left shooting, then nothing more
          try { rto = 4000; log("<StopShot after unanswered StartShot> " + soap("StopShot", "DriveValue", "")); } catch (Exception e2) { log("StopShot also unanswered: " + e2); } finally { rto = 8000; }
        }
        if (gen == g0 && linked()) { disconnect(); status("Camera not answering - burst ended. If the camera is frozen, switch it off and on, then tap the red dot."); }
        note("Camera not answering - burst ended, disconnected");
      } finally { burstHeld = false; if (tapPX >= 0) { tapPX = -1; if (aids != null) aids.postInvalidate(); } busy = false; cancellable = false; bigText = ""; smallText = ""; refreshUi(); }
    }).start();
  }

  // Exposure bracketing, phone-side: step the shutter speed (M) or EV (P/A/S) through the camera's list, one normal Shot per step, then put the value back.
  void bracket(int n, int step, String dv, int s0, int g0) throws Exception {
    Map<String,List<String>> o; String mode;
    synchronized (cur) { o = new HashMap<>(opts); mode = cur.get("DialModeValue"); }
    final String key = "M".equals(mode) ? "ShutterSpeedValue" : "EVValue";
    if (lockedIn(mode, o, key)) { log("Bracket: not available in mode " + mode + ", nothing sent"); note("Bracketing needs P, A, S or M mode"); return; }
    List<String> l = o.get(key); int base = l.indexOf(show(key)), half = n / 2;
    if (base < 0 || base - half * step < 0 || base + half * step >= l.size()) { log("Bracket: no room either side of " + show(key) + ", nothing sent"); note("Bracketing: not enough room either side of " + show(key)); return; }
    final String action = EXPACT[Arrays.asList(EXP).indexOf(key)], baseV = l.get(base);
    log("--- Bracket: " + n + " shots, " + step + " list steps apart on " + key + ", centre " + baseV + " ---");
    int ok = 0;
    try {
      for (int i = -half; i <= half; i++) {
        if (stopped(s0, g0)) { log("Bracket stopped"); break; }
        String v = l.get(base + i * step);
        small("Bracket " + (i + half + 1) + " of " + n + " \u00b7 " + v);
        boolean set; synchronized (stepLock) { set = v.equals(show(key)) || send(action, key, v); }
        if (!set) { note("Camera refused " + v + " - bracket ended"); break; }
        Thread.sleep(400);
        if (doShot(dv, 0)) ok++; else { note("Shot failed - bracket ended"); break; }
      }
    } finally {
      if (linked() && !baseV.equals(show(key))) synchronized (stepLock) { try { if (!send(action, key, baseV)) log("Bracket: camera refused return to " + baseV); } catch (Exception e) { log("Bracket: return to " + baseV + " failed: " + e); } }
    }
    log("Bracket finished: " + ok + " of " + n + " saved"); note("Bracket: " + ok + " of " + n + " photos");
  }

  // Focus stack, phone-side: for each tapped point touchAF, and only on AFOK a bare Shot. Same safety rules as the interval run:
  // nothing is sent until the previous command was answered plus 1 s, and one unanswered command ends the run and drops the link.
  void stack(String dv, int s0, int g0) throws Exception {
    final int n; final int[] xs, ys;
    synchronized (stX) { n = stN; xs = stX.clone(); ys = stY.clone(); for (int i = 0; i < 9; i++) stS[i] = 0; }
    if (aids != null) aids.postInvalidate();
    final String tm = show("TouchAF");
    if (!tm.equals("Touch AF") && !tm.equals("One Touch Shot")) synchronized (stepLock) {
      String r = soap("setTouchAFOption", "TOUCH_AF_OPTION", "Touch AF"); log("<setTouchAFOption Touch AF> (for the focus stack, was " + tm + ") " + r);
      if (r.startsWith("ERR")) { note("Camera refused Touch AF - focus stack not started"); return; }
      synchronized (cur) { cur.put("TouchAF", "Touch AF"); } Thread.sleep(500);
    }
    log("--- Focus stack: " + n + " points, touchAF then bare Shot at each, 1 s after every answer ---");
    int ok = 0, miss = 0, done = 0; boolean ended = false; keep(true);
    try {
      for (int i = 0; i < n && !ended; i++) {
        if (i > 0) { long until = System.currentTimeMillis() + 1000; while (System.currentTimeMillis() < until && !stopped(s0, g0)) Thread.sleep(100); }
        if (stopped(s0, g0)) { log("Focus stack stopped before point " + (i + 1)); ended = true; break; }
        small("Stack " + (i + 1) + " of " + n + " \u00b7 focusing");
        tapGen++; boolean lock;
        try { lock = touchAf(xs[i], ys[i]); tapPX = -1; stS[i] = lock ? 1 : 2; if (aids != null) aids.postInvalidate(); }
        catch (Exception e) { tapPX = -1; stS[i] = 2; stackSilent("touchAF at point " + (i + 1), e, ok, g0); return; }
        done++;
        if (!lock) { miss++; log("Focus stack: point " + (i + 1) + " did not lock (" + tapAns + "), no Shot sent"); note("Point " + (i + 1) + " skipped: no focus"); continue; }
        if (stopped(s0, g0)) { log("Focus stack stopped after focusing point " + (i + 1) + ", no Shot sent"); ended = true; break; }
        small("Stack " + (i + 1) + " of " + n + " \u00b7 taking");
        boolean good;
        try { good = bareShot(dv); } catch (Exception e) { stackSilent("Shot at point " + (i + 1), e, ok, g0); return; }
        if (good) ok++; else { log("Focus stack: Shot at point " + (i + 1) + " failed, stack ended"); note("Shot failed - focus stack ended"); ended = true; }
      }
    } finally { keep(false); tapPX = -1; if (aids != null) aids.postInvalidate(); }
    log("Focus stack finished: " + done + " of " + n + " points tried, " + ok + " saved, " + miss + " skipped (no focus)");
    note("Focus stack: " + ok + " of " + n + " photos" + (miss > 0 ? ", " + miss + " skipped (no focus)" : ""));
  }
  void stackSilent(String what, Exception e, int ok, int g0) {
    log("Focus stack: " + what + " got no answer from the camera (" + e + "). Stack ended after " + ok + " saved; nothing more is sent until you reconnect.");
    if (gen == g0 && linked()) { disconnect(); status("Camera not answering - focus stack ended. If the camera is frozen, switch it off and on, then tap the red dot."); }
    note("Camera not answering - focus stack ended, disconnected");
  }
  void stackTap(float fx, float fy) {
    final int px = Math.max(8, Math.min(100, Math.round(fx * 100))), py = Math.max(0, Math.min(88, Math.round(fy * 100)));
    synchronized (stX) {
      for (int i = 0; i < stN; i++) if (Math.abs(stX[i] - px) <= 7 && Math.abs(stY[i] - py) <= 9) {
        log("Focus stack: point " + (i + 1) + " at " + stX[i] + "x" + stY[i] + " removed (phone-side, nothing sent)");
        for (int j = i; j < stN - 1; j++) { stX[j] = stX[j + 1]; stY[j] = stY[j + 1]; stS[j] = stS[j + 1]; }
        stN--; if (aids != null) aids.postInvalidate(); refreshUi(); return;
      }
      if (stN >= 9) { note("9 focus points is the most"); return; }
      stX[stN] = px; stY[stN] = py; stS[stN] = 0; stN++;
      log("Focus stack: point " + stN + " set at " + px + "x" + py + " (phone-side, nothing sent)");
    }
    if (aids != null) aids.postInvalidate(); refreshUi();
  }
  void setStack(boolean on) {
    if (busy) { note("Busy - try again after the shot"); return; }
    stackOn = on; synchronized (stX) { stN = 0; } tapPX = -1; tapGen++;
    log("Focus stack " + (on ? "on" : "off") + " (phone-side, nothing sent to camera)");
    if (on) note("Focus stack on: tap the points to focus on, nearest first, then the shutter");
    ui.post(() -> { if (aids != null) aids.invalidate(); if (settingsOpen) buildUi(); else applyUi(); });
  }

  // The working sequence from the 17:52 build: MULTIAF, then Shot with no arguments.
  // With a tapped focus point showing, the old Samsung app sends touchAF at that point in place of MULTIAF; same here.
  volatile boolean afSkip, stopSkip, stopReq, ivShot;
  boolean doShot(String dv, int ts) throws Exception { return doShot(dv, ts, false); }
  // skipNoFocus (interval runs): when the camera reports AFFAIL, send no Shot. The 21:13 run on Dec 22 hung on a Shot sent after AFFAIL.
  boolean doShot(String dv, int ts, boolean skipNoFocus) throws Exception {
    final boolean tap = tapPX >= 0;
    log("--- Shot sequence: " + (tap ? "touchAF at the tapped point " + tapPX + "x" + tapPY : "MULTIAF") + ", bare Shot (ContentDirectory only), drive=" + dv + ", timer=" + ts + " ---");
    if (tap) { tapGen++; touchAf(tapPX, tapPY); }
    else {
      String af = soap("MULTIAF", null, null); log("<MULTIAF> " + af);
      Matcher fm = Pattern.compile("(?i)<AFSTATUS>([^<]*)<").matcher(unesc(af));
      String st = fm.find() ? fm.group(1).trim() : null;
      log("AFSTATUS=" + (st == null ? "not in reply" : st));
      showCells(st, tag(unesc(af), "MultiAFStartPos"));
      if (skipNoFocus && st != null && (st.equals("AFFAIL") || st.equals("0"))) { afSkip = true; return false; }
    }
    if (skipNoFocus && stopReq) { stopSkip = true; log("Interval: Stop tapped during focus, no Shot sent"); if (tap) { tapPX = -1; if (aids != null) aids.postInvalidate(); } return false; }
    try { return bareShot(dv); } finally { if (tap) { tapPX = -1; if (aids != null) aids.postInvalidate(); } }
  }
  boolean bareShot(String dv) throws Exception {
    final Bitmap fz = lastFrame;
    int wait = dv.toLowerCase().contains("timer") ? 30000 : 8000;
    String ss = cur.get("ShutterSpeedValue");   // long exposures: wait for the exposure (x2 for noise reduction) before giving up
    if (ss != null && ss.endsWith("\"")) try { wait = Math.max(wait, 8000 + (int) (Float.parseFloat(ss.substring(0, ss.length() - 1)) * 2000)); } catch (Exception e) {}
    rto = wait;
    String r; try { r = soap("Shot", null, null); } finally { rto = 8000; }
    log("<Shot> " + r);
    if (r.startsWith("ERR")) return false;
    parseExtras(unesc(r)); refreshUi();
    if (opt[2] && fz != null) { holdUntil = System.currentTimeMillis() + 1000; ui.post(() -> img.setImageBitmap(fz)); }
    preview(r);
    return true;
  }

  // ---------- touch focus ----------
  // Old app (LiveShutter.java): setTouchAFOption picks the mode, touchAF sends AFPOSITION "XxY" in percent of the picture
  // (X at least 8, Y at most 88), reply TOUCHAF_RESULT is AFOK on a lock. A focus box left alone for 5 s is let go with ReleaseSelfTimer 0.
  volatile String tapAns = "";
  boolean touchAf(int px, int py) throws Exception {
    tapPX = px; tapPY = py; tapState = 0; if (aids != null) aids.postInvalidate();
    String r = soap("touchAF", "AFPOSITION", px + "x" + py); log("<touchAF " + px + "x" + py + "> " + r);
    String res = r.startsWith("ERR") ? null : tag(unesc(r), "TOUCHAF_RESULT");
    log("TOUCHAF_RESULT=" + (res == null ? "not in reply" : res));
    tapAns = res != null ? res : r.startsWith("ERR") ? r.substring(0, Math.min(60, r.length())) : "no result in reply";
    boolean ok = "AFOK".equals(res);
    tapState = ok ? 1 : 2; if (aids != null) aids.postInvalidate();
    return ok;
  }
  void liveTap(float fx, float fy) {
    if (!linked() || !live) return;
    if (busy || tapBusy) { log("Tap focus: busy, tap ignored"); return; }
    if (stackOn) { stackTap(fx, fy); return; }
    if (!"af".equalsIgnoreCase(focus)) log("Tap focus: lens reports " + focus + ", sending tap anyway");
    final String tm = show("TouchAF");
    if (!tm.equals("Touch AF") && !tm.equals("One Touch Shot")) { log("Tap focus: camera touch mode is " + tm + ", nothing sent"); note("Touch focus is off - tap the AF tag at the top right of the picture"); return; }
    final int px = Math.max(8, Math.min(100, Math.round(fx * 100))), py = Math.max(0, Math.min(88, Math.round(fy * 100)));
    final int g = ++tapGen, g0 = gen; tapBusy = true;
    new Thread(() -> {
      boolean shot = false;
      try {
        boolean ok = touchAf(px, py);
        if (!ok) note("Focus did not lock - camera said: " + tapAns);
        else if (tm.equals("One Touch Shot") && burstMode()) { log("One Touch Shot: Burst is on, focus only, no Shot sent"); }
        else if (tm.equals("One Touch Shot")) {
          busy = true; refreshUi();
          try { log("--- One Touch Shot: focus locked, bare Shot ---"); shot = bareShot(show("DriveValue")); if (!shot) note("Shot failed - see the log in Settings"); } finally { busy = false; }
        }
      } catch (Exception e) { log("Tap focus failed: " + e); tapState = 2; note("No answer from camera for tap focus"); }
      finally { tapBusy = false; refreshUi(); }
      try {
        Thread.sleep(shot ? 1000 : 5000);
        if (tapGen != g || gen != g0) return;   // a newer tap or a shot took over
        tapPX = -1; if (aids != null) aids.postInvalidate();
        if (!shot && linked() && !busy) log("<ReleaseSelfTimer 0> (focus box left for 5 s) " + soap("ReleaseSelfTimer", "RELEASETIMER", "0"));
      } catch (Exception e) { log("focus release failed: " + e); }
    }).start();
  }
  // Focus cells from MULTIAF: "row x column" pairs on the camera's 7 wide by 5 high grid, counted from 0 (old app autoFocusL5x7).
  void showCells(String st, String start) {
    if (st == null || st.equals("AF_MF")) return;
    if (st.matches("(\\d+x\\d+,?)+")) afCells = st; else if (st.equals("AFFAIL") || st.equals("0")) afCells = "FAIL"; else return;
    afX0 = 31; afY0 = 27;
    try { Matcher m = Pattern.compile("(\\d+)x(\\d+)").matcher(start == null ? "" : start); if (m.find()) { float x = Float.parseFloat(m.group(1)), y = Float.parseFloat(m.group(2)); if (x + 7 * 5.43f <= 100 && y + 5 * 9.2f <= 100) { afX0 = x; afY0 = y; } } } catch (Exception e) {}
    afUntil = System.currentTimeMillis() + 2000;
    if (aids != null) { aids.postInvalidate(); aids.postInvalidateDelayed(2100); }
  }
  void pickTouch() {
    if (!linked()) { note(NC); return; }
    dlg("Touch focus (now " + (stackOn ? "Focus stack" : show("TouchAF").replace("One Touch", "1-Touch")) + ")").setItems(new String[]{TOUCHL[0], TOUCHL[1], TOUCHL[2], "Focus stack"}, (dg, w) -> {
      if (w == 3) { if (!stackOn) setStack(true); else { synchronized (stX) { stN = 0; } if (aids != null) aids.invalidate(); refreshUi(); note("Focus stack points cleared"); } }
      else { if (stackOn) setStack(false); setTouch(TOUCHM[w]); }
    }).show();
  }
  void setTouch(final String v) {
    if (!linked()) { note(NC); if (settingsOpen) buildUi(); return; }
    new Thread(() -> { synchronized (stepLock) { try {
      String r = soap("setTouchAFOption", "TOUCH_AF_OPTION", v); log("<setTouchAFOption " + v + "> " + r);
      if (r.startsWith("ERR")) note("Camera refused touch focus " + v + ": " + r.substring(0, Math.min(60, r.length())));
      else { synchronized (cur) { cur.put("TouchAF", v); } getPreferences(MODE_PRIVATE).edit().putString("touch", v).apply(); tapPX = -1; tapGen++; }
    } catch (Exception e) { log("setTouchAFOption failed: " + e); note("No answer from camera for touch focus"); }
    ui.post(() -> { if (settingsOpen) buildUi(); else applyUi(); }); } }).start();
  }
  void setFocusValue(final String action, final String key, final String v) {
    if (!linked()) { note(NC); if (settingsOpen) buildUi(); return; }
    new Thread(() -> { synchronized (stepLock) { try {
      if (!send(action, key, v)) note("Camera refused " + v);
    } catch (Exception e) { log(action + " failed: " + e); note("No answer from camera for " + v); }
    ui.post(() -> { if (settingsOpen) buildUi(); }); } }).start();
  }

  void zoomTap(String z) {   // first tap shows the slider; with it showing, W/T step 2 mm
    if (!zShow) { zShow = true; zHideAt = SystemClock.uptimeMillis() + 6000; ui.postDelayed(this::zoomHide, 6100); applyUi(); return; }
    int base = zRun ? zTarget : curZoom; if (base < 0) { note("Camera has not reported the zoom position"); return; }
    zoomTo(base + (z.equals("Wide") ? -2 : 2));
  }
  void zoomHide() {
    if (!zShow) return; long left = zHideAt - SystemClock.uptimeMillis();
    if (zDrag || zRun || left > 0) { ui.postDelayed(this::zoomHide, Math.max(left, 500)); return; }
    zShow = false; applyUi();
  }
  void zoomTo(int want) {
    zHideAt = SystemClock.uptimeMillis() + 6000;
    if (!linked()) { if (!zDrag) note(NC); return; }
    zTarget = Math.max(minZoom, Math.min(maxZoom, want)); refreshUi();
    if (zRun) return; zRun = true;
    new Thread(() -> { try {
      int pass = 0, lastT = -1;
      while (true) {
        int t = zTarget, c = curZoom; if (c < 0) { log("zoom: camera has not reported a position"); break; }
        if (t != lastT) { pass = 0; lastT = t; }
        int d = t - c, dist = Math.abs(d);
        if (dist <= 1 || pass >= 4) { if (zDrag) { Thread.sleep(50); continue; } break; }
        pass++; final boolean tele = d > 0; String dir = tele ? "Tele" : "Wide";
        soap("StartZoom", "ZoomDirection", dir);
        long t0 = SystemClock.uptimeMillis(), lim = dist <= 4 ? dist * 20L : dist * 45L + 300;
        while (SystemClock.uptimeMillis() - t0 < lim) {
          int now = curZoom, tt = zTarget;
          if (dist > 4 && (tele ? now >= tt - 1 : now <= tt + 1)) break;
          Thread.sleep(10); }
        String r = soap("StopZoom", "ZoomDirection", dir);
        Matcher m = Pattern.compile("<CURRENTZOOM>(\\d+)</CURRENTZOOM>").matcher(r); if (m.find()) curZoom = Integer.parseInt(m.group(1)); else log("<StopZoom> " + r);
        log("zoom " + dir + " " + c + " -> " + curZoom + " (target " + zTarget + ", pass " + pass + ")");
        refreshUi(); Thread.sleep(120);
      }
    } catch (Exception e) { log("Zoom failed: " + e); } finally { zRun = false; zHideAt = SystemClock.uptimeMillis() + 6000; refreshUi(); } }).start();
  }

  // ---------- exposure settings ----------
  // Reads the setting blocks out of any camera reply. A block with <Supports> carries the
  // allowed list plus <Default> (the current value); a block without it is just the current value.
  void parseInfo(String raw) {
    String x = unesc(raw);
    synchronized (cur) {
      for (String k : KEYS) {
        Matcher m = Pattern.compile("(?s)<" + k + ">(.*?)</" + k + ">").matcher(x);
        if (!m.find()) continue;
        String b = m.group(1);
        if (b.contains("<Supports>")) {
          List<String> l = new ArrayList<>();
          Matcher sm = Pattern.compile("<S>([^<]*)</S>").matcher(b);
          while (sm.find()) l.add(sm.group(1));
          opts.put(k, l);
          String d = tag(b, "Default"); if (d != null) cur.put(k, d); else if (l.isEmpty()) cur.remove(k);
        } else if (!b.contains("<")) cur.put(k, b.trim());
      }
      StringBuilder lg = new StringBuilder("SETTINGS");
      for (String k : KEYS) lg.append(' ').append(k).append('=').append(cur.get(k)).append(" (").append(opts.get(k) == null ? 0 : opts.get(k).size()).append(" options)");
      log(lg.toString());
    }
    parseExtras(x);
    refreshUi();
  }
  void parseExtras(String x) {
    try {
      Matcher m = Pattern.compile("<AVAILSHOTS>(\\d+)</AVAILSHOTS>").matcher(x); if (m.find()) shots = Integer.parseInt(m.group(1));
      m = Pattern.compile("<MaxZoom>(\\d+)</MaxZoom>").matcher(x); if (m.find()) maxZoom = Integer.parseInt(m.group(1));
      m = Pattern.compile("<MinZoom>(\\d+)</MinZoom>").matcher(x); if (m.find()) minZoom = Integer.parseInt(m.group(1));
      m = Pattern.compile("<DefaultZoom>(\\d+)</DefaultZoom>").matcher(x); if (m.find() && !zRun) curZoom = Integer.parseInt(m.group(1));
      m = Pattern.compile("<DefaultFocusState>([^<]*)</DefaultFocusState>").matcher(x); if (m.find()) focus = m.group(1).trim();
    } catch (Exception e) {}
  }
  String show(String k) { String v; synchronized (cur) { v = cur.get(k); } return v == null ? "--" : v; }

  // Sends one value from the dial, spelled exactly as the camera lists it.
  boolean send(String action, String key, String v) throws Exception {
    String r = soap(action, key, v.replace("&", "&amp;").replace("\"", "&quot;"));
    log("<" + action + " " + v + "> " + r);
    if (r.startsWith("ERR")) return false;
    synchronized (cur) { cur.put(key, v); }
    parseInfo(r.replaceAll("(?s)<" + key + ">.*?</" + key + ">", ""));
    return true;
  }
  boolean sendMode(String v) throws Exception {
    String r = soap("SetDialMode", "DialModeValue", v);
    log("<SetDialMode " + v + "> " + r);
    if (r.startsWith("ERR")) return false;
    parseInfo(r); if (!unesc(r).contains("<DialModeValue>")) { synchronized (cur) { cur.put("DialModeValue", v); } parseInfo(""); }
    return true;
  }
  // Sends a saved set (mode first, then the values that mode lets you change). Used by restore-after-reconnect and by presets.
  void applySet(final Map<String,String> w, final String why) {
    synchronized (stepLock) { try {
      log("--- " + why + ": " + w + " ---");
      String mode = w.get("DialModeValue");
      if (mode != null && !mode.equals(show("DialModeValue"))) {
        List<String> ml; synchronized (cur) { ml = opts.get("DialModeValue"); }
        if (ml == null || !ml.contains(mode)) { log(why + ": camera does not list mode " + mode + ", nothing sent"); note(why + ": camera does not offer mode " + mode); return; }
        if (!sendMode(mode)) { log(why + ": camera refused mode " + mode); note(why + ": camera refused mode " + mode); return; }
        Thread.sleep(300);
      }
      int sent = 0, refused = 0;
      for (String k : new String[]{"ISOValue","ApertureValue","ShutterSpeedValue","EVValue"}) {
        String v = w.get(k); if (v == null || v.isEmpty()) continue;
        Map<String,List<String>> o; String m; synchronized (cur) { o = new HashMap<>(opts); m = cur.get("DialModeValue"); }
        if (lockedIn(m, o, k) || ("M".equals(m) && k.equals("EVValue")) || v.equals(show(k))) continue;
        if (!o.get(k).contains(v)) { log(why + ": camera does not list " + k + " " + v + ", skipped"); continue; }
        if (send(EXPACT[Arrays.asList(EXP).indexOf(k)], k, v)) sent++; else refused++;
        Thread.sleep(200);
      }
      log(why + " finished: " + sent + " sent, " + refused + " refused");
      if (refused > 0) note(why + ": camera refused " + refused + " value" + (refused > 1 ? "s" : ""));
    } catch (Exception e) { log(why + " failed: " + e); note(why + " failed - see the log"); } }
  }
  // After live view starts: put the camera drive back to Single, then re-send the settings from before the reconnect.
  void afterConnect() {
    final int g0 = gen; final Map<String,String> w; synchronized (cur) { w = new HashMap<>(want); }
    new Thread(() -> { try {
      for (int i = 0; i < 40 && !live && g0 == gen; i++) Thread.sleep(250);
      if (g0 != gen || !linked()) return;
      List<String> dl; synchronized (cur) { dl = opts.get("DriveValue"); }
      String dv = show("DriveValue");
      if (!dv.equals("Single") && dl != null && dl.contains("Single")) synchronized (stepLock) { log("Camera drive is " + dv + ", setting it back to Single"); if (!send("SetDrive", "DriveValue", "Single")) log("SetDrive Single refused"); }
      if (!(opt[3] && w.get("DialModeValue") != null) && live && !getIntent().getBooleanExtra("demo", false)) {   // nothing to put back: start in M, not the camera's own Auto
        List<String> ml; synchronized (cur) { ml = opts.get("DialModeValue"); } String m0 = show("DialModeValue");
        if (!"M".equals(m0) && ml != null && ml.contains("M")) synchronized (stepLock) {
          log("Start mode: camera is in " + m0 + ", setting M");
          if (sendMode("M")) refreshUi(); else { log("Start mode: camera refused M"); note("Camera refused mode M - it stays in " + m0); }
        }
      }
      if (opt[3] && w.get("DialModeValue") != null) applySet(w, "Restore after reconnect");
      String tw = getPreferences(MODE_PRIVATE).getString("touch", "Off"); List<String> tl; synchronized (cur) { tl = opts.get("TouchAF"); }
      if (opt[3] && !tw.equals("Off") && tl != null && tl.contains(tw) && !tw.equals(show("TouchAF"))) synchronized (stepLock) {
        String r = soap("setTouchAFOption", "TOUCH_AF_OPTION", tw); log("<setTouchAFOption " + tw + "> (restore) " + r);
        if (!r.startsWith("ERR")) { synchronized (cur) { cur.put("TouchAF", tw); } refreshUi(); }
      }
    } catch (Exception e) { log("after-connect failed: " + e); } }).start();
  }

  void setValue(final String key, final String v) {
    if (key.equals(BRK)) {   // phone-side, nothing is sent to the camera
      int i = Arrays.asList(BRKITEMS).indexOf(v); if (i < 0) return;
      brkN = BRKV[i][0]; brkStep = BRKV[i][1];
      log("Bracketing set to " + (brkN == 0 ? "Off" : brkN + " shots, " + brkStep + " list steps apart") + " (phone-side: shutter speed in M, EV in P/A/S)"); dialReset(); return;
    }
    if (!linked()) { note(NC); dialReset(); return; }
    final int ei = Arrays.asList(EXP).indexOf(key);
    final String action = ei >= 0 ? EXPACT[ei] : MENUACT[Arrays.asList(MENU).indexOf(key)];
    new Thread(() -> { synchronized (stepLock) { try {
      if (!send(action, key, v)) { note("Camera refused " + v); dialReset(); }
    } catch (Exception e) { log(action + " failed: " + e); note("No answer from camera for " + v); dialReset(); } } }).start();
  }
  void dialReset() { ui.post(() -> { if (dial != null) dial.pending = -1; applyUi(); }); }

  // Self-timer is counted on the phone (the old Samsung app does the same); the camera fires at once on Shot.
  void pickTimer() {
    final int[] secs = {0, 2, 5, 10}; final String[] items = {"Off", "2 sec", "5 sec", "10 sec"};
    dlg("Timer (now " + (timerSec == 0 ? "Off" : timerSec + " sec") + ")").setItems(items, (dg, w) -> {
      timerSec = secs[w]; log("Timer set to " + items[w] + " (phone-side countdown, nothing sent to camera)"); refreshUi();
    }).show();
  }
  // Extras: Burst and Focus stack in one panel. A chip tap closes the panel and runs the same code as before (burstToggle / setStack).
  void pickExtras() {
    final boolean bm = burstMode(); final Th t = th();
    final Sheet b = dlg("Extras (now " + (bm && stackOn ? "Burst and Focus stack on" : bm ? "Burst on" : stackOn ? "Focus stack on" : "Off") + ")");
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    TextView l1 = cap("Burst"); l1.setPadding(0, dp(4), 0, dp(4)); col.addView(l1);
    TextView d1 = new FT(this); d1.setText("Hold the shutter to shoot, release to stop."); d1.setTextSize(12); d1.setTextColor(t.dim); d1.setPadding(0, 0, 0, dp(8)); col.addView(d1);
    chips(col, new String[]{"Off", "On"}, bm ? 1 : 0, i -> { if (b.d != null) b.d.dismiss(); if ((i == 1) != burstMode()) burstToggle(); });
    TextView l2 = cap("Focus stack"); l2.setPadding(0, dp(10), 0, dp(4)); col.addView(l2);
    TextView d2 = new FT(this); d2.setText("Tap points on the picture, nearest first, then the shutter: one photo per point."); d2.setTextSize(12); d2.setTextColor(t.dim); d2.setPadding(0, 0, 0, dp(8)); col.addView(d2);
    chips(col, new String[]{"Off", "On"}, stackOn ? 1 : 0, i -> { if (b.d != null) b.d.dismiss(); if ((i == 1) != stackOn) setStack(i == 1); });
    TextView l3 = new FT(this); l3.setText("With both on, the shutter takes a burst and the stack waits."); l3.setTextSize(12); l3.setTextColor(t.dim); col.addView(l3);
    b.setView(col).setNegativeButton("Close", null).show();
  }
  // Interval / time lapse is also counted on the phone: one normal Shot every N seconds.
  void pickInterval() {
    final SharedPreferences sp = getPreferences(MODE_PRIVATE);
    final String[] units = {"shots", "seconds", "minutes", "hours"}; final int[] mult = {0, 1, 60, 3600};
    Sheet b = dlg("Interval (now " + (ivSec == 0 ? "Off" : "every " + ivSec + " sec" + (ivDur > 0 ? " for " + dur(ivDur) : ivCount > 0 ? ", " + ivCount + " shots" : ", until Stop")) + ")");
    final Th t = th(); final int[] qs = {1, 5, 10, 30, 60}; final int[] unit = {Math.max(0, Math.min(3, sp.getInt("ivu", 2)))};
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    TextView l1 = cap("Take a picture every"); l1.setPadding(0, dp(4), 0, dp(8)); col.addView(l1);
    LinearLayout r1 = new LinearLayout(this); r1.setGravity(Gravity.CENTER_VERTICAL); r1.setPadding(0, 0, 0, dp(10));
    final int s0 = ivSec > 0 ? ivSec : sp.getInt("ivs", 1);
    final EditText es = field(""); es.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); es.setText(String.valueOf(s0)); es.setGravity(Gravity.CENTER);
    r1.addView(es, new LinearLayout.LayoutParams(dp(104), -2));
    TextView u1 = new FT(this); u1.setText("seconds"); u1.setTextSize(16); u1.setTextColor(t.text); u1.setPadding(dp(12), 0, 0, 0); r1.addView(u1);
    col.addView(r1);
    int qi = -1; for (int i = 0; i < qs.length; i++) if (qs[i] == s0) qi = i;
    final java.util.function.IntConsumer qsel = chips(col, new String[]{"1 s", "5 s", "10 s", "30 s", "60 s"}, qi, i -> { es.setText(String.valueOf(qs[i])); es.setSelection(es.getText().length()); });
    es.addTextChangedListener(new android.text.TextWatcher() {
      public void beforeTextChanged(CharSequence a, int b1, int c1, int d1) {} public void onTextChanged(CharSequence a, int b1, int c1, int d1) {}
      public void afterTextChanged(android.text.Editable e) { int k = -1; for (int i = 0; i < qs.length; i++) if (String.valueOf(qs[i]).equals(e.toString().trim())) k = i; qsel.accept(k); } });
    TextView l2 = cap("Keep going for"); l2.setPadding(0, dp(10), 0, dp(8)); col.addView(l2);
    final EditText en = field("until Stop"); en.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); en.setGravity(Gravity.CENTER);
    int pn = sp.getInt("ivn", 0); if (pn > 0) en.setText(String.valueOf(pn));
    LinearLayout r2 = new LinearLayout(this); r2.setPadding(0, 0, 0, dp(10)); r2.addView(en, new LinearLayout.LayoutParams(dp(150), -2)); col.addView(r2);
    chips(col, units, unit[0], i -> unit[0] = i);
    TextView l3 = new FT(this); l3.setText("Leave the number empty to run until you tap Stop."); l3.setTextSize(12); l3.setTextColor(t.dim); col.addView(l3);
    ScrollView isv = new ScrollView(this); isv.addView(col);
    b.setView(isv).setNegativeButton("Cancel", null)
      .setNeutralButton("Off", (dg, w) -> { ivSec = 0; ivCount = 0; ivDur = 0; log("Interval set to Off"); refreshUi(); })
      .setPositiveButton("Set", (dg, w) -> {
        int s = 0, n = 0; try { s = Integer.parseInt(es.getText().toString().trim()); } catch (Exception e) {}
        try { n = Integer.parseInt(en.getText().toString().trim()); } catch (Exception e) {}
        if (s < 1 || s > 3600) { note("Interval must be 1 to 3600 seconds - nothing changed"); return; }
        int u = unit[0]; long d = (long) n * mult[u];
        if (n < 0 || n > 100000 || d > 86400) { note("That run is too long (limit 24 hours) - nothing changed"); return; }
        ivSec = s; ivCount = u == 0 ? n : 0; ivDur = u == 0 ? 0 : (int) d;
        sp.edit().putInt("ivs", s).putInt("ivn", n).putInt("ivu", u).apply();
        log("Interval set to every " + s + " sec, " + (n == 0 ? "until Stop" : u == 0 ? n + " shots" : "for " + dur(ivDur)) + " (phone-side, nothing sent to camera)"); refreshUi();
      }).show();
  }
  static String dur(int sec) { return sec < 60 ? sec + " sec" : sec < 3600 ? (sec / 60) + " min" + (sec % 60 == 0 ? "" : " " + (sec % 60) + " sec") : (sec / 3600) + " h " + (sec % 3600 / 60) + " min"; }

  // Presets: a named set of mode + shutter + aperture + ISO + EV, kept on the phone.
  List<String[]> presets() {
    List<String[]> l = new ArrayList<>();
    for (String ln : getPreferences(MODE_PRIVATE).getString("presets", "").split("\n")) { String[] p = ln.split("\t", -1); if (p.length == 6 || p.length == 7 || p.length == 12) { int n0 = p.length; p = Arrays.copyOf(p, 14); for (int i = n0; i < 14; i++) p[i] = ""; } if (p.length == 14) l.add(p); }
    return l;
  }
  void savePresets(List<String[]> l) { StringBuilder sb = new StringBuilder(); for (String[] p : l) sb.append(String.join("\t", p)).append('\n'); getPreferences(MODE_PRIVATE).edit().putString("presets", sb.toString()).apply(); }
  void pickPresets() {
    final List<String[]> l = presets(); final String[] items = new String[l.size() + 1];
    for (int i = 0; i < l.size(); i++) { String[] p = l.get(i); items[i] = p[0] + "  (" + p[1] + " " + p[2] + " " + p[3] + " ISO " + p[4] + ")"; }
    items[l.size()] = "Save current settings as\u2026";
    dlg("Presets").setItems(items, (dg, w) -> {
      if (w == l.size()) {
        if (show("DialModeValue").equals("--")) { note("Disconnected - nothing to save"); return; }
        final EditText et = field("Name");
        dlg("Save preset: " + show("DialModeValue") + " " + show("ShutterSpeedValue") + " " + show("ApertureValue") + " ISO " + show("ISOValue")).setView(et).setNegativeButton("Cancel", null).setPositiveButton("Save", (d2, w2) -> {
          String nm = et.getText().toString().replace("\t", " ").replace("\n", " ").trim(); if (nm.isEmpty()) nm = "Preset " + (l.size() + 1);
          String[] p = ownNow(nm, null);
          l.add(p); savePresets(l); log("Preset saved: " + String.join(" | ", p)); note("Preset saved: " + nm); if (settingsOpen) buildUi();
        }).show();
        return;
      }
      final String[] p = l.get(w);
      dlg(p[0]).setItems(new String[]{"Apply", "Delete"}, (d2, w2) -> {
        if (w2 == 1) { l.remove(p); savePresets(l); ownDrop(p[6]); log("Preset deleted: " + p[0]); if (settingsOpen) buildUi(); return; }
        if (!linked()) { note(NC); return; }
        final Map<String,String> m = new HashMap<>(); for (int i = 0; i < 5; i++) if (!p[i + 1].isEmpty()) m.put(PKEYS[i], p[i + 1]);
        new Thread(() -> applySet(m, "Preset " + p[0])).start();
      }).show();
    }).show();
  }

  // ---------- technique presets: researched starting points, each with an example photo (assets/tpl) ----------
  boolean tplOpen; ScrollView tplSv; List<Tpl> tpls; String tplLast; final Map<String,Bitmap> tplThumb = new HashMap<>();
  void openTpl(boolean on) { tplOpen = on; tplSv = null; buildUi(); }
  static String[] jarr(org.json.JSONObject j, String k) throws Exception {
    org.json.JSONArray a = j.optJSONArray(k); if (a == null) return new String[0];
    String[] r = new String[a.length()]; for (int i = 0; i < r.length; i++) r[i] = a.getString(i); return r;
  }
  static String jstr(org.json.JSONObject j, String k) { return j.isNull(k) ? null : j.optString(k); }
  void loadTpls() {
    if (tpls != null) return;
    tpls = new ArrayList<>(); tplLast = getPreferences(MODE_PRIVATE).getString("tplLast", null);
    try {
      InputStream in = getAssets().open("tpl/presets.json"); ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
      while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
      org.json.JSONArray a = new org.json.JSONArray(bo.toString("UTF-8"));
      for (int i = 0; i < a.length(); i++) {
        org.json.JSONObject j = a.getJSONObject(i); Tpl p = new Tpl();
        p.id = jstr(j, "id"); p.title = jstr(j, "title"); p.img = jstr(j, "img"); p.credit = jstr(j, "credit"); p.lens = jstr(j, "lens"); p.mode = jstr(j, "mode");
        p.ss = jstr(j, "ss"); p.av = jstr(j, "av"); p.iso = jstr(j, "iso"); p.isoAlt = jstr(j, "isoAlt"); p.ev = jstr(j, "ev"); p.meter = jstr(j, "meter"); p.wb = jstr(j, "wb"); p.drive = jstr(j, "drive");
        p.need = jstr(j, "need"); p.fl0 = j.optInt("fl0", 0); p.fl1 = j.optInt("fl1", 0); { String wt = j.optString("want", ""); p.wFast = wt.contains("f"); p.wMacro = wt.contains("m"); p.wRing = wt.contains("r"); }
        p.timer = j.optInt("timer", 0); p.hand = jarr(j, "hand"); p.how = jarr(j, "how"); p.adjust = jarr(j, "adjust");
        p.orig = p.copy(); tplOver(p);
        tpls.add(p);
      }
      log("Presets: " + tpls.size() + " technique presets loaded");
    } catch (Exception e) { log("Presets: could not load the list: " + e); }
  }
  Bitmap tplBitmap(Tpl p, int sample) {
    try { InputStream in = getAssets().open("tpl/" + p.img); BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = sample; Bitmap b = BitmapFactory.decodeStream(in, null, o); in.close(); return b; }
    catch (Exception e) { log("Presets: no picture " + p.img + ": " + e); return null; }
  }
  TextView tplLine(String s, int sp, int color) { TextView v = new FT(this); v.setText(s); v.setTextSize(sp); v.setTextColor(color); return v; }
  View buildTpl() {
    final Th t = th(); loadTpls();
    LinearLayout pg = new LinearLayout(this); pg.setOrientation(LinearLayout.VERTICAL); pg.setBackgroundColor(t.bg); pg.setClickable(true);
    LinearLayout hb = new LinearLayout(this); hb.setGravity(Gravity.CENTER_VERTICAL); hb.setBackgroundColor(t.bar); hb.setPadding(dp(4), dp(2), dp(16), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(t.text); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4));
    TextView ht = new FT(this); ht.setText("Presets"); ht.setTextSize(18); ht.setTextColor(t.text);
    hb.addView(back); hb.addView(ht); hb.setOnClickListener(v -> openTpl(false)); back.setOnClickListener(v -> openTpl(false));
    pg.addView(hb);
    ScrollView sv = new ScrollView(this); LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(16), dp(14), dp(16), dp(28));
    TextView intro = tplLine("Starting points, not finished recipes. Tap a photo to see it large. Apply sets the camera, then adjust on the main screen as you shoot. Edit keeps your own settings, photo and note on a preset.", 13, t.dim);
    intro.setPadding(dp(6), 0, dp(6), dp(12)); body.addView(intro);
    for (final Tpl p : tpls) {
      final boolean on = p.id != null && p.id.equals(tplLast);
      LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); GradientDrawable cg = rr(t.card, 14); if (on) cg.setStroke(dp(2), t.accent); card.setBackground(cg); card.setPadding(dp(12), dp(12), dp(12), dp(6));
      LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
      ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setBackground(rr(t.sel, 10)); iv.setClipToOutline(true);
      final String tk = p.photo != null ? "own:" + p.photo : p.img; Bitmap tb = tplThumb.get(tk); if (tb == null) { tb = tplPic(p, 4); if (tb != null) tplThumb.put(tk, tb); }
      iv.setImageBitmap(tb); iv.setOnClickListener(v -> tplBig(p)); iv.setContentDescription((p.photo != null ? "Your photo for " : "Example photo for ") + p.title + ". Tap to enlarge");
      top.addView(iv, new LinearLayout.LayoutParams(dp(104), dp(74)));
      LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPadding(dp(12), 0, 0, 0);
      TextView a = tplLine(p.title, 16, t.text); tx.addView(a);
      TextView l = tplLine(tplLens(p), 12, t.dim); l.setPadding(0, dp(2), 0, dp(3)); tx.addView(l);
      tx.addView(tplLine(p.summary(), 12, t.accent));
      if (p.edited) { TextView ys = tplLine("Your settings", 11, t.dim); ys.setPadding(0, dp(2), 0, 0); tx.addView(ys); }
      if (p.note != null) tx.addView(noteLine(p.note));
      top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1)); tx.setOnClickListener(v -> tplDetail(p));
      card.addView(top);
      LinearLayout br = new LinearLayout(this); br.setGravity(Gravity.CENTER_VERTICAL); br.setPadding(0, dp(6), 0, 0);
      TextView st = tplLine(on ? "Last applied" : "", 12, t.accent); st.setPadding(dp(2), 0, 0, 0); br.addView(st, new LinearLayout.LayoutParams(0, -2, 1));
      TextView ed = tplLine("Edit", 14, t.text); ed.setGravity(Gravity.CENTER); ed.setMinHeight(dp(40)); ed.setPadding(dp(12), dp(8), dp(12), dp(8)); ed.setOnClickListener(v -> tplMenu(p)); ed.setContentDescription("Edit " + p.title); br.addView(ed);
      TextView det = tplLine("How to shoot it", 14, t.text); det.setGravity(Gravity.CENTER); det.setMinHeight(dp(40)); det.setPadding(dp(12), dp(8), dp(12), dp(8)); det.setOnClickListener(v -> tplDetail(p)); br.addView(det);
      TextView ap = tplLine("Apply", 14, t.light ? 0xffffffff : t.bg); ap.setTypeface(Typeface.DEFAULT_BOLD); ap.setGravity(Gravity.CENTER); ap.setMinHeight(dp(38)); ap.setMinWidth(dp(76)); ap.setPadding(dp(18), dp(8), dp(18), dp(8)); ap.setBackground(rr(t.accent, 20));
      ap.setOnClickListener(v -> tplApply(p)); br.addView(ap);
      card.addView(br);
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2); cp.setMargins(0, 0, 0, dp(10)); body.addView(card, cp);
    }
    if (tpls.isEmpty()) body.addView(tplLine("The preset list could not be read - see the log.", 14, t.text));
    TextView oh = cap("Your own"); oh.setPadding(dp(6), dp(20), 0, dp(8)); body.addView(oh);
    final List<String[]> own = presets();
    for (int k = 0; k < own.size(); k++) body.addView(ownCard(own.get(k), k), ownLp());
    LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(rr(t.card, 14)); c.setPadding(dp(16), dp(2), dp(14), dp(2)); body.addView(c);
    valRow(c, "Save current settings", "Keeps the camera's mode, shutter, aperture, ISO, EV, metering, white balance, burst or single and the phone timer under a name. Then add your own photo to it", "Save", this::ownSave);
    sv.addView(body); pg.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1)); tplSv = sv;
    return pg;
  }
  // The example photo, large and centred. A tap anywhere (or Back) returns to the list.
  void tplBig(final Tpl p) {
    final android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
    FrameLayout f = new FrameLayout(this); f.setBackgroundColor(0xeb000000); f.setPadding(dp(10), dp(10), dp(10), dp(10));
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
    ImageView iv = new ImageView(this); iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setMaxHeight((int) (getResources().getDisplayMetrics().heightPixels * 0.68f)); final boolean mine = p.photo != null && ownFile(p.photo).exists(); iv.setImageBitmap(tplPic(p, 1));
    col.addView(iv, new LinearLayout.LayoutParams(-1, -2));
    TextView a = tplLine(p.title, 18, 0xffffffff); a.setGravity(Gravity.CENTER); a.setPadding(0, dp(14), 0, dp(2)); col.addView(a);
    TextView s = tplLine(p.summary(), 13, th().light ? 0xfff0b429 : th().accent); s.setGravity(Gravity.CENTER); col.addView(s);
    if (p.note != null) { TextView nt = tplLine("\u201c" + p.note + "\u201d", 13, 0xffd8dbe0); nt.setGravity(Gravity.CENTER); nt.setPadding(dp(12), dp(8), dp(12), 0); col.addView(nt); }
    if (mine) { TextView cr = tplLine("Your photo", 11, 0xffa8adb5); cr.setGravity(Gravity.CENTER); cr.setPadding(dp(12), dp(8), dp(12), 0); col.addView(cr); }
    else if (p.credit != null) { TextView cr = tplLine("Example photo: " + p.credit + " (Wikimedia Commons). Taken on another camera.", 11, 0xffa8adb5); cr.setGravity(Gravity.CENTER); cr.setPadding(dp(12), dp(8), dp(12), 0); col.addView(cr); }
    TextView bk = tplLine("Tap anywhere to go back", 12, 0xffa8adb5); bk.setGravity(Gravity.CENTER); bk.setPadding(0, dp(16), 0, 0); col.addView(bk);
    f.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    f.setOnClickListener(v -> d.dismiss()); iv.setOnClickListener(v -> d.dismiss());
    d.setContentView(f); d.setCanceledOnTouchOutside(true); d.show();
  }
  // ---------- your own presets on the Presets page: same card as the built-in ones, with a photo you pick from the phone ----------
  static final int OWN_REQ = 7711; String ownPickName; int ownPickIdx = -1;
  LinearLayout.LayoutParams ownLp() { LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2); cp.setMargins(0, 0, 0, dp(10)); return cp; }
  File ownFile(String id) { File d = new File(getFilesDir(), "preset_img"); d.mkdirs(); return new File(d, id + ".jpg"); }
  void ownDrop(String id) { if (id == null || id.isEmpty()) return; tplThumb.remove("own:" + id); if (ownFile(id).delete()) log("Preset photo removed: " + id); }
  Bitmap ownBitmap(String id, int sample) {
    if (id == null || id.isEmpty()) return null;
    try { File f = ownFile(id); if (!f.exists()) return null; BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = sample; return BitmapFactory.decodeFile(f.getPath(), o); }
    catch (Throwable e) { log("Preset photo " + id + " unreadable: " + e); return null; }
  }
  String ownSummary(String[] p) {
    StringBuilder sb = new StringBuilder(); final String[] pre = {"", "", "", "ISO ", "EV "};
    for (int i = 0; i < 5; i++) if (!p[i + 1].isEmpty()) { if (sb.length() > 0) sb.append(" \u00b7 "); sb.append(pre[i]).append(p[i + 1]); }
    if (!p[7].isEmpty() && !p[7].equalsIgnoreCase("Multi")) sb.append(sb.length() > 0 ? " \u00b7 " : "").append(p[7]);
    if (p[9].equals("burst")) sb.append(sb.length() > 0 ? " \u00b7 " : "").append("burst");
    if (!p[10].isEmpty() && !p[10].equals("0")) sb.append(sb.length() > 0 ? " \u00b7 " : "").append(p[10]).append(" s timer");
    return sb.length() == 0 ? "No values saved" : sb.toString();
  }
  View ownCard(final String[] p, final int idx) {
    final Th t = th(); final boolean has = !p[6].isEmpty() && ownFile(p[6]).exists();
    LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(rr(t.card, 14)); card.setPadding(dp(12), dp(12), dp(12), dp(6));
    LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
    if (has) {
      ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setBackground(rr(t.sel, 10)); iv.setClipToOutline(true);
      Bitmap tb = tplThumb.get("own:" + p[6]); if (tb == null) { tb = ownBitmap(p[6], 4); if (tb != null) tplThumb.put("own:" + p[6], tb); }
      iv.setImageBitmap(tb); iv.setOnClickListener(v -> ownBig(p)); iv.setContentDescription("Your photo for " + p[0] + ". Tap to enlarge");
      top.addView(iv, new LinearLayout.LayoutParams(dp(104), dp(74)));
    } else {
      TextView ph = tplLine("+ Add\nphoto", 13, t.dim); ph.setGravity(Gravity.CENTER); ph.setBackground(rr(t.sel, 10)); ph.setOnClickListener(v -> ownPick(p, idx)); ph.setContentDescription("Add a photo to " + p[0]);
      top.addView(ph, new LinearLayout.LayoutParams(dp(104), dp(74)));
    }
    LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPadding(dp(12), 0, 0, 0);
    tx.addView(tplLine(p[0], 16, t.text));
    TextView l = tplLine(ownLens(p).isEmpty() ? "Your preset" : ownLens(p), 12, t.dim); l.setPadding(0, dp(2), 0, dp(3)); tx.addView(l);
    tx.addView(tplLine(ownSummary(p), 12, t.accent));
    if (!p[11].isEmpty()) tx.addView(noteLine(p[11]));
    top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
    card.addView(top);
    LinearLayout br = new LinearLayout(this); br.setGravity(Gravity.CENTER_VERTICAL); br.setPadding(0, dp(6), 0, 0);
    br.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    TextView ed = tplLine("Edit", 14, t.text); ed.setGravity(Gravity.CENTER); ed.setMinHeight(dp(40)); ed.setPadding(dp(14), dp(8), dp(14), dp(8)); ed.setOnClickListener(v -> ownMenu(p, idx)); br.addView(ed);
    TextView ap = tplLine("Apply", 14, t.light ? 0xffffffff : t.bg); ap.setTypeface(Typeface.DEFAULT_BOLD); ap.setGravity(Gravity.CENTER); ap.setMinHeight(dp(38)); ap.setMinWidth(dp(76)); ap.setPadding(dp(18), dp(8), dp(18), dp(8)); ap.setBackground(rr(t.accent, 20));
    ap.setOnClickListener(v -> ownApply(p)); br.addView(ap);
    card.addView(br);
    return card;
  }
  void ownApply(final String[] p) {
    if (!linked()) { note(NC); return; }
    final Map<String,String> m = new HashMap<>(); for (int i = 0; i < 5; i++) if (!p[i + 1].isEmpty()) m.put(PKEYS[i], p[i + 1]);
    note("Applying " + p[0] + "\u2026");
    new Thread(() -> { applySet(m, "Preset " + p[0]); ownExtras(p); actName = p[0]; actId = null; actSnap = snapNow(); refreshUi(); }).start();
  }
  void ownSave() {
    if (show("DialModeValue").equals("--")) { note("Disconnected - nothing to save"); return; }
    final EditText et = field("Name");
    dlg("Save preset: " + show("DialModeValue") + " " + show("ShutterSpeedValue") + " " + show("ApertureValue") + " ISO " + show("ISOValue")).setView(et).setNegativeButton("Cancel", null).setPositiveButton("Save", (d2, w2) -> {
      final List<String[]> l = presets();
      String nm = et.getText().toString().replace("\t", " ").replace("\n", " ").trim(); if (nm.isEmpty()) nm = "Preset " + (l.size() + 1);
      String[] p = ownNow(nm, null);
      l.add(p); savePresets(l); log("Preset saved: " + String.join(" | ", p)); note("Preset saved: " + nm + ". Tap \"+ Add photo\" on it to attach your shot"); buildUi();
    }).show();
  }
  void ownMenu(final String[] p, final int idx) {
    final boolean has = !p[6].isEmpty() && ownFile(p[6]).exists();
    final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>();
    it.add("Update with current settings"); act.add(() -> ownUpdate(p, idx));
    it.add(has ? "Change photo" : "Add photo"); act.add(() -> ownPick(p, idx));
    if (has) { it.add("Remove photo"); act.add(() -> ownSetPhoto(idx, p[0], "")); }
    it.add("Lens\n" + (ownLens(p).isEmpty() ? "None recorded" : ownLens(p))); act.add(() -> ownLensPick(p, idx));
    it.add(p[11].isEmpty() ? "Add a note" : "Edit note"); act.add(() -> ownNote(p, idx));
    it.add("Delete preset"); act.add(() ->
      dlg("Delete \"" + p[0] + "\"?").setMessage(has ? "The preset and its photo are removed from this phone. The photo in your gallery is not touched." : "The preset is removed from this phone.").setNegativeButton("Cancel", null).setPositiveButton("Delete", (d2, w2) -> {
        List<String[]> l = presets(); int at = ownFind(l, idx, p[0]); if (at < 0) return;
        String old = l.get(at)[6]; l.remove(at); savePresets(l); ownDrop(old); log("Preset deleted: " + p[0]); buildUi();
      }).show());
    dlg(p[0]).setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).show();
  }
  // ---------- editing presets: overwrite the saved values with what the camera is set to now, keep the photo and name ----------
  String now(String k) { String v = show(k); return v.equals("--") || v.equalsIgnoreCase("NA") ? "" : v; }
  // An own-preset line from the camera's current settings. old = the preset being updated (its photo, note and ring aperture are kept).
  String[] ownNow(String name, String[] old) {
    String[] p = new String[14]; Arrays.fill(p, ""); p[0] = name;
    for (int i = 0; i < 5; i++) p[i + 1] = now(PKEYS[i]);
    if (old != null) { p[6] = old[6]; p[11] = old[11]; if (p[3].isEmpty()) p[3] = old[3]; }
    p[7] = now("MeteringValue"); p[8] = now("WBValue");
    String d = now("DriveValue"); p[9] = d.toLowerCase().contains("continuous") ? "burst" : d.equals("Single") ? "single" : "";
    p[10] = String.valueOf(timerSec);
    Lens ml = mounted(); p[12] = ml != null ? ml.id : old != null ? old[12] : ""; p[13] = old != null && p[12].equals(old[12]) ? old[13] : "";   // the lens the Lens button names
    return p;
  }
  void ownUpdate(final String[] p, final int idx) {
    if (!linked() || now("DialModeValue").isEmpty()) { note("Connect the camera first - there are no settings to read"); return; }
    final String[] n = ownNow(p[0], p);
    dlg("Update \"" + p[0] + "\"?").setMessage("Saved now:\n" + ownSummary(p) + "\n\nCamera now:\n" + ownSummary(n) + "\n\nLens: " + (ownLens(n).isEmpty() ? "none recorded" : ownLens(n)) + "\n\nThe name, photo and note stay.").setNegativeButton("Cancel", null).setPositiveButton("Update", (d, w) -> {
      List<String[]> l = presets(); int at = ownFind(l, idx, p[0]); if (at < 0) { note("That preset no longer exists"); return; }
      n[6] = l.get(at)[6]; n[11] = l.get(at)[11]; l.set(at, n); savePresets(l);
      log("Preset updated: " + String.join(" | ", n)); note("Updated " + p[0]); buildUi();
    }).show();
  }
  void ownNote(final String[] p, final int idx) {
    final EditText et = field("For example: dusk, 85 mm, from the bridge"); et.setText(p[11]); et.setSelection(p[11].length());
    dlg("Note for " + p[0]).setView(et).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
      List<String[]> l = presets(); int at = ownFind(l, idx, p[0]); if (at < 0) return;
      l.get(at)[11] = et.getText().toString().replace("\t", " ").replace("\n", " ").trim(); savePresets(l); log("Preset " + p[0] + ": note \"" + l.get(at)[11] + "\""); buildUi();
    }).show();
  }
  // The part of an own preset the five dial values do not cover: metering, white balance, burst or single, phone timer.
  void ownExtras(final String[] p) {
    synchronized (stepLock) { try {
      final String[] mk = {"MeteringValue","WBValue"}, ma = {"SetMetering","SetWB"}; int sent = 0;
      for (int i = 0; i < 2; i++) {
        String v = p[7 + i]; if (v.isEmpty() || v.equals(show(mk[i]))) continue;
        List<String> l; synchronized (cur) { l = opts.get(mk[i]); }
        if (l == null || !l.contains(v)) { log("Preset " + p[0] + ": camera does not list " + mk[i] + " " + v + ", skipped"); continue; }
        if (send(ma[i], mk[i], v)) sent++; else log("Preset " + p[0] + ": camera refused " + mk[i] + " " + v);
        Thread.sleep(200);
      }
      if (!p[9].isEmpty()) {
        final boolean burst = p[9].equals("burst"); List<String> dl; synchronized (cur) { dl = opts.get("DriveValue"); }
        String target = null; if (dl != null) for (String d : dl) if (burst ? d.toLowerCase().contains("continuous") : d.equals("Single")) target = d;
        String q = show("QualityValue");
        if (target == null) log("Preset " + p[0] + ": no drive entry for " + p[9] + " in " + dl);
        else if (burst && q.toUpperCase().contains("RAW")) { log("Preset " + p[0] + ": burst skipped, quality " + q); note("Burst not set: quality is " + q + " and the camera takes no burst with RAW"); }
        else if (!target.equals(show("DriveValue"))) { if (send("SetDrive", "DriveValue", target)) sent++; else log("Preset " + p[0] + ": camera refused drive " + target); }
      }
      if (!p[10].isEmpty()) try { timerSec = Integer.parseInt(p[10]); } catch (NumberFormatException e) { }
      log("Preset " + p[0] + " extras finished: " + sent + " sent, phone timer " + timerSec + " s"); refreshUi();
    } catch (Exception e) { log("Preset " + p[0] + " extras failed: " + e); note("Preset " + p[0] + ": no answer from the camera - see the log"); } }
  }
  TextView noteLine(String s) {
    TextView nt = tplLine("\u201c" + s + "\u201d", 12, th().dim); nt.setMaxLines(2); nt.setEllipsize(android.text.TextUtils.TruncateAt.END); nt.setPadding(0, dp(3), 0, 0); return nt;
  }

  // ---------- equipment: the owner's lenses and cameras, kept on the phone ----------
  List<Lens> lenses; List<String> cams; String lensOn; int camOn; boolean eqOpen;
  void openEq(boolean on) { eqOpen = on; buildUi(); }
  static Lens mk(String id, String name, int lo, int hi, double f, boolean af, boolean macro) { Lens l = new Lens(); l.id = id; l.name = name; l.lo = lo; l.hi = Math.max(lo, hi); l.f = f; l.af = af; l.macro = macro; return l; }
  void loadEq() {
    if (lenses != null) return;
    List<Lens> ls = new ArrayList<>(); List<String> cs = new ArrayList<>();
    String raw = getPreferences(MODE_PRIVATE).getString("equip", null);
    try {
      if (raw == null) {   // first start: the NX500 and its kit lens only; the owner adds the rest
        ls.add(mk("l1", "Samsung NX 16-50mm f/3.5-5.6 PZ", 16, 50, 3.5, true, false));
        cs.add("Samsung NX500"); lenses = ls; cams = cs; saveEq(); log("Equipment: first start, the kit lens and the NX500 entered"); return;
      }
      org.json.JSONObject j = new org.json.JSONObject(raw); org.json.JSONArray a = j.optJSONArray("lenses"), c = j.optJSONArray("cams");
      if (a != null) for (int i = 0; i < a.length(); i++) { org.json.JSONObject o = a.getJSONObject(i); ls.add(mk(o.getString("id"), o.getString("name"), o.optInt("lo"), o.optInt("hi"), o.optDouble("f", 0), o.optBoolean("af"), o.optBoolean("macro"))); }
      if (c != null) for (int i = 0; i < c.length(); i++) cs.add(c.getString(i));
      lensOn = jstr(j, "on"); camOn = j.optInt("cam", 0);
    } catch (Exception e) { log("Equipment: could not read the saved list: " + e); }
    lenses = ls; cams = cs;
  }
  void saveEq() {
    try {
      org.json.JSONObject j = new org.json.JSONObject(); org.json.JSONArray a = new org.json.JSONArray(), c = new org.json.JSONArray();
      for (Lens l : lenses) { org.json.JSONObject o = new org.json.JSONObject(); o.put("id", l.id); o.put("name", l.name); o.put("lo", l.lo); o.put("hi", l.hi); o.put("f", l.f); o.put("af", l.af); o.put("macro", l.macro); a.put(o); }
      for (String x : cams) c.put(x);
      j.put("lenses", a); j.put("cams", c); if (lensOn != null) j.put("on", lensOn); j.put("cam", camOn);
      getPreferences(MODE_PRIVATE).edit().putString("equip", j.toString()).apply();
    } catch (Exception e) { log("Equipment: could not save the list: " + e); note("Could not save the equipment list - see the log"); }
  }
  Lens lensBy(String id) { loadEq(); if (id != null && !id.isEmpty()) for (Lens l : lenses) if (l.id.equals(id)) return l; return null; }
  Lens mounted() { return lensBy(lensOn); }   // the lens the Lens button names; null = not set
  // The lens a built-in preset goes with: the owner's pick, else the closest match in the list, else none.
  Lens tplLensOf(Tpl p) { Lens l = lensBy(p.lensId); return l != null ? l : Lens.suggest(lenses, p); }
  String tplLens(Tpl p) {
    loadEq(); Lens l = lensBy(p.lensId);
    if (l != null) return l.name + (p.lensAt == null || p.lensAt.isEmpty() ? "" : " " + p.lensAt) + " \u00b7 your pick";
    l = Lens.suggest(lenses, p); if (l == null) return p.need != null ? p.need : String.valueOf(p.lens);
    String at = Lens.at(l, p); return l.name + (at.isEmpty() ? "" : " " + at) + (Lens.score(l, p) > 0.6 ? " \u00b7 closest in your list" : "");
  }
  String[] tplLensLines(Tpl p) { loadEq(); return p.need == null ? new String[]{tplLens(p)} : lenses.isEmpty() ? new String[]{p.need, "Your equipment list is empty. Add lenses under Settings, Equipment"} : new String[]{"Needs: " + p.need, "From your list: " + tplLens(p)}; }
  String ownLens(String[] p) { Lens l = lensBy(p[12]); return l == null ? "" : l.name + (p[13].isEmpty() ? "" : " " + p[13]); }
  void lensMount(String id) {
    lensOn = id; saveEq(); Lens l = mounted();
    log("Lens button: " + (l == null ? "not set" : l.name + " (" + l.sub() + ")"));
    if (l != null && !l.af) note(l.name + ": aperture is set on the lens ring");
    if (eqOpen) buildUi(); else applyUi();
  }
  void pickLens() {
    loadEq(); final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>(); final Lens on = mounted();
    for (final Lens l : lenses) { it.add(l.name + (on == l ? "  \u00b7  on the camera" : "") + "\n" + l.sub()); act.add(() -> lensMount(l.id)); }
    it.add("Not set"); act.add(() -> lensMount(null));
    if (!eqOpen) { it.add("Equipment list  \u203a\nAdd, change or remove lenses and cameras"); act.add(() -> openEq(true)); }
    dlg("Lens on the camera: Tap the one that is mounted").setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).setNegativeButton("Close", null).show();
  }
  // Zoom lenses get one more question: where to set the zoom. Fixed lenses go straight through.
  void lensAtAsk(final Lens l, String def, final java.util.function.Consumer<String> done) {
    if (!l.zoom()) { done.accept(""); return; }
    final EditText et = field("For example 200, or 200-250"); et.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
    String d0 = def == null ? "" : def.replaceAll("[^0-9-]", ""); et.setText(d0); et.setSelection(d0.length());
    dlg(l.name + ": Zoom setting in mm. Leave empty for none").setView(et).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
      String x = et.getText().toString().replaceAll("[^0-9-]", ""); done.accept(x.isEmpty() ? "" : "at " + x + " mm");
    }).show();
  }
  void tplLensPick(final Tpl p) {
    loadEq(); final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>(); final Lens sg = Lens.suggest(lenses, p);
    if (sg != null) { String at = Lens.at(sg, p); it.add("Let the app suggest\n" + sg.name + (at.isEmpty() ? "" : " " + at)); act.add(() -> { p.lensId = null; p.lensAt = null; tplStore(p); log("Preset " + p.id + " " + p.title + ": lens back to the app's suggestion, " + tplLens(p)); buildUi(); }); }
    for (final Lens l : lenses) { it.add(l.name + "\n" + l.sub()); act.add(() -> lensAtAsk(l, Lens.at(l, p), at -> { p.lensId = l.id; p.lensAt = at.isEmpty() ? null : at; tplStore(p); log("Preset " + p.id + " " + p.title + ": lens set to " + tplLens(p)); buildUi(); })); }
    it.add("Equipment list  \u203a\nAdd, change or remove lenses"); act.add(() -> openEq(true));
    dlg("Lens for " + p.title + (p.need == null ? "" : ": Needs " + Character.toLowerCase(p.need.charAt(0)) + p.need.substring(1))).setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).setNegativeButton("Cancel", null).show();
  }
  void ownLensSet(int idx, String name, String id, String at) {
    List<String[]> l = presets(); int k = ownFind(l, idx, name); if (k < 0) { note("That preset no longer exists"); return; }
    l.get(k)[12] = id; l.get(k)[13] = at; savePresets(l); log("Preset " + name + ": lens " + (id.isEmpty() ? "removed" : ownLens(l.get(k)))); buildUi();
  }
  void ownLensPick(final String[] p, final int idx) {
    loadEq(); final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>();
    for (final Lens l : lenses) { it.add(l.name + "\n" + l.sub()); act.add(() -> lensAtAsk(l, p[12].equals(l.id) ? p[13] : "", at -> ownLensSet(idx, p[0], l.id, at))); }
    it.add("None"); act.add(() -> ownLensSet(idx, p[0], "", ""));
    it.add("Equipment list  \u203a\nAdd, change or remove lenses"); act.add(() -> openEq(true));
    dlg("Lens for " + p[0]).setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).setNegativeButton("Cancel", null).show();
  }
  static double dnum(String s) { try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return 0; } }
  void lensEdit(final Lens old) {
    final Th t = th(); LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    final EditText nm = field("For example: Samsung NX 30mm f/2"), lo = field("From"), hi = field("To (zoom only)"), fs = field("For example 2.8");
    nm.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    lo.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); hi.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); fs.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
    final int[] st = {old == null || old.af ? 0 : 1, old != null && old.macro ? 1 : 0};
    if (old != null) { nm.setText(old.name); lo.setText(String.valueOf(old.lo)); if (old.zoom()) hi.setText(String.valueOf(old.hi)); fs.setText(Tpl.num(old.f)); }
    TextView c1 = cap("Name"); c1.setPadding(0, dp(2), 0, dp(6)); col.addView(c1); col.addView(nm);
    TextView c2 = cap("Focal length, mm"); c2.setPadding(0, dp(14), 0, dp(6)); col.addView(c2);
    LinearLayout fr = new LinearLayout(this); fr.addView(lo, new LinearLayout.LayoutParams(0, -2, 1)); LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1); hp.leftMargin = dp(10); fr.addView(hi, hp); col.addView(fr);
    TextView c3 = cap("Widest f-stop"); c3.setPadding(0, dp(14), 0, dp(6)); col.addView(c3); col.addView(fs);
    TextView c4 = cap("Focus and aperture"); c4.setPadding(0, dp(14), 0, dp(8)); col.addView(c4);
    chips(col, new String[]{"Autofocus", "Manual, aperture ring"}, st[0], i -> st[0] = i);
    TextView c5 = cap("Close-up (macro) lens"); c5.setPadding(0, dp(4), 0, dp(8)); col.addView(c5);
    chips(col, new String[]{"No", "Yes"}, st[1], i -> st[1] = i);
    ScrollView sv = new ScrollView(this); sv.addView(col);
    Sheet sh = dlg(old == null ? "Add a lens" : "Edit lens").setView(sv).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
      String n = nm.getText().toString().replace("\n", " ").trim(); int a = (int) dnum(lo.getText().toString()), b = (int) dnum(hi.getText().toString()); double f = dnum(fs.getText().toString());
      if (n.isEmpty() || a <= 0 || f <= 0) { note("Not saved: a lens needs a name, a focal length and its widest f-stop"); return; }
      Lens l = old != null ? old : mk("l" + System.currentTimeMillis(), n, a, b, f, true, false);
      l.name = n; l.lo = a; l.hi = Math.max(a, b); l.f = f; l.af = st[0] == 0; l.macro = st[1] == 1;
      if (old == null) lenses.add(l); saveEq(); log("Equipment: lens " + (old == null ? "added" : "changed") + ": " + l.name + " (" + l.sub() + ")"); buildUi();
    });
    if (old != null) sh.setNeutralButton("Remove", (d, w) -> {
      lenses.remove(old); if (old.id.equals(lensOn)) lensOn = null; saveEq(); log("Equipment: lens removed: " + old.name); note(old.name + " removed. Presets that named it go back to the app's suggestion"); buildUi();
    });
    sh.show();
  }
  void camEdit(final int i) {
    final EditText nm = field("For example: Samsung NX1"); nm.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    if (i >= 0) { nm.setText(cams.get(i)); nm.setSelection(cams.get(i).length()); }
    Sheet sh = dlg(i < 0 ? "Add a camera" : "Camera: Save also marks it as the one in use").setView(nm).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
      String n = nm.getText().toString().replace("\n", " ").trim(); if (n.isEmpty()) { note("Not saved: the camera needs a name"); return; }
      if (i < 0) { cams.add(n); if (cams.size() == 1) camOn = 0; } else { cams.set(i, n); camOn = i; }
      saveEq(); log("Equipment: camera " + (i < 0 ? "added: " : "in use: ") + n); buildUi();
    });
    if (i >= 0) sh.setNeutralButton("Remove", (d, w) -> { String n = cams.remove(i); if (camOn > i || camOn >= cams.size()) camOn = Math.max(0, camOn - 1); saveEq(); log("Equipment: camera removed: " + n); buildUi(); });
    sh.show();
  }
  View buildEq() {
    final Th t = th(); loadEq();
    LinearLayout pg = new LinearLayout(this); pg.setOrientation(LinearLayout.VERTICAL); pg.setBackgroundColor(t.bg); pg.setClickable(true);
    LinearLayout hb = new LinearLayout(this); hb.setGravity(Gravity.CENTER_VERTICAL); hb.setBackgroundColor(t.bar); hb.setPadding(dp(4), dp(2), dp(16), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(t.text); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4));
    TextView ht = new FT(this); ht.setText("Equipment"); ht.setTextSize(18); ht.setTextColor(t.text);
    hb.addView(back); hb.addView(ht); hb.setOnClickListener(v -> openEq(false)); back.setOnClickListener(v -> openEq(false));
    pg.addView(hb);
    ScrollView sv = new ScrollView(this); LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(16), 0, dp(16), dp(28));
    LinearLayout c = sect(body, "On the camera now"); final Lens on = mounted();
    valRow(c, "Lens", on == null ? "Not set. Tap to say which lens is mounted. Presets you save keep it, and Apply and Ladder word the aperture step to suit it" : on.name + "\n" + on.sub(), on == null ? "Pick" : "Change", this::pickLens);
    c = sect(body, "Lenses");
    for (final Lens l : lenses) valRow(c, l.name, l.sub(), "Edit", () -> lensEdit(l));
    valRow(c, "Add a lens", lenses.isEmpty() ? "Presets then suggest the closest one for each technique" : null, "Add", () -> lensEdit(null));
    c = sect(body, "Cameras");
    for (int i = 0; i < cams.size(); i++) { final int k = i; valRow(c, cams.get(i), i == camOn ? "In use" : null, "Edit", () -> camEdit(k)); }
    valRow(c, "Add a camera", null, "Add", () -> camEdit(-1));
    TextView ft = tplLine("Cameras are a label only. This app has been run with the NX500 alone; whether other NX models answer the same commands is not known. The lists stay on this phone.", 12, t.dim);
    ft.setPadding(dp(6), dp(14), dp(6), 0); body.addView(ft);
    sv.addView(body); pg.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    return pg;
  }
  // Built-in presets keep their changes (settings, own photo, note) in one saved JSON object keyed by preset id; the researched original stays in p.orig.
  org.json.JSONObject tplOvAll() { try { return new org.json.JSONObject(getPreferences(MODE_PRIVATE).getString("tplOv", "{}")); } catch (Exception e) { return new org.json.JSONObject(); } }
  void tplOver(Tpl p) {
    org.json.JSONObject j = tplOvAll().optJSONObject(p.id); if (j == null) return;
    if (j.optBoolean("set")) {
      p.mode = j.optString("mode", p.mode); p.ss = jstr(j, "ss"); p.av = jstr(j, "av"); p.iso = jstr(j, "iso"); p.isoAlt = jstr(j, "isoAlt"); p.ev = jstr(j, "ev");
      p.meter = jstr(j, "meter"); p.wb = jstr(j, "wb"); p.drive = jstr(j, "drive"); p.timer = j.optInt("timer", 0); p.edited = true;
    }
    p.photo = jstr(j, "photo"); p.note = jstr(j, "note"); p.lensId = jstr(j, "lens"); p.lensAt = jstr(j, "at");
  }
  void tplStore(Tpl p) {
    try {
      org.json.JSONObject all = tplOvAll(), j = new org.json.JSONObject();
      if (p.edited) { j.put("set", true); j.put("mode", p.mode); j.put("ss", p.ss); j.put("av", p.av); j.put("iso", p.iso); j.put("isoAlt", p.isoAlt); j.put("ev", p.ev); j.put("meter", p.meter); j.put("wb", p.wb); j.put("drive", p.drive); j.put("timer", p.timer); }
      if (p.photo != null) j.put("photo", p.photo);
      if (p.note != null) j.put("note", p.note);
      if (p.lensId != null) { j.put("lens", p.lensId); if (p.lensAt != null) j.put("at", p.lensAt); }
      if (j.length() == 0) all.remove(p.id); else all.put(p.id, j);
      getPreferences(MODE_PRIVATE).edit().putString("tplOv", all.toString()).apply();
    } catch (Exception e) { log("Presets: could not keep the change to " + p.id + ": " + e); note("Could not save that change - see the log"); }
  }
  Tpl tplById(String id) { loadTpls(); for (Tpl p : tpls) if (p.id != null && p.id.equals(id)) return p; return null; }
  Bitmap tplPic(Tpl p, int sample) { if (p.photo != null) { Bitmap b = ownBitmap(p.photo, sample); if (b != null) return b; } return tplBitmap(p, sample); }
  // What the camera is set to right now, in preset form. Values the camera picks itself in this mode are left out.
  Tpl nowTpl(Tpl old) {
    Map<String,List<String>> o; synchronized (cur) { o = new HashMap<>(opts); }
    String m = now("DialModeValue"); if (m.isEmpty()) return null;
    Tpl n = new Tpl(); n.mode = m;
    if (!lockedIn(m, o, "ShutterSpeedValue")) n.ss = Tpl.cleanSs(now("ShutterSpeedValue"));
    if (!lockedIn(m, o, "ApertureValue")) n.av = Tpl.cleanAv(now("ApertureValue"));
    else if (old != null && listFor("ApertureValue", o).isEmpty() && (m.equals("M") || m.equals("A"))) n.av = old.av;   // lens with an aperture ring: keep the f-stop the preset names
    if (!lockedIn(m, o, "ISOValue")) { n.iso = Tpl.cleanIso(now("ISOValue")); if ("Auto".equals(n.iso) && old != null) n.isoAlt = old.isoAlt; }
    if (!m.equals("M") && !lockedIn(m, o, "EVValue")) n.ev = Tpl.cleanEv(now("EVValue"));
    String v = now("MeteringValue"); if (!v.isEmpty()) n.meter = v;
    v = now("WBValue"); if (!v.isEmpty()) n.wb = v;
    v = now("DriveValue"); n.drive = v.toLowerCase().contains("continuous") ? "burst" : v.equals("Single") ? "single" : null;
    n.timer = timerSec;
    return n;
  }
  void tplMenu(final Tpl p) {
    final boolean has = p.photo != null && ownFile(p.photo).exists();
    final List<String> it = new ArrayList<>(); final List<Runnable> act = new ArrayList<>();
    it.add("Update with current settings"); act.add(() -> tplUpdate(p));
    it.add(has ? "Change my photo" : "Use my photo"); act.add(() -> ownPick(new String[]{p.id}, -2));
    if (has) { it.add("Back to the example photo"); act.add(() -> tplSetPhoto(p.id, "")); }
    it.add("Lens\n" + tplLens(p)); act.add(() -> tplLensPick(p));
    it.add(p.note == null ? "Add a note" : "Edit note"); act.add(() -> tplNote(p));
    if (p.edited || p.photo != null || p.note != null || p.lensId != null) { it.add("Restore original"); act.add(() -> tplRestore(p)); }
    dlg(p.title).setItems(it.toArray(new String[0]), (d, w) -> act.get(w).run()).show();
  }
  void tplUpdate(final Tpl p) {
    final Tpl n = linked() ? nowTpl(p) : null;
    if (n == null) { note("Connect the camera first - there are no settings to read"); return; }
    dlg("Update " + p.title + "?").setMessage("Saved now:\n" + p.summary() + "\n\nCamera now:\n" + n.summary() + "\n\nThe photo, name and how-to text stay. \"Restore original\" brings the researched settings back.").setNegativeButton("Cancel", null).setPositiveButton("Update", (d, w) -> {
      p.set(n); p.edited = true; tplStore(p);
      log("Preset " + p.id + " " + p.title + " updated to: " + p.summary() + " (WB " + p.wb + ", was " + p.orig.summary() + ")"); note("Updated " + p.title); buildUi();
    }).show();
  }
  void tplNote(final Tpl p) {
    final EditText et = field("For example: dusk, 85 mm, from the bridge"); if (p.note != null) { et.setText(p.note); et.setSelection(p.note.length()); }
    dlg("Note for " + p.title).setView(et).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
      String x = et.getText().toString().replace("\n", " ").trim(); p.note = x.isEmpty() ? null : x; tplStore(p); log("Preset " + p.id + ": note \"" + x + "\""); buildUi();
    }).show();
  }
  void tplSetPhoto(String tid, String id) {
    Tpl p = tplById(tid);
    if (p == null) { ownDrop(id); log("Preset photo: no built-in preset " + tid); return; }
    String old = p.photo; p.photo = id.isEmpty() ? null : id; tplStore(p); if (old != null && !old.equals(id)) ownDrop(old);
    log("Preset " + p.id + " " + p.title + ": " + (p.photo == null ? "back to the example photo" : "own photo " + id)); if (p.photo != null) note("Your photo is now on " + p.title); buildUi();
  }
  void tplRestore(final Tpl p) {
    dlg("Restore " + p.title + "?").setMessage("Brings back the researched settings and the example photo:\n" + p.orig.summary() + "\n\nYour settings, your photo, your note and your lens pick on this preset are removed. The photo in your gallery is not touched.").setNegativeButton("Cancel", null).setPositiveButton("Restore", (d, w) -> {
      String old = p.photo; p.set(p.orig); p.edited = false; p.photo = null; p.note = null; p.lensId = null; p.lensAt = null; tplStore(p); ownDrop(old);
      log("Preset " + p.id + " " + p.title + " restored to: " + p.summary()); note("Restored " + p.title); buildUi();
    }).show();
  }
  int ownFind(List<String[]> l, int idx, String name) {
    if (idx >= 0 && idx < l.size() && l.get(idx)[0].equals(name)) return idx;
    for (int i = 0; i < l.size(); i++) if (l.get(i)[0].equals(name)) return i;
    return -1;
  }
  // Points the preset at a new photo id ("" = none) and deletes the copy it had before.
  void ownSetPhoto(int idx, String name, String id) {
    List<String[]> l = presets(); int at = ownFind(l, idx, name);
    if (at < 0) { ownDrop(id); log("Preset photo: preset " + name + " no longer exists"); return; }
    String old = l.get(at)[6]; l.get(at)[6] = id; savePresets(l); if (!old.equals(id)) ownDrop(old);
    log("Preset " + name + ": photo " + (id.isEmpty() ? "removed" : id)); buildUi();
  }
  void ownPick(final String[] p, final int idx) {
    ownPickName = p[0]; ownPickIdx = idx;
    getPreferences(MODE_PRIVATE).edit().putString("ownPickName", p[0]).putInt("ownPickIdx", idx).apply();
    try {
      Intent i = new Intent(Intent.ACTION_GET_CONTENT); i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
      Tpl bt = idx == -2 ? tplById(p[0]) : null; startActivityForResult(Intent.createChooser(i, "Photo for " + (bt != null ? bt.title : p[0])), OWN_REQ);
    } catch (Exception e) { log("Preset photo: no picker on this phone: " + e); note("This phone has no photo picker to open"); }
  }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req != OWN_REQ) return;
    if (res != RESULT_OK || data == null || data.getData() == null) { log("Preset photo: nothing picked"); return; }
    final Uri u = data.getData(); SharedPreferences sp = getPreferences(MODE_PRIVATE);
    final String name = ownPickName != null ? ownPickName : sp.getString("ownPickName", null); final int idx = ownPickName != null ? ownPickIdx : sp.getInt("ownPickIdx", -1);
    if (name == null) { log("Preset photo: picked, but no preset was waiting for it"); return; }
    note("Adding the photo\u2026");
    new Thread(() -> {
      try {
        // a copy no longer than 1600 px on its long side is kept inside the app, so the preset keeps its photo even if the original is deleted
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        InputStream in = getContentResolver().openInputStream(u); BitmapFactory.decodeStream(in, null, o); in.close();
        if (o.outWidth <= 0) throw new IOException("not a picture the phone can read");
        int s = 1; while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 1600) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options(); o2.inSampleSize = s;
        in = getContentResolver().openInputStream(u); Bitmap b = BitmapFactory.decodeStream(in, null, o2); in.close();
        if (b == null) throw new IOException("could not decode the picture");
        int deg = 0;
        try { in = getContentResolver().openInputStream(u); int or = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1); in.close(); deg = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0; } catch (Throwable e) { log("Preset photo: no orientation read: " + e); }
        float k = Math.min(1f, 1600f / Math.max(b.getWidth(), b.getHeight()));
        if (deg != 0 || k < 1f) { android.graphics.Matrix mx = new android.graphics.Matrix(); mx.postScale(k, k); mx.postRotate(deg); b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), mx, true); }
        final String id = Long.toString(System.currentTimeMillis(), 36); File f = ownFile(id);
        FileOutputStream fo = new FileOutputStream(f); b.compress(Bitmap.CompressFormat.JPEG, 88, fo); fo.close();
        log("Preset photo for " + name + ": " + o.outWidth + "x" + o.outHeight + " turned " + deg + " -> " + b.getWidth() + "x" + b.getHeight() + ", " + f.length() + " bytes, id " + id);
        ui.post(() -> { if (idx == -2) tplSetPhoto(name, id); else { ownSetPhoto(idx, name, id); note("Photo added to " + name); } });
      } catch (Throwable e) { log("Preset photo failed: " + e); note("Could not read that photo - see the log"); }
    }).start();
  }
  // Your own photo, large and centred, like the built-in examples. A tap anywhere (or Back) returns to the list.
  void ownBig(final String[] p) {
    final android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
    FrameLayout f = new FrameLayout(this); f.setBackgroundColor(0xeb000000); f.setPadding(dp(10), dp(10), dp(10), dp(10));
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
    ImageView iv = new ImageView(this); iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setMaxHeight((int) (getResources().getDisplayMetrics().heightPixels * 0.68f)); iv.setImageBitmap(ownBitmap(p[6], 1));
    col.addView(iv, new LinearLayout.LayoutParams(-1, -2));
    TextView a = tplLine(p[0], 18, 0xffffffff); a.setGravity(Gravity.CENTER); a.setPadding(0, dp(14), 0, dp(2)); col.addView(a);
    TextView s = tplLine(ownSummary(p), 13, th().light ? 0xfff0b429 : th().accent); s.setGravity(Gravity.CENTER); col.addView(s);
    if (!p[11].isEmpty()) { TextView nt = tplLine("\u201c" + p[11] + "\u201d", 13, 0xffd8dbe0); nt.setGravity(Gravity.CENTER); nt.setPadding(dp(12), dp(8), dp(12), 0); col.addView(nt); }
    TextView cr = tplLine("Your photo", 11, 0xffa8adb5); cr.setGravity(Gravity.CENTER); cr.setPadding(dp(12), dp(8), dp(12), 0); col.addView(cr);
    TextView bk = tplLine("Tap anywhere to go back", 12, 0xffa8adb5); bk.setGravity(Gravity.CENTER); bk.setPadding(0, dp(16), 0, 0); col.addView(bk);
    f.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    f.setOnClickListener(v -> d.dismiss()); iv.setOnClickListener(v -> d.dismiss());
    d.setContentView(f); d.setCanceledOnTouchOutside(true); d.show();
  }
  void tplBlock(LinearLayout col, String head, String[] lines, boolean numbered) {
    if (lines == null || lines.length == 0) return;
    TextView h = cap(head); h.setPadding(0, dp(12), 0, dp(4)); col.addView(h);
    for (int i = 0; i < lines.length; i++) { TextView v = tplLine((numbered ? (i + 1) + ". " : "\u2022 ") + lines[i], 14, th().text); v.setLineSpacing(dp(2), 1f); v.setPadding(0, dp(2), 0, dp(2)); col.addView(v); }
  }
  void tplDetail(final Tpl p) {
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    tplBlock(col, "Lens", tplLensLines(p), false);
    tplBlock(col, p.edited ? "Apply sets (your settings)" : "Apply sets", new String[]{p.summary()}, false);
    if (p.edited) tplBlock(col, "Researched starting point", new String[]{p.orig.summary() + ". The steps below were written for these."}, false);
    if (p.note != null) tplBlock(col, "Your note", new String[]{p.note}, false);
    tplBlock(col, "Set by hand", p.hand, false);
    tplBlock(col, "How to shoot it", p.how, true);
    tplBlock(col, "Adjust", p.adjust, false);
    ScrollView sv = new ScrollView(this); sv.addView(col);
    dlg(p.title).setView(sv).setNegativeButton("Close", null).setPositiveButton("Apply", (d, w) -> tplApply(p)).show();
  }
  // Sends the preset: mode first, then each value the mode lets you change, matched to the camera's own list.
  void tplApply(final Tpl p) {
    if (!linked()) { note(NC); return; }
    if (busy || tapBusy) { note("The camera is busy - try again in a moment"); return; }
    note("Applying " + p.title + "\u2026");
    new Thread(() -> {
      final List<String> sent = new ArrayList<>(), not = new ArrayList<>();
      synchronized (stepLock) { try {
        log("--- Preset " + p.id + " " + p.title + ": " + p.summary() + " ---");
        if (!p.mode.equals(show("DialModeValue"))) {
          List<String> ml; synchronized (cur) { ml = opts.get("DialModeValue"); }
          if (ml == null || !ml.contains(p.mode)) { log("Preset: camera does not list mode " + p.mode + ", nothing sent"); note("The camera does not offer mode " + p.mode + " - nothing sent"); return; }
          if (!sendMode(p.mode)) { log("Preset: camera refused mode " + p.mode); note("Camera refused mode " + p.mode + " - nothing else sent"); return; }
          Thread.sleep(300);
        }
        { String mNow = show("DialModeValue"); sent.add("Mode " + mNow); if (!p.mode.equals(mNow)) { not.add("Mode " + p.mode + ": the camera reports " + mNow + "."); log("Preset: asked for mode " + p.mode + ", camera reports " + mNow); } }
        final String[] ks = {"ISOValue","ApertureValue","ShutterSpeedValue","EVValue"}, ws = {p.iso, p.av, p.ss, p.ev}, nm = {"ISO","Aperture","Shutter","EV"}; final int[] kd = {Tpl.ISO, Tpl.AV, Tpl.SS, Tpl.EV};
        for (int i = 0; i < 4; i++) {
          if (ws[i] == null) continue;
          Map<String,List<String>> o; String m; synchronized (cur) { o = new HashMap<>(opts); m = cur.get("DialModeValue"); }
          if ("M".equals(m) && i == 3) continue;
          List<String> l = listFor(ks[i], o);
          final Lens ml = mounted();
          if (i == 1 && ml != null && !ml.af && !l.isEmpty()) { log("Preset: Lens button says " + ml.name + " (aperture ring) but the camera lists apertures - sending the aperture anyway"); note("The camera lists apertures, so the lens on it may not be the " + ml.name + ". Check the Lens button."); }
          if (l.isEmpty()) { not.add(i == 1 ? (ml != null && !ml.af ? "Aperture: set " + ("wide".equals(ws[i]) ? "f/" + Tpl.num(ml.f) + " (its widest)" : "f/" + ws[i]) + " on the aperture ring of the " + ml.name + ". The camera cannot set it on this lens." : Tpl.nice(ws[i], kd[i]) + ": the camera lists no aperture for this lens. Set it on the lens ring.") : Tpl.nice(ws[i], kd[i]) + ": the camera lists no " + nm[i] + " values right now."); log("Preset: no " + ks[i] + " list, " + ws[i] + " not sent"); continue; }
          if (lockedIn(m, o, ks[i])) { not.add(Tpl.nice(ws[i], kd[i]) + ": not sent. The camera reports mode " + m + ", where it sets the " + nm[i].toLowerCase() + " itself."); log("Preset: " + ks[i] + " is set by the camera in mode " + m + ", " + ws[i] + " not sent"); continue; }
          String v = Tpl.pick(l, ws[i], kd[i], p.isoAlt);
          if (v == null) { not.add(Tpl.nice(ws[i], kd[i]) + ": nothing like it in the camera's list."); log("Preset: no match for " + ks[i] + " " + ws[i] + " in " + l); continue; }
          log("Preset: " + ks[i] + " wanted " + ws[i] + ", camera's nearest is " + v);
          if (v.equals(show(ks[i])) || send(EXPACT[Arrays.asList(EXP).indexOf(ks[i])], ks[i], v)) sent.add(nm[i] + " " + v); else not.add(nm[i] + " " + v + ": the camera refused it.");
          Thread.sleep(200);
        }
        final String[] mk = {"MeteringValue","WBValue"}, mw = {p.meter, p.wb}, ma = {"SetMetering","SetWB"}, mn = {"Metering","White balance"};
        for (int i = 0; i < 2; i++) {
          if (mw[i] == null) continue;
          Map<String,List<String>> o; synchronized (cur) { o = new HashMap<>(opts); }
          String v = Tpl.word(listFor(mk[i], o), mw[i]);
          if (v == null) { not.add(mn[i] + " " + mw[i] + ": not in the camera's list right now."); log("Preset: no " + mk[i] + " entry like " + mw[i]); continue; }
          if (v.equals(show(mk[i])) || send(ma[i], mk[i], v)) sent.add(mn[i] + " " + v); else not.add(mn[i] + " " + v + ": the camera refused it.");
          Thread.sleep(200);
        }
        if (p.drive != null) {
          final boolean burst = p.drive.equals("burst"); List<String> dl; synchronized (cur) { dl = opts.get("DriveValue"); }
          String target = null; if (dl != null) for (String d : dl) if (burst ? d.toLowerCase().contains("continuous") : d.equals("Single")) target = d;
          String q = show("QualityValue");
          if (target == null) { not.add((burst ? "Burst" : "Single drive") + ": the camera does not list it."); log("Preset: no drive entry for " + p.drive + " in " + dl); }
          else if (burst && q.toUpperCase().contains("RAW")) { not.add("Burst: quality is " + q + " and the camera takes no burst with RAW. Pick a JPEG-only quality, then turn Burst on under Extras."); log("Preset: burst skipped, quality " + q); }
          else if (target.equals(show("DriveValue")) || send("SetDrive", "DriveValue", target)) sent.add(burst ? "Burst on (hold the shutter)" : "Drive " + target);
          else not.add("Drive " + target + ": the camera refused it.");
        }
        timerSec = p.timer;
        tplLast = p.id; getPreferences(MODE_PRIVATE).edit().putString("tplLast", p.id).apply();
        actName = p.title; actId = p.id; actSnap = snapNow();
        { int pg = tplGuide(p); if (opt[6] && pg > 0) { gIdx = pg; gVar = pg == 9 && ("09".equals(p.id) || "15".equals(p.id)) ? 2 : 0; guideSave(); log("Preset: guide set to " + GUIDES[pg] + " (phone-side)"); } }
        log("Preset " + p.title + " finished. Sent: " + sent + ". Not sent: " + not + ". Phone timer " + timerSec + " s");
        ui.post(() -> tplResult(p, sent, not));
      } catch (Exception e) { log("Preset " + p.title + " failed: " + e); note("No answer from the camera - see the log"); } }
    }).start();
  }
  void tplResult(final Tpl p, List<String> sent, List<String> not) {
    LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    tplBlock(col, "Camera now set to", new String[]{String.join(" \u00b7 ", sent)}, false);
    final int pg = tplGuide(p); final String tl = p.timer > 0 ? "Timer " + p.timer + " s, to keep your hand off the tripod" : "Timer off";
    tplBlock(col, "On the phone", opt[6] && pg > 0 ? new String[]{tl, "Guide: " + GUIDES[pg] + ". Tap Guide on the main screen for another"} : new String[]{tl}, false);
    { Lens ml = mounted(), pl = tplLensOf(p); if (ml != null && pl != null && !ml.id.equals(pl.id)) tplBlock(col, "Lens", new String[]{"This preset: " + tplLens(p), "Lens button says: " + ml.name}, false); }
    tplBlock(col, "Not set", not.toArray(new String[0]), false);
    tplBlock(col, "Set by hand", p.hand, false);
    tplBlock(col, "Adjust", p.adjust, false);
    ScrollView sv = new ScrollView(this); sv.addView(col);
    if (tplOpen) buildUi(); else applyUi();
    dlg(p.title + ": Applied").setView(sv).setNegativeButton(tplOpen ? "More presets" : "Close", null).setPositiveButton("Shoot", (d, w) -> { tplOpen = false; settingsOpen = false; tplSv = null; setSv = null; buildUi(); }).show();
  }

  void showLog() {
    String s; synchronized (logBuf) { s = logBuf.length() > 40000 ? logBuf.substring(logBuf.length() - 40000) : logBuf.toString(); }
    TextView t = new FT(this); t.setTypeface(Typeface.MONOSPACE); raw(t, 10); t.setTextIsSelectable(true); t.setTextColor(th().text); t.setPadding(0, 0, 0, dp(4)); t.setText(s);
    final ScrollView v = new ScrollView(this); v.addView(t);
    dlg("Log (this session)").setView(v).setPositiveButton("Close", null).show();
    v.post(() -> v.fullScroll(View.FOCUS_DOWN));
  }

  // Post-shot preview is paused: the NX500 gives port 0 and does not serve the photo, so this only logs.
  void preview(String shotReply) {
    try {
      Matcher m = Pattern.compile("(?i)<AFSHOTRESULT>([^<]*)<").matcher(unesc(shotReply));
      if (!m.find() || m.group(1).trim().isEmpty()) { log("preview: no photo address in reply"); return; }
      String u = m.group(1).trim(); URL url = new URL(u);
      if (url.getPort() == 0) { log("preview: camera gave port 0 (" + u + "), photo not served, no preview"); return; }
      long t0 = System.currentTimeMillis();
      HttpURLConnection c = (HttpURLConnection) url.openConnection();
      c.setConnectTimeout(4000); c.setReadTimeout(15000); c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr");
      int code = c.getResponseCode();
      if (code != 200) { log("preview: GET " + u + " -> " + code); return; }
      ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[65536]; int n;
      InputStream in = c.getInputStream(); while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
      byte[] jb = bo.toByteArray();
      BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = jb.length > 600000 ? 8 : 1;
      final Bitmap bm = BitmapFactory.decodeByteArray(jb, 0, jb.length, o);
      log("preview: got " + jb.length + " bytes in " + (System.currentTimeMillis() - t0) + " ms, decoded=" + (bm != null));
      if (bm != null) { holdUntil = System.currentTimeMillis() + 1000; ui.post(() -> img.setImageBitmap(bm)); }
    } catch (Exception e) { log("preview failed: " + e); }
  }

  // ---------- live view aids: rule-of-thirds grid and brightness histogram, drawn on the phone ----------
  class Aids extends View {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); float dx, dy;
    Aids(Context c) { super(c); if (F5 != null) p.setTypeface(F5); }
    // where the picture sits inside the box: left, top, width, height
    float[] pic() {
      int w = getWidth(), h = getHeight(); Bitmap b = lastFrame; float ar = b != null ? b.getWidth() / (float) b.getHeight() : 1.5f;
      float pw = w, ph = w / ar; if (ph > h) { ph = h; pw = h * ar; }
      return new float[]{(w - pw) / 2f, (h - ph) / 2f, pw, ph};
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
      if (!live) return false;
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { dx = e.getX(); dy = e.getY(); }
      else if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(e.getX() - dx) < dp(20) && Math.abs(e.getY() - dy) < dp(20)) {
        float[] r = pic(); float fx = (e.getX() - r[0]) / r[2], fy = (e.getY() - r[1]) / r[3];
        if (fx >= 0 && fx <= 1 && fy >= 0 && fy <= 1) liveTap(fx, fy);
      }
      return true;
    }
    @Override protected void onDraw(Canvas c) {
      if (!live) return;
      int h = getHeight(); float[] r = pic(); float L = r[0], T0 = r[1], pw = r[2], ph = r[3];
      drawGuide(c, gIdx, gVar, L, T0, pw, ph);
      String cells = afCells;
      if (cells != null && System.currentTimeMillis() < afUntil) {   // focus cells from the last MULTIAF
        float cw = pw * 0.0543f, ch = ph * 0.092f, x0 = L + pw * afX0 / 100f, y0 = T0 + ph * afY0 / 100f, in = dp(1.5f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f));
        if (cells.equals("FAIL")) { p.setColor(RED); c.drawRect(x0 + 3 * cw + in, y0 + 2 * ch + in, x0 + 4 * cw - in, y0 + 3 * ch - in, p); }
        else { p.setColor(GREEN); Matcher m = Pattern.compile("(\\d+)x(\\d+)").matcher(cells);
          while (m.find()) { int row = Integer.parseInt(m.group(1)), col = Integer.parseInt(m.group(2)); c.drawRect(x0 + col * cw + in, y0 + row * ch + in, x0 + (col + 1) * cw - in, y0 + (row + 1) * ch - in, p); } }
      }
      if (stackOn) {   // focus stack points, numbered in shooting order: white waiting, green locked, red missed
        float s = pw * 0.05f;
        for (int i = 0; i < stN; i++) {
          float x = L + pw * stX[i] / 100f, y = T0 + ph * stY[i] / 100f; int col = stS[i] == 1 ? GREEN : stS[i] == 2 ? RED : 0xffffffff;
          p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f)); p.setColor(col); c.drawRect(x - s, y - s, x + s, y + s, p);
          p.setStyle(Paint.Style.FILL); p.setTextSize(dp(13)); p.setTextAlign(Paint.Align.CENTER); p.setShadowLayer(dp(2), 0, 0, 0xff000000);
          c.drawText(String.valueOf(i + 1), x, y + dp(5), p); p.clearShadowLayer(); p.setTextAlign(Paint.Align.LEFT);
        }
      }
      if (tapPX >= 0) {   // tapped focus point: white while focusing, green on a lock, red on a miss
        float s = pw * 0.07f, x = L + pw * tapPX / 100f, y = T0 + ph * tapPY / 100f, k = s * 0.45f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(tapState == 1 ? GREEN : tapState == 2 ? RED : 0xffffffff);
        c.drawLine(x - s, y - s, x - s + k, y - s, p); c.drawLine(x - s, y - s, x - s, y - s + k, p);
        c.drawLine(x + s, y - s, x + s - k, y - s, p); c.drawLine(x + s, y - s, x + s, y - s + k, p);
        c.drawLine(x - s, y + s, x - s + k, y + s, p); c.drawLine(x - s, y + s, x - s, y + s - k, p);
        c.drawLine(x + s, y + s, x + s - k, y + s, p); c.drawLine(x + s, y + s, x + s, y + s - k, p);
      }
      int[] hg = histo;
      if (opt[1] && hg != null) {
        float bw = dp(96), bh = dp(48), x0 = dp(10), y0 = h - dp(10) - bh; int max = 1;
        for (int i = 1; i < hg.length - 1; i++) max = Math.max(max, hg[i]);
        p.setStyle(Paint.Style.FILL); p.setColor(0x99000000); c.drawRect(x0, y0, x0 + bw, y0 + bh, p);
        p.setColor(0xddffffff); float cw = bw / hg.length;
        for (int i = 0; i < hg.length; i++) { float v = Math.min(1f, hg[i] / (float) max); c.drawRect(x0 + i * cw, y0 + bh * (1 - v), x0 + (i + 1) * cw, y0 + bh, p); }
      }
    }
  }

  // ---------- dial strip: swipe or tap, sends once when it stops ----------
  class Dial extends View {
    List<String> items = new ArrayList<>(); int camIdx = -1, pending = -1; boolean locked;
    float pos, lastX, downX; int state; // 0 idle, 1 drag, 2 settling
    final Scroller sc; VelocityTracker vt; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); float gap; final int slop;
    Dial(Context c) { super(c); sc = new Scroller(c); gap = dp(68); slop = ViewConfiguration.get(c).getScaledTouchSlop(); p.setTextAlign(Paint.Align.CENTER); if (F4 != null) p.setTypeface(F4); }
    void set(List<String> l, int i, boolean lock) {
      boolean same = l.equals(items);
      items = l; locked = lock; camIdx = i;
      if (!same) { sc.forceFinished(true); state = 0; pending = -1; p.setTextSize(dp(20)); float mw = 0; for (String x : l) mw = Math.max(mw, p.measureText(x)); gap = Math.max(dp(68), mw + dp(26)); }
      if (pending >= 0 && pending == i) pending = -1;
      if (state == 0 && pending < 0) pos = Math.max(i, 0) * gap;
      invalidate();
    }
    @Override protected void onDraw(Canvas c) {
      final Th t = th(); int w = getWidth(), h = getHeight(); float cx = w / 2f; int n = items.size();
      if (n == 0) { p.setColor(t.dim); p.setTextSize(dp(15)); c.drawText("\u2014", cx, h * 0.5f, p); return; }
      if (state == 2) {
        if (sc.computeScrollOffset()) { pos = sc.getCurrX(); postInvalidateOnAnimation(); }
        else { state = 0; int k = Math.max(0, Math.min(n - 1, Math.round(pos / gap))); pos = k * gap; if (k != camIdx) { pending = k; setValue(sel, items.get(k)); } }
      }
      int mid = Math.round(pos / gap);
      int first = Math.max(0, (int) Math.floor((pos - cx) / gap) - 1), last = Math.min(n - 1, (int) Math.ceil((pos + cx) / gap) + 1);
      p.setStrokeWidth(dp(1));
      for (int i = first; i <= last; i++) {
        float x = cx + i * gap - pos; float d = Math.min(1f, Math.abs(x - cx) / cx);
        int col = locked ? t.dim : (i == mid ? t.accent : t.text);
        p.setColor(col); p.setAlpha((int) (255 * (1f - 0.7f * d)));
        p.setTextSize(dp(i == mid ? 20 : 18));
        c.drawText(items.get(i), x, h * 0.40f, p);
        p.setColor(t.dim); p.setAlpha((int) (255 * (1f - 0.6f * d)));
        c.drawLine(x, h * 0.66f, x, h * 0.80f, p);
        if (i < n - 1) for (int q = 1; q < 3; q++) { float xm = x + gap * q / 3f; c.drawLine(xm, h * 0.70f, xm, h * 0.78f, p); }
      }
      p.setColor(locked ? t.dim : t.accent); p.setAlpha(255); p.setStrokeWidth(dp(2));
      c.drawLine(cx, h * 0.56f, cx, h * 0.88f, p);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
      int n = items.size(); float x = e.getX();
      if (locked || n == 0) { if (e.getAction() == MotionEvent.ACTION_UP) lockedNote(sel); return true; }
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          sc.forceFinished(true); state = 1; lastX = downX = x; if (vt != null) vt.recycle(); vt = VelocityTracker.obtain(); vt.addMovement(e);
          getParent().requestDisallowInterceptTouchEvent(true); break;
        case MotionEvent.ACTION_MOVE:
          if (vt != null) vt.addMovement(e);
          pos = Math.max(-gap * 0.4f, Math.min((n - 1) * gap + gap * 0.4f, pos - (x - lastX))); lastX = x; invalidate(); break;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
          float v = 0; if (vt != null) { vt.addMovement(e); vt.computeCurrentVelocity(1000); v = vt.getXVelocity(); vt.recycle(); vt = null; }
          float target;
          if (Math.abs(x - downX) < slop) target = (Math.round(pos / gap) + Math.round((x - getWidth() / 2f) / gap)) * gap;  // tap a value to jump to it
          else target = pos - v * 0.18f;
          int k = Math.max(0, Math.min(n - 1, Math.round(target / gap)));
          sc.startScroll((int) pos, 0, (int) (k * gap - pos), 0, 260); state = 2; invalidate(); break;
      }
      return true;
    }
  }

  // ---------- shutter button: disc = shoot, square = stop a countdown or interval run ----------
  class ShutterView extends View {
    boolean on, stop, down, hold; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    ShutterView(Context c) { super(c); }
    void set(boolean on, boolean stop) { this.on = on; this.stop = stop; invalidate(); }
    @Override protected void onDraw(Canvas c) {
      final Th t = th(); float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy); int a = on ? 255 : 80;
      p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3)); p.setColor(t.shutter); p.setAlpha(a); c.drawCircle(cx, cy, r - dp(3), p);
      p.setStyle(Paint.Style.FILL);
      if (stop) { p.setColor(RED); float s = r * 0.40f; c.drawRoundRect(cx - s, cy - s, cx + s, cy + s, dp(6), dp(6), p); }
      else { p.setColor(t.shutter); p.setAlpha(a); c.drawCircle(cx, cy, (r - dp(9)) * (down ? 0.9f : 1f), p); }
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN: down = true; invalidate(); hold = burstMode() && linked() && !(busy && cancellable); if (hold) burstDown(); break;
        case MotionEvent.ACTION_UP: down = false; invalidate(); if (hold) { hold = false; burstUp(); break; } if (e.getX() >= 0 && e.getX() <= getWidth() && e.getY() >= 0 && e.getY() <= getHeight()) shutterTap(); break;
        case MotionEvent.ACTION_CANCEL: down = false; invalidate(); if (hold) { hold = false; burstUp(); } break;
      }
      return true;
    }
  }

  // ---------- network ----------
  Network findWifi() {
    ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
    for (Network n : cm.getAllNetworks()) {
      NetworkCapabilities c = cm.getNetworkCapabilities(n);
      if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
        LinkProperties l = cm.getLinkProperties(n);
        if (l != null) for (LinkAddress la : l.getLinkAddresses()) if (la.getAddress() instanceof Inet4Address && la.getAddress().isSiteLocalAddress()) return n;
      }
    }
    return null;
  }

  void connectAll() {
    try {
      connecting = true; live = false; refreshUi();
      run = false; try { if (srv != null) srv.close(); } catch (Exception e) {}
      try { if (mlock != null && mlock.isHeld()) mlock.release(); } catch (Exception e) {}
      Thread.sleep(1200);
      run = true; gen++; ctrl.clear(); svcType.clear(); seen.clear(); regMode = "";
      synchronized (cur) {
        if (opt[3] && cur.get("DialModeValue") != null && !getIntent().getBooleanExtra("demo", false)) { want.clear(); for (String k : PKEYS) if (cur.get(k) != null) want.put(k, cur.get(k)); log("settings kept for after the reconnect: " + want); }
        opts.clear(); cur.clear();
      }
      status("Connecting to the camera\u2026");
      net = findWifi();
      if (net == null) { log("no Wi-Fi network"); status("Disconnected: no Wi-Fi. Join the camera Wi-Fi, then tap the red dot at the top left."); return; }
      ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
      // The camera's Wi-Fi has no internet. A Wi-Fi with working internet is the home network, where the router would answer in the camera's place.
      NetworkCapabilities nc = cm.getNetworkCapabilities(net);
      if (nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) { log("connect refused: this Wi-Fi has internet, so it is not the camera's (net=" + net + ")"); status("Disconnected: the phone is not on the camera Wi-Fi. Join it, then tap the red dot at the top left."); return; }
      boolean bound = false;
      for (int i = 0; i < 5 && !bound; i++) { bound = cm.bindProcessToNetwork(net); log("bindProcessToNetwork=" + bound + " net=" + net + " try " + (i + 1)); if (!bound) Thread.sleep(400); }
      WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
      mlock = wm.createMulticastLock("nxr"); mlock.acquire();
      LinkProperties lp = cm.getLinkProperties(net);
      for (LinkAddress la : lp.getLinkAddresses()) if (la.getAddress() instanceof Inet4Address && la.getAddress().isSiteLocalAddress()) phoneIp = la.getAddress().getHostAddress();
      for (RouteInfo r : lp.getRoutes()) if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address) camIp = r.getGateway().getHostAddress();
      if (camIp == null) { for (RouteInfo r : lp.getRoutes()) if (r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) camIp = r.getGateway().getHostAddress(); }
      if (camIp == null) { String p = phoneIp == null ? "192.168.107.124" : phoneIp; camIp = p.substring(0, p.lastIndexOf('.')) + ".1"; log("no gateway, assuming " + camIp); }
      log("phone=" + phoneIp + " camera=" + camIp);

      // 1) callback server first
      startServer();
      // 2) SSDP listener+search starts immediately (parallel), registration right away
      new Thread(this::ssdp).start();
      register();
      // 3) wait for description
      for (int i = 0; i < 80 && run && ctrl.isEmpty(); i++) Thread.sleep(250);
      if (ctrl.isEmpty()) { log("no UPnP description found yet (see SSDP log above)"); status("Disconnected: the camera did not answer. Tap the red dot at the top left."); return; }
      log("services: " + svcType + " (camera mode at connect: " + (regMode.isEmpty() ? "not reported" : regMode) + ")");
      // Camera started from its MOBILE button: do not push it into remote mode. Open the gallery and stop there (no live view).
      if (!regMode.isEmpty() && !regMode.contains("rvf")) {
        try { log("<GetDeviceConfiguration> " + soap("GetDeviceConfiguration", null, null)); } catch (Exception e) { log("GetDeviceConfiguration failed: " + e); }
        status("Camera is in Mobile Link mode: gallery only, no live view."); ui.post(this::openGallery);
        return;
      }
      try { log("<SetOperationState changeToRVF> " + soap("SetOperationState", "StateEvent", "changeToRVF")); Thread.sleep(800); } catch (Exception e) { log("opstate failed: " + e); }
      try { for (String cu : ctrl.values()) { if (!cu.contains("smp_4_")) continue; String sc = cu.replace("smp_4_", "smp_3_"); HttpURLConnection c = (HttpURLConnection) new URL(sc).openConnection(); c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr"); c.setConnectTimeout(3000); c.setReadTimeout(4000); String x = read(c.getInputStream()); Matcher am = Pattern.compile("<action><name>([^<]+)</name>").matcher(x.replaceAll("\\s+", "")); StringBuilder sb = new StringBuilder(); while (am.find()) sb.append(am.group(1)).append(' '); log("SCPD actions: " + sb); } } catch (Exception e) { log("scpd failed: " + e); }
      for (String sn : new String[]{"GetDeviceConfiguration", "GetInfomation"}) {
        if (!sn.equals("GetInfomation") && false) continue;
        String r = sn.equals("GetInfomation") ? soap(sn, "GPSINFO", "0") : soap(sn, null, null); log("<" + sn + "> " + r);
        if (sn.equals("GetInfomation")) parseInfo(r);
        Matcher m = Pattern.compile("(?i)Quality(High|Low)Url[^>]*>([^<]+)<").matcher(unesc(r));
        String hi = null, lo = null;
        while (m.find()) { if (m.group(1).equalsIgnoreCase("High")) hi = m.group(2); else lo = m.group(2); }
        String url = opt[5] ? (hi != null ? hi : lo) : (lo != null ? lo : hi); // low unless "Larger live view" is on
        if (url != null) { log("stream " + url + " (high=" + hi + " low=" + lo + ")"); stream(url); afterConnect(); break; }
        else if (sn.equals("GetInfomation")) status("Disconnected: no live view from the camera. Tap the red dot at the top left.");
        else log("no stream url in " + sn);
      }
    } catch (Exception e) { log("connect error: " + e); svcType.clear(); ctrl.clear(); status("Disconnected: connect error. Tap the red dot at the top left."); }
    finally { connecting = false; refreshUi(); }
  }

  static String unesc(String s) { return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&"); }

  void startServer() throws Exception {
    for (int p = 7789; p <= 7799; p++) {
      try { srv = new ServerSocket(); srv.setReuseAddress(true); srv.bind(new InetSocketAddress(p)); srvPort = p; break; } catch (Exception e) { srv = null; }
    }
    if (srv == null) throw new IOException("no callback port");
    log("callback server on " + srvPort);
    final ServerSocket s = srv;
    new Thread(() -> {
      while (run) {
        try {
          Socket c = s.accept();
          new Thread(() -> serve(c)).start();
        } catch (Exception e) { break; }
      }
    }).start();
  }

  void serve(Socket c) {
    try {
      c.setSoTimeout(3000);
      InputStream in = c.getInputStream();
      ByteArrayOutputStream bo = new ByteArrayOutputStream();
      byte[] buf = new byte[4096]; int n;
      try { while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); String s = bo.toString("ISO-8859-1"); int h = s.indexOf("\r\n\r\n"); if (h >= 0) { Matcher m = Pattern.compile("(?i)content-length:\\s*(\\d+)").matcher(s); int cl = m.find() ? Integer.parseInt(m.group(1)) : 0; if (s.length() - h - 4 >= cl) break; } } } catch (SocketTimeoutException e) {}
      String req = bo.toString("ISO-8859-1");
      Matcher zm = Pattern.compile("<RVF_CURRENT_ZOOM_VALUE>(\\d+)<").matcher(req); if (zm.find()) { curZoom = Integer.parseInt(zm.group(1)); refreshUi(); }
      log("CALLBACK from " + c.getInetAddress().getHostAddress() + ":\n" + req.trim());
      Matcher dm = Pattern.compile("(?i)<DescriptionURL>\\s*([^<\\s]+)").matcher(req);
      if (dm.find()) { final String du = dm.group(1); if (seen.add(du)) { log("using DescriptionURL from callback " + du); new Thread(() -> describe(du)).start(); } }
      c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
      c.close();
    } catch (Exception e) { log("serve err " + e); }
  }

  void register() {
    new Thread(() -> {
      try {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(camIp, 7788), 4000); s.setSoTimeout(6000);
        String req = "HEAD /mode/control HTTP/1.1\r\nUser-Agent: SEC_MODE_nxr\r\nConnection: Close\r\nNTS: alive\r\nContent-Length: 0\r\n"
          + "HOST-Address: " + phoneIp + "\r\nHOST-port: " + srvPort + "\r\nAccess-Method: manual\r\nCALLBACK: <http://" + phoneIp + ":" + srvPort + "/eventCallback>\r\n\r\n";
        s.getOutputStream().write(req.getBytes());
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] b = new byte[2048]; int n;
        try { while ((n = s.getInputStream().read(b)) > 0) bo.write(b, 0, n); } catch (SocketTimeoutException e) {}
        String rr = bo.toString("ISO-8859-1");
        Matcher om = Pattern.compile("(?im)^Operation-Mode:\\s*(\\S+)").matcher(rr); if (om.find()) regMode = om.group(1).toLowerCase(Locale.US); else if (rr.toLowerCase(Locale.US).contains("mobilelink")) regMode = "mobilelink";
        log("REGISTER reply:\n" + rr.trim());
        s.close();
      } catch (Exception e) { log("register failed: " + e); }
    }).start();
  }

  // ---------- SSDP ----------
  void ssdp() {
    try {
      final DatagramSocket ds = new DatagramSocket(null); ds.setReuseAddress(true); ds.bind(new InetSocketAddress(0));
      try { net.bindSocket(ds); } catch (Exception e) { log("bindSocket ds skipped: " + e.getMessage()); } ds.setSoTimeout(500);
      // also NOTIFY listener
      new Thread(() -> {
        try {
          MulticastSocket ms = new MulticastSocket(null); ms.setReuseAddress(true); ms.bind(new InetSocketAddress(1900)); try { net.bindSocket(ms); } catch (Exception e) { log("bindSocket ms skipped: " + e.getMessage()); }
          ms.joinGroup(InetAddress.getByName("239.255.255.250")); ms.setSoTimeout(500);
          byte[] b = new byte[4096];
          while (run) { try { DatagramPacket p = new DatagramPacket(b, b.length); ms.receive(p); handleSsdp(new String(p.getData(), 0, p.getLength()), p.getAddress().getHostAddress(), "NOTIFY"); } catch (SocketTimeoutException e) {} }
          ms.close();
        } catch (Exception e) { log("notify listener: " + e); }
      }).start();
      String ms = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 3\r\nST: ssdp:all\r\nUSER-AGENT: SEC_RVF_ML_nxr\r\n\r\n";
      byte[] mb = ms.getBytes(); byte[] b = new byte[4096];
      int sent = 0;
      while (run && ctrl.isEmpty() && sent < 60) {
        ds.send(new DatagramPacket(mb, mb.length, InetAddress.getByName("239.255.255.250"), 1900));
        // also unicast to the camera
        ds.send(new DatagramPacket(mb, mb.length, InetAddress.getByName(camIp), 1900));
        sent++;
        long end = System.currentTimeMillis() + 1000;
        while (System.currentTimeMillis() < end) {
          try { DatagramPacket p = new DatagramPacket(b, b.length); ds.receive(p); handleSsdp(new String(p.getData(), 0, p.getLength()), p.getAddress().getHostAddress(), "REPLY"); } catch (SocketTimeoutException e) {}
        }
      }
      ds.close();
    } catch (Exception e) { log("ssdp error: " + e); }
  }

  final Set<String> seen = new HashSet<>();
  void handleSsdp(String msg, String from, String kind) {
    Matcher m = Pattern.compile("(?im)^location:\\s*(\\S+)").matcher(msg);
    if (!m.find()) { log("SSDP " + kind + " " + from + ": " + msg.split("\r\n")[0]); return; }
    String loc = m.group(1);
    if (seen.add(loc)) { log("SSDP " + kind + " " + from + " LOCATION " + loc); new Thread(() -> describe(loc)).start(); }
  }

  // The camera answers 404 for its description until it has processed REGISTER, so keep asking.
  void describe(String loc) {
    final int g = gen;
    for (int t = 1; t <= 30 && run && g == gen && ctrl.isEmpty(); t++) {
      if (describeOnce(loc, t)) return;
      try { Thread.sleep(500); } catch (InterruptedException e) { return; }
    }
  }
  boolean describeOnce(String loc, int t) {
    try {
      HttpURLConnection c = (HttpURLConnection) new URL(loc).openConnection();
      c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr"); c.setRequestProperty("Access-Method", "manual");
      c.setConnectTimeout(4000); c.setReadTimeout(5000);
      String xml = read(c.getInputStream());
      if (!loc.contains("smp_") && !xml.contains("smp_")) { log("DESCRIPTION " + loc + " is not the camera (" + xml.length() + "b, no smp_ service), ignored"); return true; }
      log("DESCRIPTION " + loc + " (" + xml.length() + "b)\n" + (xml.length() > 3000 ? xml.substring(0, 3000) : xml));
      URL base = new URL(loc);
      Matcher sm = Pattern.compile("(?s)<service>(.*?)</service>").matcher(xml);
      while (sm.find()) {
        String sx = sm.group(1);
        String st = tag(sx, "serviceType"), cu = tag(sx, "controlURL");
        if (st != null && cu != null) {
          String full = new URL(base, cu).toString();
          ctrl.put(st, full); svcType.put(st, full);
          String eu = tag(sx, "eventSubURL");
          if (eu != null && !eu.isEmpty()) subscribe(new URL(base, eu).toString());
        }
      }
      return !ctrl.isEmpty();
    } catch (Exception e) { log("describe try " + t + " failed " + loc + ": " + e); return false; }
  }

  void subscribe(String url) {
    try {
      URL u = new URL(url);
      int port = u.getPort() < 0 ? 80 : u.getPort();
      try (Socket so = new Socket()) {
        so.connect(new InetSocketAddress(u.getHost(), port), 3000); so.setSoTimeout(3000);
        String req = "SUBSCRIBE " + u.getFile() + " HTTP/1.1\r\nHOST: " + u.getHost() + ":" + port + "\r\nCALLBACK: <http://" + phoneIp + ":" + srvPort + "/event>\r\nNT: upnp:event\r\nTIMEOUT: Second-1800\r\nUser-Agent: SEC_RVF_ML_nxr\r\nContent-Length: 0\r\n\r\n";
        so.getOutputStream().write(req.getBytes("UTF-8")); so.getOutputStream().flush();
        byte[] b = new byte[2048]; int n = so.getInputStream().read(b);
        log("SUBSCRIBE " + url + " -> " + (n > 0 ? new String(b, 0, n, "UTF-8").split("\r\n\r\n")[0] : "no reply"));
      }
    } catch (Exception e) { log("subscribe " + url + ": " + e); }
  }

  static String tag(String s, String t) { Matcher m = Pattern.compile("(?s)<" + t + ">(.*?)</" + t + ">").matcher(s); return m.find() ? m.group(1).trim() : null; }
  static String read(InputStream in) throws IOException { ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); return bo.toString("UTF-8"); }

  // ---------- SOAP ----------
  String soap(String action, String arg, String val) throws Exception { return soapX(action, arg != null ? "<" + arg + ">" + val + "</" + arg + ">" : ""); }
  String soapX(String action, String inner) throws Exception {
    String url = null, type = null;
    for (Map.Entry<String,String> e : svcType.entrySet()) { type = e.getKey(); url = e.getValue(); if (hasAction(e.getValue(), action)) break; }
    // try each service until one answers non-error
    String last = "no service";
    boolean haveCD = false;
    for (Map.Entry<String,String> e : svcType.entrySet()) if (e.getValue().contains("smp_4_") || e.getKey().contains("ContentDirectory")) haveCD = true;
    for (Map.Entry<String,String> e : svcType.entrySet()) {
      if (haveCD && !(e.getValue().contains("smp_4_") || e.getKey().contains("ContentDirectory"))) continue;
      String body = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action + " xmlns:u=\"" + e.getKey() + "\">"
        + inner + "</u:" + action + "></s:Body></s:Envelope>";
      HttpURLConnection c = (HttpURLConnection) new URL(e.getValue()).openConnection();
      c.setRequestMethod("POST"); c.setDoOutput(true); c.setConnectTimeout(4000); c.setReadTimeout(rto);
      c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
      c.setRequestProperty("SOAPACTION", "\"" + e.getKey() + "#" + action + "\"");
      c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr");
      c.getOutputStream().write(body.getBytes("UTF-8"));
      int code = c.getResponseCode();
      String r = read(code < 400 ? c.getInputStream() : c.getErrorStream());
      if (code == 200) return r;
      last = code + " " + r;
      log("soap " + action + " -> " + e.getValue() + " : " + last);
    }
    return "ERR " + last;
  }
  boolean hasAction(String u, String a) { return true; }

  // ---------- Mobile Link probe: ask for the photo list, log the raw answers. Nothing is downloaded to storage. ----------
  volatile String regMode = ""; volatile boolean probing, sPause;
  static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) + " ...[" + (s.length() - n) + " more]" : s; }
  String browse(String id, int start, int count) throws Exception {
    return soapX("Browse", "<ObjectID>" + id + "</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter><StartingIndex>" + start + "</StartingIndex><RequestedCount>" + count + "</RequestedCount><SortCriteria></SortCriteria>");
  }
  void mlProbe() {
    if (!linked()) { note(NC); return; }
    if (busy || probing) { note("Busy - try again in a moment"); return; }
    probing = true; note("Gallery probe running, up to 90 seconds. Leave the app alone.");
    new Thread(() -> {
      try {
        log("=== MLPROBE start (camera mode at connect: " + regMode + ") ===");
        String d = browseDump("remote mode, live view running");
        String tn = resOf(d, "JPEG_TN"), sm = resOf(d, "JPEG_SM"), lg = resOf(d, "JPEG_LRG");
        log("MLPROBE addresses: thumb " + tn + " | screen " + sm + " | full " + lg);
        if (tn == null) { log("MLPROBE no thumbnail address, stopping"); }
        else {
          rawGet(tn, "A thumb, live view running, bare HTTP/1.0");
          sPause = true; Thread.sleep(1500);
          rawGet(tn, "B thumb, live view closed, bare HTTP/1.0");
          urlGet(tn, "C thumb, live view closed, normal HTTP/1.1");
          if (sm != null) rawGet(sm, "D screen size, live view closed, bare HTTP/1.0");
          log("MLPROBE <SetOperationState changeToML> " + soap("SetOperationState", "StateEvent", "changeToML"));
          Thread.sleep(3000);
          rawGet(tn, "E thumb, after changeToML, bare HTTP/1.0");
          if (sm != null) rawGet(sm, "F screen size, after changeToML, bare HTTP/1.0");
          if (lg != null) rawGet(lg, "G full size, after changeToML, bare HTTP/1.0");
          log("MLPROBE <SetOperationState changeToRVF> " + soap("SetOperationState", "StateEvent", "changeToRVF"));
          Thread.sleep(2000);
        }
        log("=== MLPROBE end ===");
        note("Gallery probe finished. The answers are in the log.");
      } catch (Exception e) { log("MLPROBE error: " + e); note("Gallery probe stopped: " + e.getMessage()); }
      finally { sPause = false; probing = false; }
    }).start();
  }
  String browseDump(String label) throws Exception {
    String r = browse("0", 0, 100), d = unesc(r), out = d;
    log("MLPROBE Browse ObjectID 0 (" + label + ", " + r.length() + "b): " + clip(r, 1500));
    Matcher m = Pattern.compile("<container[^>]*\\bid=\"([^\"]+)\"").matcher(d);
    if (m.find()) { String r2 = browse(m.group(1), 0, 2); log("MLPROBE Browse container " + m.group(1) + " first 2 (" + label + ", " + r2.length() + "b): " + clip(r2, 3000)); out = unesc(r2); }
    return out;
  }
  static String resOf(String d, String pn) { Matcher t = Pattern.compile("(?s)<res[^>]*" + pn + "[^>]*>\\s*(http[^<\\s]+)").matcher(d); return t.find() ? t.group(1) : null; }
  // the old Samsung app's way: a bare socket and "GET path HTTP/1.0" with no headers at all; bytes are counted and thrown away
  void rawGet(String res, String label) {
    long t0 = System.currentTimeMillis(); int tot = 0; String head = "";
    try {
      URL u = new URL(res); java.net.Socket s = new java.net.Socket();
      try {
        s.connect(new InetSocketAddress(u.getHost(), u.getPort()), 4000); s.setSoTimeout(8000);
        s.getOutputStream().write(("GET " + u.getPath() + " HTTP/1.0\r\n\r\n\r\n\r\n").getBytes("US-ASCII")); s.getOutputStream().flush();
        InputStream in = s.getInputStream(); byte[] b = new byte[8192]; int k; ByteArrayOutputStream hb = new ByteArrayOutputStream();
        try { while (tot < 300000 && (k = in.read(b)) > 0) { if (hb.size() < 600) hb.write(b, 0, Math.min(k, 600 - hb.size())); tot += k; } }
        finally { head = new String(hb.toByteArray(), "ISO-8859-1"); int e = head.indexOf("\r\n\r\n"); if (e >= 0) head = head.substring(0, e); }
      } finally { try { s.close(); } catch (Exception e) {} }
      log("MLPROBE GET [" + label + "] " + res + " -> read " + tot + " bytes" + (tot >= 300000 ? " (stopped at the 300 KB test limit)" : "") + " in " + (System.currentTimeMillis() - t0) + " ms; reply head: " + head.replace("\r\n", " | "));
    } catch (Exception e) { log("MLPROBE GET [" + label + "] " + res + " failed after " + (System.currentTimeMillis() - t0) + " ms, " + tot + " bytes read: " + e + (head.isEmpty() ? "" : "; reply head: " + head.replace("\r\n", " | "))); }
  }
  void urlGet(String res, String label) {
    long t0 = System.currentTimeMillis();
    try {
      HttpURLConnection c = (HttpURLConnection) new URL(res).openConnection(); c.setConnectTimeout(4000); c.setReadTimeout(8000); c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr");
      int code = c.getResponseCode(); InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream(); int tot = 0, k; byte[] b = new byte[8192];
      if (in != null) while (tot < 300000 && (k = in.read(b)) > 0) tot += k;
      log("MLPROBE GET [" + label + "] " + res + " -> " + code + ", type " + c.getContentType() + ", length header " + c.getContentLength() + ", read " + tot + " bytes in " + (System.currentTimeMillis() - t0) + " ms");
      c.disconnect();
    } catch (Exception e) { log("MLPROBE GET [" + label + "] " + res + " failed after " + (System.currentTimeMillis() - t0) + " ms: " + e); }
  }
  static String firstRes(String d) {
    Matcher t = Pattern.compile("(?s)<res[^>]*JPEG_TN[^>]*>\\s*(http[^<\\s]+)").matcher(d); if (t.find()) return t.group(1);
    Matcher a = Pattern.compile("(?s)<res[^>]*>\\s*(http[^<\\s]+)").matcher(d); return a.find() ? a.group(1) : null;
  }

  // ---------- gallery (Mobile Link): thumbnail grid, screen-size view, save full size to Pictures/NX Remote ----------
  // Method learned from the probe: SetOperationState changeToML, then a bare "GET path HTTP/1.0" per file. Back sends changeToRVF and live view resumes.
  static class GItem { String id, title, full, thumb, screen; long size; Bitmap tn; boolean sel, saved; int rot = -1; }   // rot: degrees to turn the picture in the single view; -1 = not yet read from the file
  final List<GItem> gal = new ArrayList<>();   // touched on the UI thread only
  volatile boolean galOpen, galIdle, galBusy, galLoading; volatile int galGen, galTotal = -1, galCount; volatile String galCont, galMsg = "", galDemo;
  int galView = -1; boolean galSel; Bitmap galBig, galFull; volatile int galFullFor = -1; String galZoomMsg = ""; ZoomView galZV;
  final java.util.concurrent.locks.ReentrantLock galLock = new java.util.concurrent.locks.ReentrantLock(true);   // one request to the camera at a time
  BaseAdapter galAd; TextView galStat, galVStat, galTitle, galAct, galAll, galMore; FrameLayout galViewer;

  void galSay(String m) { galMsg = m; ui.post(this::galRefresh); }
  static String mb(long n) { return n <= 0 ? "" : String.format(Locale.US, "%.1f MB", n / 1048576.0); }

  void openGallery() {
    galDemo = getIntent().getStringExtra("galdemo");
    if (galDemo == null && !linked()) { note(NC); return; }
    if (busy || probing || galOpen) { note("Busy - try again in a moment"); return; }
    galOpen = true; probing = true; final int g = ++galGen; gal.clear(); galCount = 0; galTotal = -1; galCont = null; galView = -1; galSel = false; galBig = null; galFull = null; galFullFor = -1; galZoomMsg = "";
    galIdle = galDemo == null && !regMode.isEmpty() && !regMode.contains("rvf");
    settingsOpen = false; galMsg = "Switching the camera to Mobile Link\u2026"; log("GALLERY open (camera mode at connect: " + (regMode.isEmpty() ? "not reported" : regMode) + (galDemo != null ? ", DEMO source " + galDemo : "") + ")"); buildUi();
    new Thread(() -> {
      try {
        if (galDemo == null) {
          if (!galIdle) { sPause = true; Thread.sleep(1500); }
          log("GALLERY <SetOperationState changeToML> " + clip(soap("SetOperationState", "StateEvent", "changeToML").replaceAll("\\s+", " "), 300)); Thread.sleep(3000);
          if (g != galGen) return;
          String d = unesc(browse("0", 0, 100)); Matcher m = Pattern.compile("<container[^>]*\\bid=\"([^\"]+)\"").matcher(d);
          galCont = m.find() ? m.group(1) : "0"; log("GALLERY folder id " + galCont);
        }
        if (g != galGen) return;
        galPage(g);
      } catch (Exception e) { galLoading = false; log("GALLERY open failed: " + e); galSay("The camera did not hand over its photo list (" + e.getMessage() + "). Go back and try again."); }
    }).start();
  }
  void galMoreTap() { if (galLoading || !galOpen) return; final int g = galGen; new Thread(() -> { try { galPage(g); } catch (Exception e) { galLoading = false; log("GALLERY next page failed: " + e); galSay("No answer for the next page (" + e.getMessage() + ")"); } }).start(); }

  // one page of the list (100 items), then its thumbnails one after another. Runs on a worker thread.
  void galPage(final int g) throws Exception {
    galLoading = true; final int start = galCount; galSay("Reading the photo list\u2026");
    final List<GItem> page = new ArrayList<>(); final int total;
    if (galDemo != null) { total = 137 - galDemoGone; for (int i = start; i < Math.min(total, start + 100); i++) { GItem it = new GItem(); it.id = "demo" + i; it.title = String.format(Locale.US, "_SAM%04d", total - i); it.thumb = galDemo + "/thumb" + (i % 3) + ".jpg"; it.screen = galDemo + "/screen" + (i % 3) + ".jpg"; it.full = galDemo + "/full" + (i % 3) + ".jpg"; it.size = i % 3 == 2 ? 999 : -1; page.add(it); } }
    else {
      String r = browse(galCont, start, 100); if (r.startsWith("ERR")) throw new IOException("photo list refused");
      String d = unesc(r); Matcher tm = Pattern.compile("<TotalMatches>(\\d+)<").matcher(r); int tot = tm.find() ? Integer.parseInt(tm.group(1)) : -1;
      Matcher im = Pattern.compile("(?s)<item[^>]*\\bid=\"([^\"]+)\"[^>]*>(.*?)</item>").matcher(d);
      while (im.find()) {
        GItem it = new GItem(); it.id = im.group(1); String b = im.group(2);
        Matcher t = Pattern.compile("<dc:title[^>]*>([^<]*)<").matcher(b); it.title = t.find() ? t.group(1).trim() : it.id;
        it.thumb = resOf(b, "JPEG_TN"); it.screen = resOf(b, "JPEG_SM"); it.full = resOf(b, "JPEG_LRG");
        Matcher sz = Pattern.compile("(?s)<res[^>]*\\bsize=\"(\\d+)\"[^>]*JPEG_LRG").matcher(b); it.size = sz.find() ? Long.parseLong(sz.group(1)) : -1;
        if (it.full == null) log("GALLERY item without a full-size JPEG address (RAW or movie?): " + clip(b.replaceAll("\\s+", " "), 900));
        page.add(it);
      }
      total = tot >= 0 ? tot : start + page.size();
      log("GALLERY list from " + start + ": " + page.size() + " items, camera total " + tot);
    }
    if (g != galGen) return;
    ui.post(() -> { if (g != galGen) return; gal.addAll(page); galCount = gal.size(); galTotal = total; galRefresh(); });
    int n = 0, bad = 0;
    for (final GItem it : page) {
      if (g != galGen) return;
      n++; if (it.thumb == null) { bad++; continue; }
      try {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        galLock.lock(); try { if (g != galGen) return; galGet(it.thumb, bo, null, g); } finally { galLock.unlock(); }
        byte[] jb = bo.toByteArray(); BitmapFactory.Options o = new BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.RGB_565;
        final Bitmap bm = BitmapFactory.decodeByteArray(jb, 0, jb.length, o);
        if (bm == null) { bad++; if (bad <= 3) log("GALLERY thumbnail " + it.title + ": " + jb.length + " bytes, not a picture"); }
        else { if (n == 1) log("GALLERY first thumbnail " + it.title + " " + bm.getWidth() + "x" + bm.getHeight() + ", " + jb.length + " bytes"); final String msg = "Thumbnails " + (start + n) + " of " + (start + page.size()); ui.post(() -> { if (g != galGen) return; it.tn = bm; galMsg = msg; galRefresh(); }); }
      } catch (Exception e) { bad++; if (bad <= 3) log("GALLERY thumbnail " + it.title + " failed: " + e); }
    }
    log("GALLERY thumbnails for " + page.size() + " items done, " + bad + " missing");
    galLoading = false; final String endMsg = bad > 0 ? bad + " thumbnails did not load. Saving full size may still work." : ""; ui.post(() -> { if (g != galGen) return; galMsg = endMsg; galRefresh(); });
  }

  // The old Samsung app's request: bare socket, "GET path HTTP/1.0", no headers. Throws on anything but 200 or on a short body.
  long galGet(String res, OutputStream out, java.util.function.LongConsumer prog, int g) throws Exception {
    URL u = new URL(res); java.net.Socket s = new java.net.Socket();
    try {
      s.connect(new InetSocketAddress(u.getHost(), u.getPort() < 0 ? 80 : u.getPort()), 4000); s.setSoTimeout(10000);
      s.getOutputStream().write(("GET " + u.getPath() + " HTTP/1.0\r\n\r\n\r\n\r\n").getBytes("US-ASCII")); s.getOutputStream().flush();
      InputStream in = new BufferedInputStream(s.getInputStream(), 65536);
      StringBuilder hd = new StringBuilder(); int c;
      while (hd.length() < 8192 && (c = in.read()) >= 0) { hd.append((char) c); int L = hd.length(); if (L >= 4 && hd.charAt(L - 1) == '\n' && hd.charAt(L - 2) == '\r' && hd.charAt(L - 3) == '\n' && hd.charAt(L - 4) == '\r') break; }
      String head = hd.toString(), l1 = head.split("\r\n")[0];
      if (!l1.matches("HTTP/1\\.[01] 200.*")) throw new IOException("camera answered \"" + l1 + "\"");
      long len = -1; Matcher cm = Pattern.compile("(?im)^Content-Length:\\s*(\\d+)").matcher(head); if (cm.find()) len = Long.parseLong(cm.group(1));
      byte[] b = new byte[32768]; long tot = 0; int k;
      while ((k = in.read(b)) > 0) { if (g != galGen) throw new IOException("stopped"); out.write(b, 0, k); tot += k; if (prog != null) prog.accept(len > 0 ? tot * 100 / len : -1); }
      if (len >= 0 && tot != len) throw new IOException("incomplete, " + tot + " of " + len + " bytes");
      return tot;
    } finally { try { s.close(); } catch (Exception e) {} }
  }

  void galSave(final List<GItem> list) {
    if (list.isEmpty()) return;
    if (galBusy) { note("A save is already running"); return; }
    galBusy = true; final int g = galGen;
    new Thread(() -> {
      int ok = 0, skip = 0, fail = 0; String lastErr = "";
      try {
        for (int i = 0; i < list.size() && g == galGen; i++) {
          final GItem it = list.get(i); String pre = "Saving " + (i + 1) + " of " + list.size() + ": " + it.title;
          try { if (galSaveOne(it, pre, g)) ok++; else skip++; ui.post(() -> { it.saved = true; it.sel = false; galRefresh(); }); }
          catch (Exception e) { fail++; lastErr = String.valueOf(e.getMessage()); log("GALLERY save " + it.title + " FAILED: " + e); }
        }
      } finally {
        galBusy = false;
        String m = ok + " saved to Pictures/NX Remote" + (skip > 0 ? ", " + skip + " already there" : "") + (fail > 0 ? ", " + fail + " FAILED (" + lastErr + ")" : "");
        log("GALLERY save run ended: " + m + (g != galGen ? " (gallery was closed)" : ""));
        if (g == galGen) { final boolean allOk = fail == 0; ui.post(() -> { if (allOk) galSel = false; galMsg = m; galRefresh(); }); note(m); }
      }
    }).start();
  }
  // true = written, false = an identical file from this app is already there. The file only becomes visible after its length is checked.
  boolean galSaveOne(final GItem it, final String pre, int g) throws Exception {
    if (Build.VERSION.SDK_INT < 29) throw new IOException("saving needs Android 10 or newer");
    if (it.full == null) throw new IOException("the camera listed no full-size JPEG for it");
    String path = new URL(it.full).getPath(), ext = path.contains(".") ? path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.US) : "";
    if (!ext.equals("jpg") && !ext.equals("jpeg")) throw new IOException("not a JPEG (." + ext + "), not handled yet");
    String name = it.title + ".jpg";
    android.content.ContentResolver cr = getContentResolver(); android.net.Uri col = android.provider.MediaStore.Images.Media.getContentUri("external_primary");
    if (it.size > 0) { try (android.database.Cursor c = cr.query(col, new String[]{"_id"}, "_display_name=? AND _size=? AND relative_path LIKE ?", new String[]{name, String.valueOf(it.size), "Pictures/NX Remote%"}, null)) { if (c != null && c.moveToFirst()) { log("GALLERY save " + name + ": already in Pictures/NX Remote with the same size, skipped"); return false; } } catch (Exception e) { log("GALLERY already-saved check failed: " + e); } }
    android.content.ContentValues v = new android.content.ContentValues(); v.put("_display_name", name); v.put("mime_type", "image/jpeg"); v.put("relative_path", "Pictures/NX Remote"); v.put("is_pending", 1);
    android.net.Uri uri = cr.insert(col, v); if (uri == null) throw new IOException("the phone refused a new file in Pictures");
    boolean done = false; long t0 = System.currentTimeMillis(); final long[] last = {0};
    try {
      long n;
      galLock.lock();
      try (OutputStream os = cr.openOutputStream(uri)) { if (g != galGen) throw new IOException("stopped"); galSay(pre); n = galGet(it.full, os, p -> { long now = System.currentTimeMillis(); if (now - last[0] > 250) { last[0] = now; galSay(pre + (p >= 0 ? "  " + p + "%" : "")); } }, g); }
      finally { galLock.unlock(); }
      if (it.size > 0 && n != it.size) throw new IOException("size differs from the camera's list, " + n + " of " + it.size + " bytes");
      v.clear(); v.put("is_pending", 0); cr.update(uri, v, null, null); done = true;
      log("GALLERY saved " + name + ": " + n + " bytes in " + (System.currentTimeMillis() - t0) + " ms -> " + uri);
      return true;
    } finally { if (!done) { try { cr.delete(uri, null, null); } catch (Exception e) {} } }
  }

  void galBack() {
    if (galView >= 0) { galView = -1; galBig = null; galFull = null; galFullFor = -1; galZoomMsg = ""; galShowUi(); galRefresh(); }
    else if (galSel) { galSel = false; for (GItem i : gal) i.sel = false; galRefresh(); }
    else closeGallery();
  }
  void closeGallery() {
    if (!galOpen) return;
    final boolean idle = galIdle, demo = galDemo != null; boolean saving = galBusy;
    galGen++; galOpen = false; galLoading = false; gal.clear(); galCount = 0; galView = -1; galBig = null; galFull = null; galFullFor = -1; galZoomMsg = ""; galSel = false; galAd = null; galViewer = null; galStat = galVStat = galTitle = galAct = galAll = galMore = null;
    if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    log("GALLERY closed" + (saving ? " (a save was running and was stopped; its unfinished file is removed)" : "")); if (saving) note("Save stopped");
    buildUi();
    new Thread(() -> {
      try {
        if (!idle && !demo && linked()) { galLock.lock(); try { log("GALLERY <SetOperationState changeToRVF> " + clip(soap("SetOperationState", "StateEvent", "changeToRVF").replaceAll("\\s+", " "), 300)); } finally { galLock.unlock(); } Thread.sleep(2000); }
      } catch (Exception e) { log("GALLERY switch back to remote failed: " + e); note("The camera did not switch back to remote. Tap the dot to reconnect."); }
      finally { sPause = false; probing = false; }
      if (idle && linked()) status("Camera is in Mobile Link mode: gallery only, no live view. Open it from Settings \u203a Connection \u203a Gallery.");
    }).start();
  }

  void galRefresh() {
    if (!galOpen || galStat == null) return;
    int ns = 0; for (GItem i : gal) if (i.sel) ns++;
    galTitle.setText(galSel ? ns + " selected" : "Gallery" + (galTotal >= 0 ? "  (" + galTotal + ")" : ""));
    galAct.setText(galSel ? (ns > 0 ? "Save " + ns : "Cancel") : "Select"); galAct.setVisibility(gal.isEmpty() ? View.GONE : View.VISIBLE);
    galAll.setVisibility(galSel ? View.VISIBLE : View.GONE);
    String m = galMsg; if (m.isEmpty()) m = galTotal < 0 ? "" : galTotal == 0 ? "The camera lists no photos" : gal.size() + " of " + galTotal + " shown. Tap to view, hold to select several.";
    galStat.setText(m); if (galVStat != null) galVStat.setText(galBusy || galMsg.contains("saved") || galMsg.contains("FAILED") || galMsg.contains("elet") ? galMsg : galZoomMsg);
    galMore.setVisibility(!galLoading && galTotal > gal.size() ? View.VISIBLE : View.GONE);
    if (galAd != null) galAd.notifyDataSetChanged();
  }

  View buildGallery() {
    final Th t = th();
    LinearLayout pg = new LinearLayout(this); pg.setOrientation(LinearLayout.VERTICAL); pg.setBackgroundColor(t.bg); pg.setClickable(true);
    LinearLayout hb = new LinearLayout(this); hb.setGravity(Gravity.CENTER_VERTICAL); hb.setBackgroundColor(t.bar); hb.setPadding(dp(4), dp(2), dp(8), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(t.text); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4));
    back.setOnClickListener(v -> galBack());
    galTitle = new FT(this); galTitle.setTextSize(18); galTitle.setTextColor(t.text);
    galAll = new FT(this); galAll.setText("All"); galAll.setTextSize(15); galAll.setTextColor(t.accent); galAll.setPadding(dp(12), dp(10), dp(12), dp(10));
    galAll.setOnClickListener(v -> { boolean every = true; for (GItem i : gal) if (!i.sel) every = false; for (GItem i : gal) i.sel = !every; galRefresh(); });
    galAct = new FT(this); galAct.setTextSize(15); galAct.setTextColor(t.accent); galAct.setTypeface(Typeface.DEFAULT_BOLD); galAct.setPadding(dp(12), dp(10), dp(12), dp(10));
    galAct.setOnClickListener(v -> {
      if (!galSel) { galSel = true; galRefresh(); return; }
      List<GItem> pick = new ArrayList<>(); for (GItem i : gal) if (i.sel) pick.add(i);
      if (pick.isEmpty()) { galSel = false; galRefresh(); } else galSave(pick);
    });
    hb.addView(back); hb.addView(galTitle, new LinearLayout.LayoutParams(0, -2, 1)); hb.addView(galAll); hb.addView(galAct);
    pg.addView(hb);

    GridView gv = new GridView(this); gv.setNumColumns(3); gv.setHorizontalSpacing(dp(3)); gv.setVerticalSpacing(dp(3)); gv.setPadding(dp(3), dp(3), dp(3), dp(3)); gv.setClipToPadding(false);
    gv.setStretchMode(GridView.STRETCH_COLUMN_WIDTH); gv.setSelector(new android.graphics.drawable.ColorDrawable(0));
    galAd = new BaseAdapter() {
      @Override public int getCount() { return gal.size(); }
      @Override public Object getItem(int p) { return gal.get(p); }
      @Override public long getItemId(int p) { return p; }
      @Override public View getView(int p, View cv, ViewGroup parent) {
        FrameLayout cell = (FrameLayout) cv; ImageView iv; TextView nm, bd;
        if (cell == null) {
          cell = new FrameLayout(MainActivity.this) { @Override protected void onMeasure(int w, int h) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) * 2 / 3, MeasureSpec.EXACTLY)); } };
          iv = new ImageView(MainActivity.this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setBackgroundColor(t.card); cell.addView(iv, new FrameLayout.LayoutParams(-1, -1));
          nm = new FT(MainActivity.this); nm.setTextSize(10); nm.setTextColor(0xffffffff); nm.setBackgroundColor(0x80000000); nm.setPadding(dp(4), dp(1), dp(4), dp(1)); cell.addView(nm, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT));
          bd = new FT(MainActivity.this); bd.setTextSize(11); bd.setGravity(Gravity.CENTER); bd.setPadding(dp(6), dp(2), dp(6), dp(2)); FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT); bp.setMargins(0, dp(4), dp(4), 0); cell.addView(bd, bp);
          cell.setTag(new View[]{iv, nm, bd});
        } else { View[] h = (View[]) cell.getTag(); iv = (ImageView) h[0]; nm = (TextView) h[1]; bd = (TextView) h[2]; }
        GItem it = gal.get(p);
        iv.setImageBitmap(it.tn); iv.setAlpha(it.sel ? 0.5f : 1f); nm.setText(it.title);
        if (it.sel) { bd.setVisibility(View.VISIBLE); bd.setText("\u2713"); bd.setTextColor(t.bg); bd.setBackground(rr(t.accent, 10)); }
        else if (it.saved) { bd.setVisibility(View.VISIBLE); bd.setText("Saved"); bd.setTextColor(0xffffffff); bd.setBackground(rr(0xb0000000, 10)); }
        else bd.setVisibility(View.GONE);
        return cell;
      }
    };
    gv.setAdapter(galAd);
    gv.setOnItemClickListener((p, v, pos, id) -> { if (pos >= gal.size()) return; GItem it = gal.get(pos); if (galSel) { it.sel = !it.sel; galRefresh(); } else galShow(pos); });
    gv.setOnItemLongClickListener((p, v, pos, id) -> { if (pos >= gal.size()) return true; galSel = true; GItem it = gal.get(pos); it.sel = !it.sel; galRefresh(); return true; });
    pg.addView(gv, new LinearLayout.LayoutParams(-1, 0, 1));

    LinearLayout bb = new LinearLayout(this); bb.setGravity(Gravity.CENTER_VERTICAL); bb.setBackgroundColor(t.bar); bb.setPadding(dp(16), dp(6), dp(8), dp(6)); bb.setMinimumHeight(dp(46));
    galStat = new FT(this); galStat.setTextSize(13); galStat.setTextColor(t.dim);
    galMore = new FT(this); galMore.setText("Load 100 more"); galMore.setTextSize(14); galMore.setTextColor(t.accent); galMore.setPadding(dp(12), dp(8), dp(12), dp(8)); galMore.setOnClickListener(v -> galMoreTap());
    bb.addView(galStat, new LinearLayout.LayoutParams(0, -2, 1)); bb.addView(galMore);
    pg.addView(bb);

    FrameLayout wrap = new FrameLayout(this); wrap.addView(pg, new FrameLayout.LayoutParams(-1, -1));
    galViewer = new FrameLayout(this); galViewer.setBackgroundColor(0xff000000); galViewer.setClickable(true); galViewer.setVisibility(View.GONE); wrap.addView(galViewer, new FrameLayout.LayoutParams(-1, -1));
    galShowUi(); galRefresh();
    return wrap;
  }

  // single picture: the thumbnail at once, replaced by the camera's screen-size copy when it arrives
  void galShow(final int pos) {
    if (pos < 0 || pos >= gal.size()) return;
    galView = pos; galBig = null; galFull = null; galFullFor = -1; galZoomMsg = ""; final GItem it = gal.get(pos); final int g = galGen; galShowUi(); galRefresh();
    if (it.screen == null) return;
    new Thread(() -> {
      try {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        galLock.lock(); try { if (g != galGen) return; galGet(it.screen, bo, null, g); } finally { galLock.unlock(); }
        byte[] jb = bo.toByteArray(); final Bitmap bm = BitmapFactory.decodeByteArray(jb, 0, jb.length);
        int ex = 0, eo = -1; try { eo = new android.media.ExifInterface(new java.io.ByteArrayInputStream(jb)).getAttributeInt("Orientation", 0); ex = eo == 6 ? 90 : eo == 3 ? 180 : eo == 8 ? 270 : 0; } catch (Throwable e) { }
        final int exr = ex;
        if (bm != null) log("GALLERY screen view " + it.title + " " + bm.getWidth() + "x" + bm.getHeight() + ", " + jb.length + " bytes, orientation tag " + eo + (it.rot >= 0 ? ", turned by hand to " + it.rot : ", auto turn " + ex));
        ui.post(() -> { if (it.rot < 0) it.rot = exr; if (g == galGen && galView == pos && bm != null) { galBig = bm; if (galZV == null) galShowUi(); else if (galFull == null) galZV.set(bm, it.rot); galRefresh(); } });
      } catch (Exception e) { log("GALLERY screen view " + it.title + " failed: " + e); }
    }).start();
  }
  // Phone turned sideways while one picture is shown: picture only, no bars, no status or navigation bar. Upright: everything back.
  boolean galFsOn, galBarsLand;   // galBarsLand: bars brought back by a single tap while the phone is sideways
  View galTopBar, galBotBar;
  void galTapBars() {
    if (galTopBar == null || galBotBar == null || getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) return;
    galBarsLand = !galBarsLand; galTopBar.setVisibility(galBarsLand ? View.VISIBLE : View.GONE); galBotBar.setVisibility(galBarsLand ? View.VISIBLE : View.GONE);
    log("GALLERY sideways bars " + (galBarsLand ? "shown" : "hidden") + " (single tap)");
  }
  void galFs(boolean on) {
    if (on == galFsOn) return; galFsOn = on; Window w = getWindow();
    int base = th().light ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0;
    w.getDecorView().setSystemUiVisibility(on ? base | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : base);
    if (android.os.Build.VERSION.SDK_INT >= 28) { WindowManager.LayoutParams lp = w.getAttributes(); lp.layoutInDisplayCutoutMode = on ? 1 : 0; w.setAttributes(lp); }
    log("GALLERY full screen " + (on ? "on (phone sideways)" : "off"));
  }
  @Override public void onConfigurationChanged(android.content.res.Configuration c) {
    super.onConfigurationChanged(c); galBarsLand = false;
    if (galViewer != null && galView >= 0 && galView < gal.size()) galShowUi();
  }
  void galShowUi() {
    if (galViewer == null) return;
    galViewer.removeAllViews(); galVStat = null; galZV = null; galTopBar = null; galBotBar = null;
    int want = galView >= 0 && galView < gal.size() ? ActivityInfo.SCREEN_ORIENTATION_SENSOR : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;   // the phone may turn only while one picture is shown
    if (getRequestedOrientation() != want) setRequestedOrientation(want);
    if (galView < 0 || galView >= gal.size()) { galBarsLand = false; galFs(false); galViewer.setVisibility(View.GONE); return; }
    final boolean land = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE; galFs(land);
    final Th t = th(); final GItem it = gal.get(galView); final int pos = galView; galViewer.setVisibility(View.VISIBLE);
    final ZoomView iv = new ZoomView(this); galZV = iv; iv.set(galFull != null ? galFull : galBig != null ? galBig : it.tn, it.rot);
    iv.onZoom = () -> galZoomFetch(pos); iv.onTap = () -> galTapBars();
    galViewer.addView(iv, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(0x90000000); top.setPadding(dp(4), dp(2), dp(16), dp(2));
    TextView back = new FT(this); back.setText("\u2039"); back.setTextSize(30); back.setTextColor(0xffffffff); back.setGravity(Gravity.CENTER); back.setPadding(dp(16), 0, dp(16), dp(4)); back.setOnClickListener(v -> galBack());
    TextView nm = new FT(this); nm.setTextSize(16); nm.setTextColor(0xffffffff); nm.setText(it.title + (it.size > 0 ? "   " + mb(it.size) : "") + (it.saved ? "   Saved" : ""));
    TextView rt = new FT(this); rt.setText("\u21bb  Rotate"); rt.setTextSize(15); rt.setTextColor(0xffffffff); rt.setGravity(Gravity.CENTER); rt.setPadding(dp(12), dp(10), dp(4), dp(10));
    rt.setOnClickListener(v -> { it.rot = (Math.max(it.rot, 0) + 90) % 360; log("GALLERY rotate " + it.title + " -> " + it.rot); galShowUi(); galRefresh(); });
    nm.setMaxLines(1); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
    final TextView gd = new FT(this); gd.setText(galG == 0 ? "Guide" : gname(galG, galGV)); gd.setTextSize(15); gd.setTextColor(galG == 0 ? 0xffffffff : (th().light ? 0xfff0b429 : th().accent)); gd.setGravity(Gravity.CENTER); gd.setPadding(dp(12), dp(10), dp(8), dp(10));
    gd.setContentDescription("Composition guide over the photo. Tap for the next, hold to flip");
    gd.setOnClickListener(v -> { galG = (galG + 1) % GUIDES.length; galGV = 0; gd.setText(galG == 0 ? "Guide" : gname(galG, galGV)); gd.setTextColor(galG == 0 ? 0xffffffff : (th().light ? 0xfff0b429 : th().accent)); if (galZV != null) galZV.invalidate(); log("GALLERY guide " + GUIDES[galG]); });
    gd.setOnLongClickListener(v -> { if (GVAR[galG] > 1) { galGV = (galGV + 1) % GVAR[galG]; gd.setText(gname(galG, galGV)); if (galZV != null) galZV.invalidate(); log("GALLERY guide " + GUIDES[galG] + " form " + (galGV + 1)); } return true; });
    top.addView(back); top.addView(nm, new LinearLayout.LayoutParams(0, -2, 1)); top.addView(gd); top.addView(rt); galViewer.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    galTopBar = top; if (land) { top.setPadding(dp(44), dp(2), dp(52), dp(2)); if (!galBarsLand) top.setVisibility(View.GONE); }
    LinearLayout bot = new LinearLayout(this); bot.setOrientation(LinearLayout.VERTICAL); bot.setBackgroundColor(0x90000000); bot.setPadding(dp(8), dp(8), dp(8), dp(14));
    galVStat = new FT(this); galVStat.setTextSize(13); galVStat.setTextColor(0xffffffff); galVStat.setGravity(Gravity.CENTER); galVStat.setPadding(0, 0, 0, dp(6)); bot.addView(galVStat);
    LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
    TextView pv = new FT(this); pv.setText("\u2039  Previous"); pv.setTextSize(15); pv.setTextColor(pos > 0 ? 0xffffffff : 0x50ffffff); pv.setGravity(Gravity.CENTER); pv.setPadding(dp(10), dp(12), dp(10), dp(12)); pv.setOnClickListener(v -> { if (pos > 0) galShow(pos - 1); });
    TextView sv = new FT(this); sv.setText("Save full size"); sv.setTextSize(15); sv.setTypeface(Typeface.DEFAULT_BOLD); sv.setTextColor(t.light ? 0xffffffff : t.bg); sv.setBackground(rr(t.accent, 22)); sv.setGravity(Gravity.CENTER); sv.setPadding(dp(22), dp(11), dp(22), dp(11));
    sv.setOnClickListener(v -> galSave(new ArrayList<>(Collections.singletonList(it))));
    TextView nx = new FT(this); nx.setText("Next  \u203a"); nx.setTextSize(15); nx.setTextColor(pos < gal.size() - 1 ? 0xffffffff : 0x50ffffff); nx.setGravity(Gravity.CENTER); nx.setPadding(dp(10), dp(12), dp(10), dp(12)); nx.setOnClickListener(v -> { if (pos < gal.size() - 1) galShow(pos + 1); });
    row.addView(pv, new LinearLayout.LayoutParams(0, -2, 1)); row.addView(sv); row.addView(nx, new LinearLayout.LayoutParams(0, -2, 1));
    bot.addView(row); galViewer.addView(bot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    galBotBar = bot; if (land) { bot.setPadding(dp(44), dp(8), dp(44), dp(14)); if (!galBarsLand) bot.setVisibility(View.GONE); }
    // Delete button removed 2026-12-23: camera refuses DestroyObject (713 Restricted parent object). galAskDelete/galDelete left unused.
  }

  // ---------- one picture with pinch, drag and double-tap zoom. The turn is done while drawing, so no turned copy of a large picture is made. ----------
  class ZoomView extends View {
    Bitmap bm; int rot; float z = 1, tx, ty; Runnable onZoom, onTap; boolean told;
    final Paint pt = new Paint(Paint.FILTER_BITMAP_FLAG);
    final ScaleGestureDetector sg; final GestureDetector gd;
    ZoomView(Context c) {
      super(c);
      sg = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
        @Override public boolean onScale(ScaleGestureDetector d) { zoomAt(z * d.getScaleFactor(), d.getFocusX(), d.getFocusY()); return true; }
      });
      gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
        @Override public boolean onDown(MotionEvent e) { return true; }
        @Override public boolean onSingleTapConfirmed(MotionEvent e) { if (onTap != null) onTap.run(); return true; }
        @Override public boolean onDoubleTap(MotionEvent e) { if (z > 1.01f) { z = 1; tx = ty = 0; invalidate(); log("GALLERY zoom back to fit"); } else zoomAt(3f, e.getX(), e.getY()); return true; }
        @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) { if (z > 1f && !sg.isInProgress()) { tx -= dx; ty -= dy; clamp(); invalidate(); } return true; }
      });
    }
    float bw() { return bm == null ? 1 : rot % 180 != 0 ? bm.getHeight() : bm.getWidth(); }
    float bh() { return bm == null ? 1 : rot % 180 != 0 ? bm.getWidth() : bm.getHeight(); }
    float fit() { return getWidth() == 0 ? 1f : Math.min(getWidth() / bw(), getHeight() / bh()); }
    float zmax() { return Math.max(4f, 2f / fit()); }   // up to two screen dots per picture dot
    void set(Bitmap b, int r) { bm = b; rot = Math.max(r, 0); clamp(); invalidate(); }
    void zoomAt(float nz, float fx, float fy) {
      nz = Math.max(1f, Math.min(zmax(), nz)); float cx = fx - getWidth() / 2f, cy = fy - getHeight() / 2f, k = nz / z;
      tx = cx - (cx - tx) * k; ty = cy - (cy - ty) * k; z = nz; clamp(); invalidate();
      if (z > 1.01f && !told) { told = true; log("GALLERY zoom started"); if (onZoom != null) onZoom.run(); }
    }
    void clamp() {
      float mx = Math.max(0f, (bw() * fit() * z - getWidth()) / 2f), my = Math.max(0f, (bh() * fit() * z - getHeight()) / 2f);
      tx = Math.max(-mx, Math.min(mx, tx)); ty = Math.max(-my, Math.min(my, ty));
    }
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { z = 1; tx = ty = 0; }
    @Override public boolean onTouchEvent(MotionEvent e) { sg.onTouchEvent(e); gd.onTouchEvent(e); return true; }
    @Override protected void onDraw(Canvas c) {
      if (bm == null || bm.isRecycled()) return;
      float s = fit() * z; c.save(); c.translate(getWidth() / 2f + tx, getHeight() / 2f + ty); c.scale(s, s); c.rotate(rot); c.drawBitmap(bm, -bm.getWidth() / 2f, -bm.getHeight() / 2f, pt); c.restore();
      if (galG > 0) { float gw = bw() * s, gh = bh() * s; drawGuide(c, galG, galGV, getWidth() / 2f + tx - gw / 2f, getHeight() / 2f + ty - gh / 2f, gw, gh); }
    }
  }

  // first zoom on a picture: fetch its full-size JPEG once and swap it in under the same zoom. Above 16 MP it is decoded at half size to stay within the phone's limits.
  void galZoomFetch(final int pos) {
    if (galFull != null || galFullFor == pos || pos != galView || pos >= gal.size()) return;
    final GItem it = gal.get(pos); final int g = galGen;
    if (it.full == null) { log("GALLERY zoom " + it.title + ": the camera listed no full-size JPEG, zooming the screen copy only"); return; }
    galFullFor = pos; galZoomMsg = "Loading full detail\u2026"; galRefresh();
    new Thread(() -> {
      try {
        final long t0 = System.currentTimeMillis(); final long[] last = {0};
        ByteArrayOutputStream bo = new ByteArrayOutputStream(it.size > 4096 && it.size < (64 << 20) ? (int) it.size : 8 << 20);
        galLock.lock();
        try {
          if (g != galGen || galView != pos) return;
          galGet(it.full, bo, p -> {
            if (galView != pos) throw new IllegalStateException("moved on");
            long now = System.currentTimeMillis(); if (now - last[0] > 250) { last[0] = now; final String m = "Loading full detail\u2026" + (p >= 0 ? "  " + p + "%" : ""); ui.post(() -> { if (g == galGen && galView == pos) { galZoomMsg = m; galRefresh(); } }); }
          }, g);
        } finally { galLock.unlock(); }
        long t1 = System.currentTimeMillis(); byte[] jb = bo.toByteArray(); bo = null;
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(jb, 0, jb.length, o);
        final int fw = o.outWidth, fh = o.outHeight; o.inJustDecodeBounds = false; o.inSampleSize = (long) fw * fh > 16000000L ? 2 : 1;
        Bitmap d; try { d = BitmapFactory.decodeByteArray(jb, 0, jb.length, o); } catch (OutOfMemoryError e) { log("GALLERY full view " + it.title + ": out of memory at 1/" + o.inSampleSize + ", trying smaller"); o.inSampleSize *= 2; d = BitmapFactory.decodeByteArray(jb, 0, jb.length, o); }
        if (d == null) throw new IOException("not a picture, " + jb.length + " bytes");
        final Bitmap b = d;
        log("GALLERY full view " + it.title + ": " + jb.length + " bytes fetched in " + (t1 - t0) + " ms, " + fw + "x" + fh + " shown as " + b.getWidth() + "x" + b.getHeight() + " (1/" + o.inSampleSize + "), decode " + (System.currentTimeMillis() - t1) + " ms");
        ui.post(() -> { if (g == galGen && galView == pos) { galFull = b; galZoomMsg = "Full detail"; if (galZV != null) galZV.set(b, it.rot); galRefresh(); } });
      } catch (Throwable e) {
        log("GALLERY full view " + it.title + " not loaded: " + e);
        ui.post(() -> { if (g == galGen && galView == pos) { galZoomMsg = "Full detail did not load - showing the screen copy"; galRefresh(); } });
      } finally { if (galFullFor == pos) galFullFor = -1; }
    }).start();
  }

  // ---------- delete off the camera. The camera does not advertise DestroyObject; the first Confirm is the test. A refusal hides the button until the app restarts. ----------
  volatile boolean galNoDel; volatile int galDemoGone;
  void galAskDelete(final GItem it) {
    if (galBusy || galLoading) { note("Busy - try again in a moment"); return; }
    dlg("Delete from camera?").setMessage(it.title + (it.size > 0 ? "   " + mb(it.size) : "") + "\n\nThis removes the picture from the camera's memory card. It cannot be undone.")
      .setPositiveButton("Confirm", (d, w) -> galDelete(it)).setNegativeButton("Cancel", (d, w) -> log("GALLERY delete of " + it.title + " cancelled")).show();
  }
  void galDelete(final GItem it) {
    if (galBusy || galLoading || !galOpen) { note("Busy - try again in a moment"); return; }
    galBusy = true; final int g = galGen, before = galTotal; galSay("Deleting " + it.title + "\u2026");
    new Thread(() -> {
      boolean reload = false; String msg = "";
      try {
        String r; int after = -1;
        galLock.lock();
        try {
          if (g != galGen) return;
          if (galDemo != null) { r = it.id.endsWith("1") ? "ERR 500 demo refusal" : "demo ok"; if (!r.startsWith("ERR")) galDemoGone++; after = 137 - galDemoGone; }
          else {
            log("GALLERY delete request: DestroyObject " + it.id + " (" + it.title + "), camera total before " + before);
            r = soapX("DestroyObject", "<ObjectID>" + it.id + "</ObjectID>");
            log("GALLERY delete answer: " + clip(r.replaceAll("\\s+", " "), 700));
            try {
              String b = browse(galCont, 0, 1); Matcher tm = Pattern.compile("<TotalMatches>(\\d+)<").matcher(b); if (tm.find()) after = Integer.parseInt(tm.group(1));
              Matcher nt = Pattern.compile("<dc:title[^>]*>([^<]*)<").matcher(unesc(b)); log("GALLERY camera total after the delete request: " + after + ", newest now " + (nt.find() ? nt.group(1).trim() : "?"));
            } catch (Exception e) { log("GALLERY list check after delete failed: " + e); }
          }
        } finally { galLock.unlock(); }
        if (r.startsWith("ERR")) {
          Matcher cm = Pattern.compile("ERR (\\d+)").matcher(r); Matcher uc = Pattern.compile("<errorCode>(\\d+)<").matcher(r);
          galNoDel = true; reload = after >= 0 && after != before;
          msg = "Delete refused by the camera (answer " + (cm.find() ? cm.group(1) : "?") + (uc.find() ? ", code " + uc.group(1) : "") + "). " + (reload ? "Its list changed anyway: " + before + " -> " + after + "." : "Nothing was removed.");
        } else if (after == before - 1) { reload = true; msg = "Deleted " + it.title + " from the camera"; }
        else if (after == before) { galNoDel = true; msg = "Delete not done: the camera answered OK but still lists " + after + " pictures."; }
        else { reload = true; msg = "Delete sent for " + it.title + "; the camera's list could not be confirmed (" + before + " -> " + after + ")."; }
      } catch (Exception e) { log("GALLERY delete " + it.title + " failed: " + e); msg = "Delete got no answer from the camera (" + e.getMessage() + ")."; }
      finally { galBusy = false; }
      log("GALLERY delete result: " + msg); note(msg);
      if (g != galGen) return;
      if (!reload) { final String m = msg; ui.post(() -> { if (g != galGen) return; galMsg = m; galShowUi(); galRefresh(); }); return; }
      // item ids on this camera look positional (8$N), so after a delete the whole list is read again before anything else can be deleted
      ui.post(() -> { if (g != galGen) return; gal.clear(); galView = -1; galBig = null; galFull = null; galFullFor = -1; galZoomMsg = ""; galSel = false; galShowUi(); galRefresh(); });
      galCount = 0;
      try { galPage(g); } catch (Exception e) { galLoading = false; log("GALLERY reload after delete failed: " + e); galSay("The photo list did not reload (" + e.getMessage() + "). Go back and open the gallery again."); }
    }).start();
  }

  // ---------- live view: scan stream for JPEG frames ----------
  void stream(String url) {
    final int g = gen;
    new Thread(() -> {
     int tries = 0;
     while (true) {
      int frames = 0;
      try {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(tries == 0 ? 5000 : 3000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "SEC_RVF_ML_nxr");
        InputStream in = new BufferedInputStream(c.getInputStream(), 65536);
        log("stream open, content-type=" + c.getContentType());
        ByteArrayOutputStream fr = new ByteArrayOutputStream(); boolean inJ = false; int prev = 0, cur;
        byte[] first = new byte[64]; int fi = 0;
        while (run && !sPause && (cur = in.read()) >= 0) {
          if (fi < 64) first[fi++] = (byte) cur;
          if (fi == 64) { StringBuilder sb = new StringBuilder(); for (byte x : first) sb.append(String.format("%02x", x)); log("stream first bytes " + sb); fi++; }
          if (!inJ) { if (prev == 0xFF && cur == 0xD8) { inJ = true; fr.reset(); fr.write(0xFF); fr.write(0xD8); } }
          else { fr.write(cur); if (prev == 0xFF && cur == 0xD9) { inJ = false; byte[] jb = fr.toByteArray(); Bitmap bm = BitmapFactory.decodeByteArray(jb, 0, jb.length); if (bm != null) { frames++; if (frames == 1) { log("first frame " + bm.getWidth() + "x" + bm.getHeight()); live = true; refreshUi(); }
            if (opt[1] && frames % 4 == 0) { int bw = bm.getWidth(), bh = bm.getHeight(); int[] px = new int[bw * bh]; bm.getPixels(px, 0, bw, 0, 0, bw, bh); int[] hg = new int[64]; for (int i = 0; i < px.length; i += 3) { int q = px[i]; hg[((((q >> 16) & 255) * 77 + ((q >> 8) & 255) * 150 + (q & 255) * 29) >> 8) >> 2]++; } histo = hg; if (aids != null) aids.postInvalidate(); } ui.post(() -> { lastFrame = bm; if (live && System.currentTimeMillis() >= holdUntil) img.setImageBitmap(bm); }); } } }
          prev = cur;
        }
        log("stream ended, frames=" + frames + (sPause ? " (paused for the gallery probe)" : ""));
        if (sPause) { try { c.disconnect(); } catch (Exception e) {} }
      } catch (Exception e) { log("stream error: " + e + " (frames=" + frames + ")"); }
      // A stalled live view no longer drops the link at once: reopen the stream up to 2 times, so an interval run can carry on.
      if (g != gen || !run) break;
      if (sPause) { try { while (sPause && run && g == gen) Thread.sleep(200); } catch (InterruptedException e) { break; } if (g != gen || !run) break; tries = 0; log("live view resumed after the gallery probe"); continue; }
      if (frames > 0) tries = 0;
      if (++tries > 2) { log("live view: 2 reopen tries failed, link dropped"); break; }
      log("live view stalled, reopening the stream (try " + tries + " of 2)");
      try { Thread.sleep(1000); } catch (InterruptedException e) { break; }
      if (g != gen || !run) break;
     }
      if (g == gen) { svcType.clear(); ctrl.clear(); live = false; tapPX = -1; tapGen++; afCells = null; status("Disconnected: live view ended. Tap the red dot at the top left."); }
    }).start();
  }
}
