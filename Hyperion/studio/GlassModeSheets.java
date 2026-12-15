package studio;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/**
 * Mode-specific Magix Glass bottom sheets for Phase 2 camera modes:
 * - Portrait: Aperture (f/0.95..f/4.0 + Live Depth Bokeh) & Studio Light (Relight modes)
 * - Compute: Program stack modes (HDR 3, Silk 4s, Trails 8s, 50MP Drizzle, Macro, Lightning, 3D) + ZSL scrub
 * - XPan: Panorama (65:24 Crop, 30MP Sweep, Triptych 0/3 arm/clear, Aero IR, Split-Diopter, Wiggle 3D)
 * - Pro: Manual dials (ISO, Shutter, WB, EV, MF) with GlassRulerSeekBar + Reset all + Scopes
 * - Cinema: Video settings (Res, FPS, Angle, LogC4/HLG/SDR, Zebra, False Color, MCRAW, AE/WB Hold) & Focus A/B
 */
public final class GlassModeSheets {
  private static final float[] PORTRAIT_APERTURES = {0.95f, 1.4f, 2.0f, 2.8f, 4.0f};
  private static final String[] RELIGHT_LABELS = {"Off", "Soft Key", "Rim", "Blinds", "Window"};
  private static final int[] PRO_ISO_STEPS = {
    25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200
  };
  private static final String[] PRO_SHUTTER_LABELS = {
    "Auto", "1/1000", "1/500", "1/250", "1/125", "1/60", "1/30", "1/15", "1/8", "1/4", "1/2", "1s"
  };

  private GlassModeSheets() {}

  public static void buildApertureSheet(
      Activity act,
      HyperionAdapter adapter,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Aperture", close));
    float curF = adapter.getOpticsApertureF();

    LinearLayout row = row(act);
    for (float f : PORTRAIT_APERTURES) {
      boolean sel = Math.abs(curF - f) < 0.08f;
      String lbl = f < 1.0f ? "f/0.95" : String.format(Locale.US, "f/%.1f", f);
      TextView chip = choiceChip(act, lbl, sel);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setOpticsApertureF(f);
            onChanged.run();
            rebuild.run();
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(act, 48), 1f);
      lp.setMargins(dp(act, 3), dp(act, 4), dp(act, 3), dp(act, 4));
      row.addView(chip, lp);
    }
    body.addView(row, new LinearLayout.LayoutParams(-1, -2));

    body.addView(
        switchLine(
            act,
            "Live depth bokeh",
            adapter.isLiveDepthBokeh(),
            on -> {
              adapter.setLiveDepthBokeh(on);
              onChanged.run();
            }));

