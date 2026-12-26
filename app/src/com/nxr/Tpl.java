package com.nxr;

import java.util.List;
import java.util.Locale;

// One technique preset (a researched starting point), plus the matching of its values to whatever
// spelling the camera lists. No Android classes here, so the matching can be run on a desktop JVM.
final class Tpl {
  String id, title, img, credit, lens, mode, ss, av, iso, isoAlt, ev, meter, wb, drive; int timer;
  String[] hand = {}, how = {}, adjust = {};
  // changes made on the phone: own photo id, note, edited = settings were updated; orig = the researched values as shipped
  String photo, note; boolean edited; Tpl orig;
  // what the technique needs from a lens, whatever the owner's bag holds: text, wanted focal range, wide aperture / close-up lens / hand-turned zoom ring
  String need; int fl0, fl1; boolean wFast, wMacro, wRing;
  String lensId, lensAt;   // the owner's own pick from the equipment list (Edit -> Lens); null = the app suggests
  void set(Tpl s) { mode = s.mode; ss = s.ss; av = s.av; iso = s.iso; isoAlt = s.isoAlt; ev = s.ev; meter = s.meter; wb = s.wb; drive = s.drive; timer = s.timer; }
  Tpl copy() { Tpl c = new Tpl(); c.id = id; c.title = title; c.img = img; c.credit = credit; c.lens = lens; c.need = need; c.fl0 = fl0; c.fl1 = fl1; c.wFast = wFast; c.wMacro = wMacro; c.wRing = wRing; c.set(this); c.hand = hand; c.how = how; c.adjust = adjust; return c; }
  // The camera's spelling of a value -> the plain form presets are written in ("15\"" -> "15", "F8.0" -> "8", "-0.7" -> "-0.7"); null when unreadable
  static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }
  static String cleanSs(String s) { return Double.isNaN(secs(s)) ? null : s.replaceAll("[^0-9./]", ""); }
  static String cleanAv(String s) { double v = fnum(s); return Double.isNaN(v) || v <= 0 ? null : num(v); }
  static String cleanIso(String s) { if (s == null) return null; if (s.toLowerCase(Locale.US).contains("auto")) return "Auto"; double v = isoNum(s); return Double.isNaN(v) ? null : num(v); }
  static String cleanEv(String s) { double v = evNum(s); return Double.isNaN(v) ? null : v == 0 ? "0" : String.format(Locale.US, "%+.1f", v); }

  static final int SS = 0, AV = 1, ISO = 2, EV = 3;

  // "1/125" "1/2" "4" "4\"" "0.5\"" "30s" -> seconds; NaN for Bulb or anything unreadable
  static double secs(String s) {
    if (s == null) return Double.NaN;
    String x = s.replaceAll("[^0-9./]", "");
    try {
      int i = x.indexOf('/');
      if (i >= 0) { double b = Double.parseDouble(x.substring(i + 1)); return b == 0 ? Double.NaN : Double.parseDouble(x.substring(0, i)) / b; }
      return x.isEmpty() ? Double.NaN : Double.parseDouble(x);
    } catch (Exception e) { return Double.NaN; }
  }
  // "F8.0" "f/8" "8" -> 8.0
  static double fnum(String s) {
    if (s == null) return Double.NaN;
    String x = s.replaceAll("[^0-9.]", "");
    try { return x.isEmpty() ? Double.NaN : Double.parseDouble(x); } catch (Exception e) { return Double.NaN; }
  }
  // "100" "ISO 100" -> 100; "Auto" -> NaN
  static double isoNum(String s) {
    if (s == null) return Double.NaN;
    String x = s.replaceAll("[^0-9]", "");
    try { return x.isEmpty() ? Double.NaN : Double.parseDouble(x); } catch (Exception e) { return Double.NaN; }
  }
  // "-0.7" "+1.3" "0.0" "-2/3" "+1 1/3" -> stops
  static double evNum(String s) {
    if (s == null) return Double.NaN;
    String x = s.replace('\u2212', '-').trim();
    boolean neg = x.startsWith("-");
    x = x.replaceAll("[^0-9./ ]", "").trim();
    if (x.isEmpty()) return Double.NaN;
    try {
      double v = 0;
      for (String p : x.split("\\s+")) {
        int i = p.indexOf('/');
        v += i >= 0 ? Double.parseDouble(p.substring(0, i)) / Double.parseDouble(p.substring(i + 1)) : Double.parseDouble(p);
      }
      return neg ? -v : v;
    } catch (Exception e) { return Double.NaN; }
  }
  static double val(String s, int kind) { return kind == SS ? secs(s) : kind == AV ? fnum(s) : kind == ISO ? isoNum(s) : evNum(s); }

  // The camera's own entry nearest to the wanted number (in stops for shutter, aperture and ISO).
  static String nearest(List<String> list, double want, int kind) {
    if (Double.isNaN(want) || (kind != EV && want <= 0)) return null;
    String best = null; double bd = Double.MAX_VALUE;
    for (String c : list) {
      double v = val(c, kind); if (Double.isNaN(v) || (kind != EV && v <= 0)) continue;
      double d = kind == EV ? Math.abs(v - want) : Math.abs(Math.log(v / want));
      if (d < bd - 1e-9) { bd = d; best = c; }
    }
    return best;
  }
  // First entry containing the word, ignoring case ("Multi", "Spot", "Daylight", "Continuous" ...)
  static String word(List<String> list, String w) {
    if (w == null) return null;
    for (String c : list) if (c.equalsIgnoreCase(w)) return c;
    for (String c : list) if (c.toLowerCase(Locale.US).contains(w.toLowerCase(Locale.US))) return c;
    return null;
  }
  // What to send for a wanted value: "wide" = the widest aperture listed, "Auto" = the camera's Auto ISO
  // entry (or the fallback number when it lists none), otherwise the nearest listed value.
  static String pick(List<String> list, String want, int kind, String alt) {
    if (want == null || list == null || list.isEmpty()) return null;
    if (kind == AV && want.equals("wide")) {
      String best = null; double b = Double.MAX_VALUE;
      for (String c : list) { double v = fnum(c); if (!Double.isNaN(v) && v > 0 && v < b) { b = v; best = c; } }
      return best;
    }
    if (kind == ISO && want.equalsIgnoreCase("Auto")) {
      String a = word(list, "auto"); if (a != null) return a;
      return alt == null ? null : nearest(list, isoNum(alt), ISO);
    }
    return nearest(list, val(want, kind), kind);
  }

  // How a wanted value reads on screen
  static String nice(String want, int kind) {
    if (want == null) return "";
    if (kind == SS) return want.contains("/") && secs(want) < 0.3 ? want : want + " s";
    if (kind == AV) return want.equals("wide") ? "widest aperture" : "f/" + want;
    if (kind == ISO) return "ISO " + want;
    double e = evNum(want); return "EV " + (e > 0 ? "+" : e < 0 ? "\u2212" : "") + (e == 0 ? "0" : String.valueOf(Math.abs(e)));
  }
  String summary() {
    StringBuilder b = new StringBuilder(mode);
    if (ss != null) b.append(" \u00b7 ").append(nice(ss, SS));
    if (av != null) b.append(" \u00b7 ").append(av.equals("wide") ? "widest" : "f/" + av);
    if (iso != null) b.append(" \u00b7 ISO ").append(iso);
    if (ev != null && evNum(ev) != 0) b.append(" \u00b7 ").append(nice(ev, EV));
    if (meter != null && !meter.equalsIgnoreCase("Multi")) b.append(" \u00b7 ").append(meter);
    if ("burst".equals(drive)) b.append(" \u00b7 burst");
    if (timer > 0) b.append(" \u00b7 ").append(timer).append(" s timer");
    return b.toString();
  }
}