    TextView note =
        label(
            act,
            "Shapes out-of-focus highlight roll-off via the active Wavefront lens model.",
            12,
            GlassTokens.TEXT_SECONDARY);
    note.setGravity(Gravity.START);
    note.setPadding(0, dp(act, 6), 0, 0);
    body.addView(note);
  }

  public static void buildLightSheet(
      Activity act,
      HyperionAdapter adapter,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Studio light", close));
    int curMode = adapter.getOpticsRelightMode();

    HorizontalScrollView hs = new HorizontalScrollView(act);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = row(act);
    for (int i = 0; i < RELIGHT_LABELS.length; i++) {
      final int mode = i;
      boolean sel = (i == curMode);
      TextView chip = choiceChip(act, RELIGHT_LABELS[i], sel);
      chip.setPadding(dp(act, 14), 0, dp(act, 14), 0);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setOpticsRelightMode(mode);
            onChanged.run();
            rebuild.run();
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(act, 48));
      lp.setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4));
      row.addView(chip, lp);
    }
    hs.addView(row);
    body.addView(hs, new LinearLayout.LayoutParams(-1, -2));

    TextView soft =
        actionRow(
            act,
            "Open Optics Light & Depth workspace ›",
            v -> {
              GlassHaptics.selectionTick(v);
              close.run();
              adapter.openLegacyOptics();
            });
    body.addView(soft, new LinearLayout.LayoutParams(-1, -2));
  }

  public static void buildProgramSheet(
      Activity act,
      HyperionAdapter adapter,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Compute program", close));

    int stack = adapter.getStackChoice();
    int superMode = adapter.getSuperEngineMode();
    boolean lightning = adapter.isLightningArmed();

    String[][] programs = {
      {"Single", "stack:0"},
      {"HDR 3-EV", "stack:2"},
      {"Silk 4s", "stack:4"},
      {"Trails 8s", "stack:6"},
      {"Long 2s", "stack:3"},
      {"Long 8s", "stack:5"},
      {"50MP Drizzle", "super:1"},
      {"10cm Macro", "super:2"},
      {"Photon Spike", "spike:0"},
      {"3D Normals", "scan:0"}
    };

    for (int i = 0; i < programs.length; i += 2) {
      LinearLayout pair = row(act);
      for (int c = 0; c < 2; c++) {
        int idx = i + c;
        String cmd = programs[idx][1];
        boolean sel = false;
        if (cmd.startsWith("stack:")) {
          sel = superMode == 0 && stack == Integer.parseInt(cmd.substring(6));
        } else if (cmd.equals("super:1")) {
          sel = superMode == 1;
        } else if (cmd.equals("super:2")) {
          sel = superMode == 2;
        } else if (cmd.equals("spike:0")) {
          sel = lightning;
        }
        TextView chip = choiceChip(act, programs[idx][0], sel);
        chip.setOnClickListener(
            v -> {
              GlassHaptics.selectionTick(v);
              if (cmd.startsWith("stack:")) {
                int sIdx = Integer.parseInt(cmd.substring(6));
                adapter.setStackChoice(sIdx);
              } else if (cmd.equals("super:1")) {
                adapter.triggerSuperEngine(1, false);
                close.run();
              } else if (cmd.equals("super:2")) {
                adapter.triggerSuperEngine(2, false);
                close.run();
              } else if (cmd.equals("spike:0")) {
                adapter.clickComputeBar(4);
              } else if (cmd.equals("scan:0")) {
                adapter.clickComputeBar(7);
                close.run();
              }
              onChanged.run();
              rebuild.run();
            });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(act, 48), 1f);
        lp.setMargins(dp(act, 3), dp(act, 4), dp(act, 3), dp(act, 4));
        pair.addView(chip, lp);
      }
      body.addView(pair, new LinearLayout.LayoutParams(-1, -2));
    }

    int zslBack = adapter.getZslScrubOffsetBack();
    LinearLayout zHead = row(act);
    zHead.setPadding(0, dp(act, 8), 0, 0);
    TextView zl = label(act, "ZSL ring rewind", 13, GlassTokens.TEXT_PRIMARY);
    zl.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    zHead.addView(zl, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView zv = label(act, zslBack < 0 ? (zslBack + "f") : "Live", 12, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(zv);
    zHead.addView(zv);
    body.addView(zHead);

    GlassRulerSeekBar zslRuler = new GlassRulerSeekBar(act);
    zslRuler.configure(0f, 7f, 1f, 0f, Math.max(0, -zslBack));
    zslRuler.setOnValueChangeListener(
        (val, dragging) -> {
          int back = Math.round(val);
          adapter.setZslScrubBack(back);
          int actual = adapter.getZslScrubOffsetBack();
          zv.setText(actual < 0 ? (actual + "f") : "Live");
          onChanged.run();
        });
    body.addView(zslRuler, new LinearLayout.LayoutParams(-1, dp(act, 48)));
  }

  public static void buildPanoramaSheet(
      Activity act,
      HyperionAdapter adapter,
      CameraUiState state,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "XPan & Stitched", close));

    boolean gate6524 = state.cinemaGate == 3;
    boolean triptychArmed = adapter.isTriptychArmed();
    int triptychCount = adapter.getTriptychCount();
    int labMode = adapter.getExpLabMode();

    LinearLayout r1 = row(act);
    TextView crop6524 = choiceChip(act, "65:24 Crop", gate6524);
    crop6524.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickXpanBar(0);
          onChanged.run();
          rebuild.run();
        });
    TextView sweep30 = choiceChip(act, "30MP Sweep", false);
    sweep30.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          close.run();
          adapter.clickXpanBar(1);
        });
    r1.addView(crop6524, marginWeight(act));
    r1.addView(sweep30, marginWeight(act));
    body.addView(r1, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout r2 = row(act);
    TextView tripBtn =
        choiceChip(act, "Triptych " + triptychCount + "/3", triptychArmed);
    tripBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickXpanBar(2);
          onChanged.run();
          rebuild.run();
        });
    TextView aeroBtn = choiceChip(act, "Aerochrome IR", labMode == 9);
    aeroBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickXpanBar(3);
          onChanged.run();
          rebuild.run();
        });
    r2.addView(tripBtn, marginWeight(act));
    r2.addView(aeroBtn, marginWeight(act));
    body.addView(r2, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout r3 = row(act);
    TextView diopterBtn = choiceChip(act, "Split Diopter", labMode == 7);
    diopterBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickXpanBar(4);
          onChanged.run();
          rebuild.run();
        });
    TextView wiggleBtn = choiceChip(act, "Wiggle 3D", false);
    wiggleBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          close.run();
          adapter.clickXpanBar(5);
        });
    r3.addView(diopterBtn, marginWeight(act));
    r3.addView(wiggleBtn, marginWeight(act));
    body.addView(r3, new LinearLayout.LayoutParams(-1, -2));

    if (triptychArmed || triptychCount > 0) {
      TextView clr =
          actionRow(
              act,
              "Clear Triptych frames (" + triptychCount + "/3)",
              v -> {
                GlassHaptics.selectionTick(v);
                adapter.clearTriptych();
                onChanged.run();
                rebuild.run();
              });
      clr.setTextColor(GlassTokens.ACCENT_RECORD);
      body.addView(clr, new LinearLayout.LayoutParams(-1, -2));
    }
  }

  public static void buildManualSheet(
      Activity act,
      HyperionAdapter adapter,
      CameraUiState state,
      String[] activeTabHolder,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Manual exposure & focus", close));

    String tab = activeTabHolder[0] != null ? activeTabHolder[0] : "ISO";
    String[] tabs = {"ISO", "Shutter", "WB", "EV", "MF"};
    LinearLayout tabRow = row(act);
    for (String t : tabs) {
      boolean sel = t.equals(tab);
      TextView chip = choiceChip(act, t, sel);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            activeTabHolder[0] = t;
            rebuild.run();
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(act, 44), 1f);
      lp.setMargins(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 6));
      tabRow.addView(chip, lp);
    }
    body.addView(tabRow, new LinearLayout.LayoutParams(-1, -2));

    GlassRulerSeekBar ruler = new GlassRulerSeekBar(act);
    LinearLayout headerLine = row(act);
    headerLine.setMinimumHeight(dp(act, 42));
    TextView paramLbl = label(act, tab, 14, GlassTokens.TEXT_PRIMARY);
    paramLbl.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    headerLine.addView(paramLbl, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView valLbl = label(act, "", 13, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(valLbl);
    headerLine.addView(valLbl);
    TextView autoBtn = choiceChip(act, "Auto", false);
    LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(-2, dp(act, 40));
    abLp.setMargins(dp(act, 8), 0, 0, 0);
    headerLine.addView(autoBtn, abLp);
    body.addView(headerLine, new LinearLayout.LayoutParams(-1, -2));

    if ("ISO".equals(tab)) {
      int curIso = adapter.getManualIso();
      int stepIdx = 0;
      if (curIso > 0) {
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < PRO_ISO_STEPS.length; i++) {
          int d = Math.abs(PRO_ISO_STEPS[i] - curIso);
          if (d < best) {
            best = d;
            stepIdx = i + 1;
          }
        }
      }
      valLbl.setText(curIso > 0 ? ("ISO " + curIso) : "Auto");
      autoBtn.setVisibility(curIso > 0 ? View.VISIBLE : View.INVISIBLE);
      autoBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setManualIso(0);
            onChanged.run();
            rebuild.run();
          });
      ruler.configure(0f, PRO_ISO_STEPS.length, 1f, 0f, stepIdx);
      ruler.setOnValueChangeListener(
          (v, dragging) -> {
            int idx = Math.round(v);
            int targetIso = idx <= 0 ? 0 : PRO_ISO_STEPS[Math.min(PRO_ISO_STEPS.length - 1, idx - 1)];
            adapter.setManualIso(targetIso);
            valLbl.setText(targetIso > 0 ? ("ISO " + targetIso) : "Auto");
            onChanged.run();
          });
    } else if ("Shutter".equals(tab)) {
      long mNs = adapter.getManualShutterNs();
      valLbl.setText(mNs > 0 ? HyperionAdapter.formatShutterSpeed(mNs) : "Auto");
      int curIdx = 0;
      if (mNs > 0) {
        long[] nsList = {0, 1000000, 2000000, 4000000, 8000000, 16666667, 33333333, 66666667, 125000000, 250000000, 500000000, 1000000000};
        long best = Long.MAX_VALUE;
        for (int i = 1; i < nsList.length; i++) {
          long d = Math.abs(nsList[i] - mNs);
          if (d < best) {
            best = d;
            curIdx = i;
          }
        }
      }
      autoBtn.setVisibility(curIdx > 0 ? View.VISIBLE : View.INVISIBLE);
      autoBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setManualShutterIndex(0);
            onChanged.run();
            rebuild.run();
          });
      ruler.configure(0f, PRO_SHUTTER_LABELS.length - 1, 1f, 0f, curIdx);
      ruler.setOnValueChangeListener(
          (v, dragging) -> {
            int idx = Math.max(0, Math.min(PRO_SHUTTER_LABELS.length - 1, Math.round(v)));
            adapter.setManualShutterIndex(idx);
            valLbl.setText(PRO_SHUTTER_LABELS[idx]);
            onChanged.run();
          });
    } else if ("WB".equals(tab)) {
      int k = adapter.isAutoSceneWb() ? 0 : adapter.getManualWbKelvin();
      valLbl.setText(k > 0 ? (k + "K") : "Auto");
      autoBtn.setVisibility(k > 0 ? View.VISIBLE : View.INVISIBLE);
      autoBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setManualWbKelvin(0);
            onChanged.run();
            rebuild.run();
          });
      ruler.configure(2500f, 8500f, 100f, 5500f, k > 0 ? k : 5500f);
      ruler.setOnValueChangeListener(
          (v, dragging) -> {
            int kv = Math.round(v / 100f) * 100;
            adapter.setManualWbKelvin(kv);
            valLbl.setText(kv + "K");
            onChanged.run();
          });
    } else if ("EV".equals(tab)) {
      valLbl.setText(String.format(Locale.US, "%+.1f EV", state.evStops));
      autoBtn.setText("0 EV");
      autoBtn.setVisibility(Math.abs(state.evStops) > 0.05f ? View.VISIBLE : View.INVISIBLE);
      autoBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            state.evStops = 0f;
            adapter.setEvStops(0f, false);
            onChanged.run();
            rebuild.run();
          });
      ruler.configure(-2.5f, 2.5f, 0.1f, 0f, state.evStops);
      ruler.setOnValueChangeListener(
          (v, dragging) -> {
            state.evStops = v;
            adapter.setEvStops(v, dragging);
            valLbl.setText(String.format(Locale.US, "%+.1f EV", v));
            onChanged.run();
          });
    } else {
      boolean mf = adapter.isManualFocusActive();
      float minD = adapter.getMinFocusDiopters();
      float curD = Math.max(0f, adapter.getLastFocusDiopters());
      valLbl.setText(!mf ? "AF" : (curD < 0.08f ? "∞" : String.format(Locale.US, "%.2fm", 1f / curD)));
      autoBtn.setText("AF");
      autoBtn.setVisibility(mf ? View.VISIBLE : View.INVISIBLE);
      autoBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.setManualFocusDiopters(-1f, false);
            onChanged.run();
            rebuild.run();
          });
      ruler.configure(0f, minD, 0.1f, 0f, curD);
      ruler.setOnValueChangeListener(
          (v, dragging) -> {
            adapter.setManualFocusDiopters(v, dragging);
            valLbl.setText(v < 0.08f ? "∞" : String.format(Locale.US, "%.2fm", 1f / v));
            onChanged.run();
          });
    }
    body.addView(ruler, new LinearLayout.LayoutParams(-1, dp(act, 48)));

    LinearLayout scopes = row(act);
    TextView peak = choiceChip(act, "Peaking", adapter.isProPeaking());
    peak.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickQuiet("btn_pro_peaking");
          rebuild.run();
        });
    TextView hist = choiceChip(act, "Hist", adapter.isProHistogram());
    hist.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickQuiet("btn_pro_histogram");
          rebuild.run();
        });
    TextView zones = choiceChip(act, "Zones", adapter.isProZones());
    zones.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickQuiet("btn_pro_zones");
          rebuild.run();
        });
    TextView resetAll = choiceChip(act, "Reset all", false);
    resetAll.setTextColor(GlassTokens.ACCENT_RECORD);
    resetAll.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.resetProAll();
          state.evStops = 0f;
          onChanged.run();
          rebuild.run();
        });
    scopes.addView(peak, marginWeight(act));
    scopes.addView(hist, marginWeight(act));
    scopes.addView(zones, marginWeight(act));
    scopes.addView(resetAll, marginWeight(act));
    body.addView(scopes, new LinearLayout.LayoutParams(-1, -2));
  }

  public static void buildVideoSheet(
      Activity act,
      HyperionAdapter adapter,
      boolean recording,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Cinema video", close));

    int res = adapter.getVideoRes();
    int fps = adapter.getVideoFps();
    float angle = adapter.getVideoAngle();
    int range = adapter.getVideoRangeMode();

    if (recording) {
      TextView lockMsg =
          label(
              act,
              "Resolution, rate & log profile locked while recording.",
              12,
              GlassTokens.ACCENT_RECORD);
      lockMsg.setGravity(Gravity.START);
      lockMsg.setPadding(0, 0, 0, dp(act, 8));
      body.addView(lockMsg);
    }

    body.addView(subHeader(act, "RESOLUTION"));
    String[] resNames = {"1080p", "1440p", "Open Gate", "4K UHD"};
    LinearLayout resRow = row(act);
    for (int i = 0; i < resNames.length; i++) {
      final int r = i;
      TextView chip = choiceChip(act, resNames[i], res == r);
      chip.setEnabled(!recording);
      chip.setAlpha(recording ? 0.5f : 1f);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.updateVideoSettings(r, fps, angle, range);
            onChanged.run();
            rebuild.run();
          });
      resRow.addView(chip, marginWeight(act));
    }
    body.addView(resRow, new LinearLayout.LayoutParams(-1, -2));

    body.addView(subHeader(act, "FRAME RATE & SHUTTER ANGLE"));
    int[] fpsOpts = {24, 25, 30, 60, 120};
    LinearLayout fpsRow = row(act);
    for (int f : fpsOpts) {
      TextView chip = choiceChip(act, f + "p", fps == f);
      chip.setEnabled(!recording);
      chip.setAlpha(recording ? 0.5f : 1f);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.updateVideoSettings(res, f, angle, range);
            onChanged.run();
            rebuild.run();
          });
      fpsRow.addView(chip, marginWeight(act));
    }
    body.addView(fpsRow, new LinearLayout.LayoutParams(-1, -2));

    float[] angOpts = {45f, 90f, 144f, 180f, 270f, 360f};
    LinearLayout angRow = row(act);
    for (float a : angOpts) {
      TextView chip = choiceChip(act, ((int) a) + "°", Math.abs(angle - a) < 1f);
      chip.setEnabled(!recording);
      chip.setAlpha(recording ? 0.5f : 1f);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.updateVideoSettings(res, fps, a, range);
            onChanged.run();
            rebuild.run();
          });
      angRow.addView(chip, marginWeight(act));
    }
    body.addView(angRow, new LinearLayout.LayoutParams(-1, -2));

    body.addView(subHeader(act, "DYNAMIC RANGE & MONITORING"));
    String[] rngNames = {"SDR", "HLG", "LogC4"};
    LinearLayout rngRow = row(act);
    for (int i = 0; i < rngNames.length; i++) {
      final int rm = i;
      TextView chip = choiceChip(act, rngNames[i], range == rm);
      chip.setEnabled(!recording);
      chip.setAlpha(recording ? 0.5f : 1f);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.updateVideoSettings(res, fps, angle, rm);
            onChanged.run();
            rebuild.run();
          });
      rngRow.addView(chip, marginWeight(act));
    }
    body.addView(rngRow, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout monRow = row(act);
    TextView zebra = choiceChip(act, "Zebra", adapter.isCinemaZebra());
    zebra.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.setCinemaZebra(!adapter.isCinemaZebra());
          onChanged.run();
          rebuild.run();
        });
    TextView fc = choiceChip(act, "False Color", adapter.isCinemaFalseColor());
    fc.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.setCinemaFalseColor(!adapter.isCinemaFalseColor());
          onChanged.run();
          rebuild.run();
        });
    TextView mcraw = choiceChip(act, "MCRAW", adapter.isCinemaMcraw());
    mcraw.setEnabled(!recording);
    mcraw.setAlpha(recording ? 0.5f : 1f);
    mcraw.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.setCinemaMcraw(!adapter.isCinemaMcraw());
          onChanged.run();
          rebuild.run();
        });
    TextView hold = choiceChip(act, "AE/WB Hold", adapter.isVideoWbAeHold());
    hold.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickCinemaBar(2);
          onChanged.run();
          rebuild.run();
        });
    monRow.addView(zebra, marginWeight(act));
    monRow.addView(fc, marginWeight(act));
    monRow.addView(mcraw, marginWeight(act));
    monRow.addView(hold, marginWeight(act));
    body.addView(monRow, new LinearLayout.LayoutParams(-1, -2));
  }

  public static void buildFocusABSheet(
      Activity act,
      HyperionAdapter adapter,
      LinearLayout body,
      Runnable rebuild,
      Runnable close,
      Runnable onChanged) {
    body.addView(sheetHeader(act, "Focus pull A ↔ B", close));
    float markA = adapter.getFocusMarkA();
    float markB = adapter.getFocusMarkB();

    LinearLayout row = row(act);
    TextView setA =
        choiceChip(
            act,
            markA >= 0f ? fmtMark("A", markA) : "Set Mark A",
            markA >= 0f);
    setA.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickCinemaBar(3);
          onChanged.run();
          rebuild.run();
        });

    TextView setB =
        choiceChip(
            act,
            markB >= 0f ? fmtMark("B", markB) : "Set Mark B",
            markB >= 0f);
    setB.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickCinemaBar(4);
          onChanged.run();
          rebuild.run();
        });
    row.addView(setA, marginWeight(act));
    row.addView(setB, marginWeight(act));
    body.addView(row, new LinearLayout.LayoutParams(-1, -2));

    boolean canPull = markA >= 0f && markB >= 0f;
    TextView pull =
        choiceChip(
            act,
            canPull
                ? (adapter.isFocusAtB() ? "Rack B → A" : "Rack A → B")
                : "Mark both A and B first",
            canPull);
    pull.setEnabled(canPull);
    pull.setAlpha(canPull ? 1f : 0.45f);
    pull.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clickCinemaBar(5);
          onChanged.run();
          close.run();
        });
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(act, 48));
    plp.setMargins(0, dp(act, 6), 0, 0);
    body.addView(pull, plp);
  }

  // --- Shared Style Primitives ---

  private static String fmtMark(String p, float d) {
    return d < 0.08f ? p + ": ∞" : String.format(Locale.US, "%s: %.1fm", p, 1f / d);
  }

  private static LinearLayout sheetHeader(Activity act, String title, Runnable close) {
    LinearLayout head = row(act);
    head.setMinimumHeight(dp(act, 48));
    TextView h = label(act, title, 16, GlassTokens.TEXT_PRIMARY);
    h.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    h.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    if (android.os.Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
    head.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));

    FrameLayout closeBtn = new FrameLayout(act);
    closeBtn.setMinimumWidth(dp(act, 48));
    closeBtn.setMinimumHeight(dp(act, 48));
    closeBtn.setContentDescription("Close " + title);
    ImageView iv = new ImageView(act);
    iv.setImageDrawable(GlassIcons.icon(act, GlassIcons.CLOSE, 20, GlassTokens.TEXT_PRIMARY));
    closeBtn.addView(iv, new FrameLayout.LayoutParams(dp(act, 24), dp(act, 24), Gravity.CENTER));
    closeBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          close.run();
        });
    head.addView(closeBtn, new LinearLayout.LayoutParams(dp(act, 48), dp(act, 48)));
    return head;
  }

  private static TextView subHeader(Activity act, String txt) {
    TextView tv = label(act, txt, 11, GlassTokens.TEXT_SECONDARY);
    GlassTokens.applyMono(tv);
    tv.setGravity(Gravity.START);
    tv.setPadding(dp(act, 2), dp(act, 8), 0, dp(act, 2));
    if (android.os.Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    return tv;
  }

  public static TextView choiceChip(Activity act, String txt, boolean active) {
    TextView t =
        label(act, txt, 12, active ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
    t.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
    t.setMinimumHeight(dp(act, 48));
    t.setPadding(dp(act, 10), 0, dp(act, 10), 0);
    t.setSingleLine(true);
    GradientDrawable d = new GradientDrawable();
    d.setCornerRadius(dp(act, 16));
    d.setColor(active ? 0x24FFCD81 : 0x16FFFFFF);
    d.setStroke(
        Math.max(1, dp(act, 1)), active ? GlassTokens.ACCENT_WARM : GlassTokens.GLASS_BORDER);
    t.setBackground(d);
    return t;
  }

  private static LinearLayout switchLine(
      Activity act, String title, boolean initial, java.util.function.Consumer<Boolean> cb) {
    LinearLayout line = row(act);
    line.setMinimumHeight(dp(act, 50));
    TextView t = label(act, title, 14, GlassTokens.TEXT_PRIMARY);
    t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

    final boolean[] st = {initial};
    FrameLayout track = new FrameLayout(act);
    View knob = new View(act);
    Runnable render =
        () -> {
          GradientDrawable tr = new GradientDrawable();
          tr.setCornerRadius(dp(act, 15));
          tr.setColor(st[0] ? GlassTokens.ACCENT_WARM : 0x30FFFFFF);
          track.setBackground(tr);
          GradientDrawable kb = new GradientDrawable();
          kb.setShape(GradientDrawable.OVAL);
          kb.setColor(st[0] ? 0xFF312416 : 0xFFFFFFFF);
          knob.setBackground(kb);
          FrameLayout.LayoutParams klp =
              new FrameLayout.LayoutParams(
                  dp(act, 15),
                  dp(act, 15),
                  (st[0] ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
          klp.setMargins(dp(act, 3), 0, dp(act, 3), 0);
          knob.setLayoutParams(klp);
          line.setStateDescription(st[0] ? "On" : "Off");
        };
    track.addView(knob);
    render.run();
    line.addView(track, new LinearLayout.LayoutParams(dp(act, 35), dp(act, 21)));
    line.setOnClickListener(
        v -> {
          st[0] = !st[0];
          GlassHaptics.selectionTick(v);
          render.run();
          cb.accept(st[0]);
        });
    return line;
  }

  private static TextView actionRow(Activity act, String txt, View.OnClickListener click) {
    TextView tv = label(act, txt, 13, GlassTokens.ACCENT_WARM);
    tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    tv.setMinimumHeight(dp(act, 48));
    tv.setPadding(dp(act, 4), dp(act, 6), dp(act, 4), dp(act, 6));
    tv.setOnClickListener(click);
    return tv;
  }

  private static LinearLayout row(Activity act) {
    LinearLayout l = new LinearLayout(act);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private static TextView label(Activity act, String txt, int sp, int col) {
    TextView t = new TextView(act);
    t.setText(txt);
    t.setTextSize(sp);
    t.setTextColor(col);
    t.setGravity(Gravity.CENTER);
    return t;
  }

  private static LinearLayout.LayoutParams marginWeight(Activity act) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(act, 48), 1f);
    lp.setMargins(dp(act, 3), dp(act, 4), dp(act, 3), dp(act, 4));
    return lp;
  }

  private static int dp(Activity act, int v) {
    return GlassTokens.dp(act, v);
  }
}