// One lens from the owner's equipment list.
final class Lens {
  String id, name; int lo, hi; double f; boolean af, macro;
  boolean zoom() { return hi > lo; }
  String focal() { return zoom() ? lo + "-" + hi + " mm" : lo + " mm"; }
  String sub() { return focal() + " \u00b7 f/" + Tpl.num(f) + " \u00b7 " + (af ? "autofocus" : "manual, aperture ring") + (macro ? " \u00b7 close-up" : ""); }
  static double log2(double v) { return Math.log(v) / Math.log(2); }
  // How far this lens is from what the technique wants: 0 = fits, larger = worse.
  static double score(Lens l, Tpl p) {
    double s = 0;
    if (p.fl1 > 0) { if (l.hi < p.fl0) s += log2(p.fl0 / (double) l.hi); else if (l.lo > p.fl1) s += log2(l.lo / (double) p.fl1); }
    if (p.wFast && l.f > 2) s += 0.5 * log2(l.f / 2);
    if (p.wMacro && !l.macro) s += 1.5;
    if (p.wRing && (!l.zoom() || l.af)) s += 2;
    if (l.af) s -= 0.1;
    return s;
  }
  static Lens suggest(List<Lens> ls, Tpl p) {
    Lens best = null; double b = Double.MAX_VALUE;
    for (Lens l : ls) { double s = score(l, p); if (s < b - 1e-9) { b = s; best = l; } }
    return best;
  }
  // Where to set a zoom for this technique: "at 200-250 mm", or "" for a fixed lens or when the whole range suits
  static String at(Lens l, Tpl p) {
    if (!l.zoom() || p.fl1 <= 0) return "";
    int a = Math.max(l.lo, p.fl0), b = Math.min(l.hi, p.fl1);
    if (a > b) return "at " + (l.hi < p.fl0 ? l.hi : l.lo) + " mm";
    if (a == l.lo && b == l.hi) return "";
    return a == b ? "at " + a + " mm" : "at " + a + "-" + b + " mm";
  }
}
