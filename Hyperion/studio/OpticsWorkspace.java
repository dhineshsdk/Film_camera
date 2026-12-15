package studio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

/**
 * Dedicated Hybrid Optics Workspace wired to Hyperion's WavefrontOpticsConfig
 * and MainActivity.applyWavefrontOpticsConfig without modifying any optical algorithms.
 */
public final class OpticsWorkspace extends LinearLayout {
  private static final String[] LENS_NAMES = {
    "Clean",
    "Helios 44-2",
    "Summilux 35",
    "Canon 50/0.95",
    "Trioplan 100",
    "Super-Takumar",
    "Zeiss Planar",
    "Petzval 85",
    "Panavision 2x",
    "Super 70mm"
  };
  private static final String[] LENS_SUBTITLES = {
    "Modern Neutral",
    "Swirl Biotar f/2",
    "Steel Rim f/1.4",
    "Dream Glow f/0.95",
    "Soap Bubble",
    "Thorium f/1.4",
    "Ninja-Star T*",
    "Brass Portrait",
    "Anamorphic Blue",
    "IMAX 80mm f/2"
  };
  private static final String[] APERTURE_LABELS = {
    "f/0.95", "f/1.4", "f/2.0", "f/2.8", "f/4.0", "f/5.6", "f/8.0", "f/11"
  };
  private static final float[] APERTURES = {0.95f, 1.4f, 2.0f, 2.8f, 4.0f, 5.6f, 8.0f, 11.0f};
  private static final String[] SHAPE_NAMES = {"Iris", "Circle", "Heart", "Star", "Anamorphic"};
  private static final String[] VIS_NAMES = {"Off", "Turbo", "Inferno", "Gray", "Contours"};
  private static final String[] RELIGHT_NAMES = {"Off", "Key", "Rim", "Blinds", "Window"};
  private static final String[] MIST_TINTS = {"Cool Haze", "Golden Fog", "Noir Blue", "Warm Amber"};
  private static final int[] MIST_COLORS = {0xFFD8E6F5, 0xFFFFD9A0, 0xFF6688B5, 0xFFF4AE6C};
  private static final String[] RELIGHT_GELS = {"5200K", "3200K", "Amber", "Cyan", "Magenta"};
  private static final int[] RELIGHT_COLORS = {0xFFFFE6C8, 0xFFFFB469, 0xFFFF9A2E, 0xFF00D7E8, 0xFFFF1E8E};

  private final HyperionAdapter adapter;
  private final StudioTokens.Palette p = StudioTokens.active();
  private final TextView[] subTabs = new TextView[3];
  private final ScrollView scroller;
  private final LinearLayout page;
  private TextView masterBypassBtn;
  private TextView summaryLabel;
  private BokehPreviewView previewBadge;

  private int activeSubTab = 0; // 0=Glass & Bokeh, 1=Depth & Mist, 2=Relight
  private boolean pendingCommit = false;
  private Object pendingCfg = null;

  public OpticsWorkspace(Context ctx, HyperionAdapter adapter) {
    super(ctx);
    this.adapter = adapter;
    setOrientation(VERTICAL);

    // Header strip: visual bokeh preview + active summary + Master Bypass toggle
    LinearLayout topRow = new LinearLayout(ctx);
    topRow.setOrientation(HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);
    topRow.setPadding(dp(2), 0, dp(2), dp(4));

    previewBadge = new BokehPreviewView(ctx);
    topRow.addView(previewBadge, new LayoutParams(dp(34), dp(34)));

    summaryLabel = label("", 11, p.textSecondary);
    summaryLabel.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    summaryLabel.setPadding(dp(8), 0, dp(6), 0);
    summaryLabel.setMaxLines(1);
    summaryLabel.setEllipsize(TextUtils.TruncateAt.END);
    topRow.addView(summaryLabel, new LayoutParams(0, dp(34), 1f));

    masterBypassBtn = pillButton("Active", 11, false);
    masterBypassBtn.setOnClickListener(
        v -> {
          Object cfg = adapter.getOpticsConfigCopy();
          if (cfg == null) return;
          boolean on = !HyperionAdapter.getObjBool(cfg, "lensFxEnabled", true);
          HyperionAdapter.setObjBool(cfg, "lensFxEnabled", on);
          adapter.applyOpticsConfig(cfg);
          refresh();
        });
    topRow.addView(masterBypassBtn, new LayoutParams(-2, dp(32)));

    TextView fullLab = pillButton("Full Lab ›", 11, false);
    fullLab.setTextColor(p.accentFilm);
    fullLab.setOnClickListener(v -> adapter.clickView("btn_optics_lab"));
    LayoutParams labLp = new LayoutParams(-2, dp(32));
    labLp.setMargins(dp(4), 0, 0, 0);
    topRow.addView(fullLab, labLp);
    addView(topRow, new LayoutParams(-1, -2));

    // 3 Sub-tabs
    LinearLayout tabRow = new LinearLayout(ctx);
    tabRow.setOrientation(HORIZONTAL);
    String[] tabNames = {"Glass & Bokeh", "Depth & Mist", "Relight"};
    for (int i = 0; i < 3; i++) {
      final int idx = i;
      TextView t = label(tabNames[i], 11, p.textMuted);
      t.setGravity(Gravity.CENTER);
      t.setOnClickListener(
          v -> {
            activeSubTab = idx;
            refresh();
          });
      subTabs[i] = t;
      tabRow.addView(t, new LayoutParams(0, dp(30), 1f));
    }
    addView(tabRow, new LayoutParams(-1, -2));

    scroller = new ScrollView(ctx);
    scroller.setVerticalScrollBarEnabled(false);
    page = new LinearLayout(ctx);
    page.setOrientation(VERTICAL);
    page.setPadding(0, dp(2), 0, dp(6));
    scroller.addView(page, FrameLayoutLayoutParamsCompat());
    addView(scroller, new LayoutParams(-1, 0, 1f));
  }

  private static android.widget.FrameLayout.LayoutParams FrameLayoutLayoutParamsCompat() {
    return new android.widget.FrameLayout.LayoutParams(-1, -2);
  }

  public void refresh() {
    Object cfg = adapter.getOpticsConfigCopy();
    if (cfg == null) return;

    boolean fxOn = HyperionAdapter.getObjBool(cfg, "lensFxEnabled", true);
    int lensIdx = HyperionAdapter.getObjInt(cfg, "lensIndex", 0);
    float apF = HyperionAdapter.getObjFloat(cfg, "apertureF", 2.0f);
    int shape = HyperionAdapter.getObjInt(cfg, "bokehShape", 0);
    boolean depthOn = HyperionAdapter.getObjBool(cfg, "liveDepthBokeh", false);
    boolean tiltOn = HyperionAdapter.getObjBool(cfg, "tiltShiftEnabled", false);
    float mist = HyperionAdapter.getObjFloat(cfg, "mistDensity", 0f);
    int relight = HyperionAdapter.getObjInt(cfg, "relightMode", 0);

    previewBadge.update(lensIdx, shape, fxOn, apF);
    String safeName = lensIdx >= 0 && lensIdx < LENS_NAMES.length ? LENS_NAMES[lensIdx] : "Clean";
    summaryLabel.setText(
        fxOn
            ? String.format(Locale.US, "%s · f/%.1f · %s", safeName, apF, SHAPE_NAMES[Math.max(0, Math.min(4, shape))])
            : "BYPASSED (" + safeName + " preserved)");
    summaryLabel.setTextColor(fxOn ? p.textPrimary : p.accentFilm);

    masterBypassBtn.setText(fxOn ? "Bypass" : "Restore");
    masterBypassBtn.setBackground(
        StudioTokens.rippleRect(
            getContext(),
            fxOn ? p.bgElevated : p.accentFilm,
            10,
            fxOn ? p.borderHairline : p.accentFilm,
            1f));
    masterBypassBtn.setTextColor(fxOn ? p.textPrimary : p.accentOnDark);

    for (int i = 0; i < 3; i++) {
      boolean sel = i == activeSubTab;
      subTabs[i].setTextColor(sel ? p.accentFilm : p.textMuted);
      subTabs[i].setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
    }

    page.removeAllViews();
    if (activeSubTab == 0) {
      buildGlassPage(cfg, lensIdx, apF, shape);
    } else if (activeSubTab == 1) {
      buildDepthMistPage(cfg, depthOn, tiltOn, mist);
    } else {
      buildRelightPage(cfg, relight);
    }
  }

  private void buildGlassPage(Object cfg, int lensIdx, float apF, int shape) {
    // 10 lenses horizontal strip
    HorizontalScrollView lensScroll = new HorizontalScrollView(getContext());
    lensScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(getContext());
    for (int i = 0; i < LENS_NAMES.length; i++) {
      final int idx = i;
      boolean sel = idx == lensIdx;
      LinearLayout card = new LinearLayout(getContext());
      card.setOrientation(VERTICAL);
      card.setPadding(dp(8), dp(5), dp(8), dp(5));
      card.setBackground(
          StudioTokens.rippleRect(
              getContext(),
              sel ? p.bgSurface : p.bgElevated,
              10,
              sel ? p.accentFilm : p.borderHairline,
              sel ? 1.4f : 1f));
      TextView t1 = label(LENS_NAMES[i], 11, sel ? p.accentFilm : p.textPrimary);
      t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      TextView t2 = label(LENS_SUBTITLES[i], 9, p.textMuted);
      card.addView(t1);
      card.addView(t2);
      card.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjInt(next, "lensIndex", idx);
            HyperionAdapter.setObjBool(next, "lensFxEnabled", true);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(-2, dp(42));
      lp.setMargins(dp(3), 0, dp(3), 0);
      row.addView(card, lp);
    }
    lensScroll.addView(row);
    page.addView(lensScroll, new LayoutParams(-1, -2));

    // Aperture row
    page.addView(sectionTitle("APERTURE"));
    HorizontalScrollView apScroll = new HorizontalScrollView(getContext());
    apScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout apRow = new LinearLayout(getContext());
    for (int i = 0; i < APERTURES.length; i++) {
      final float target = APERTURES[i];
      boolean sel = Math.abs(apF - target) < 0.25f;
      TextView chip = pillButton(APERTURE_LABELS[i], 11, sel);
      chip.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjFloat(next, "apertureF", target);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(-2, dp(32));
      lp.setMargins(dp(2), 0, dp(2), 0);
      apRow.addView(chip, lp);
    }
    apScroll.addView(apRow);
    page.addView(apScroll, new LayoutParams(-1, -2));

    // Bokeh shape row
    page.addView(sectionTitle("BOKEH SHAPE"));
    LinearLayout shRow = new LinearLayout(getContext());
    for (int i = 0; i < SHAPE_NAMES.length; i++) {
      final int sIdx = i;
      TextView chip = pillButton(SHAPE_NAMES[i], 10, sIdx == shape);
      chip.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjInt(next, "bokehShape", sIdx);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(0, dp(32), 1f);
      lp.setMargins(dp(2), 0, dp(2), 0);
      shRow.addView(chip, lp);
    }
    page.addView(shRow, new LayoutParams(-1, -2));

    // LoCA & Diffraction sliders with individual reset
    float loca = HyperionAdapter.getObjFloat(cfg, "locaStrength", 0.45f);
    float diff = HyperionAdapter.getObjFloat(cfg, "diffractionStrength", 0.55f);
    page.addView(
        sliderControl(
            "LoCA Fringing",
            Math.round(loca * 100f),
            100,
            "%",
            45,
            pct -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "locaStrength", pct / 100f);
              scheduleOpticsApply(next);
            }));
    page.addView(
        sliderControl(
            "Diffraction",
            Math.round(diff * 100f),
            100,
            "%",
            55,
            pct -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "diffractionStrength", pct / 100f);
              scheduleOpticsApply(next);
            }));
  }

  private void buildDepthMistPage(Object cfg, boolean depthOn, boolean tiltOn, float mist) {
    int visMode = HyperionAdapter.getObjInt(cfg, "depthVisMode", 0);
    LinearLayout toggles = new LinearLayout(getContext());
    TextView depthBtn = pillButton(depthOn ? "Live Depth: On" : "Live Depth: Off", 11, depthOn);
    depthBtn.setOnClickListener(
        v -> {
          Object next = adapter.getOpticsConfigCopy();
          HyperionAdapter.setObjBool(next, "liveDepthBokeh", !depthOn);
          adapter.applyOpticsConfig(next);
          refresh();
        });
    TextView visBtn = pillButton("Vis: " + VIS_NAMES[Math.max(0, Math.min(4, visMode))], 11, visMode != 0);
    visBtn.setOnClickListener(
        v -> {
          Object next = adapter.getOpticsConfigCopy();
          HyperionAdapter.setObjInt(next, "depthVisMode", (visMode + 1) % VIS_NAMES.length);
          adapter.applyOpticsConfig(next);
          refresh();
        });
    TextView tiltBtn = pillButton(tiltOn ? "Tilt-Shift: On" : "Tilt-Shift: Off", 11, tiltOn);
    tiltBtn.setOnClickListener(
        v -> {
          Object next = adapter.getOpticsConfigCopy();
          HyperionAdapter.setObjBool(next, "tiltShiftEnabled", !tiltOn);
          adapter.applyOpticsConfig(next);
          refresh();
        });
    for (TextView b : new TextView[] {depthBtn, visBtn, tiltBtn}) {
      LayoutParams lp = new LayoutParams(0, dp(34), 1f);
      lp.setMargins(dp(2), dp(2), dp(2), dp(2));
      toggles.addView(b, lp);
    }
    page.addView(toggles);

    float angle = HyperionAdapter.getObjFloat(cfg, "tiltAngleDeg", 0f);
    float tStr = HyperionAdapter.getObjFloat(cfg, "tiltStrength", 0.55f);
    page.addView(
        sliderControl(
            "Tilt Angle",
            Math.round(angle + 45f),
            90,
            "°",
            45,
            v -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "tiltAngleDeg", v - 45f);
              scheduleOpticsApply(next);
            },
            v -> (v - 45) + "°"));
    page.addView(
        sliderControl(
            "Tilt Strength",
            Math.round(tStr * 100f),
            100,
            "%",
            55,
            pct -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "tiltStrength", pct / 100f);
              scheduleOpticsApply(next);
            }));

    page.addView(
        sliderControl(
            "Atmospheric Mist",
            Math.round(mist * 100f),
            100,
            "%",
            0,
            pct -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "mistDensity", pct / 100f);
              scheduleOpticsApply(next);
            }));

    int mistColor = HyperionAdapter.getObjInt(cfg, "mistColorArgb", MIST_COLORS[0]);
    LinearLayout tintRow = new LinearLayout(getContext());
    for (int i = 0; i < MIST_TINTS.length; i++) {
      final int col = MIST_COLORS[i];
      TextView chip = pillButton(MIST_TINTS[i], 10, mistColor == col);
      chip.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjInt(next, "mistColorArgb", col);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(0, dp(30), 1f);
      lp.setMargins(dp(2), dp(2), dp(2), dp(2));
      tintRow.addView(chip, lp);
    }
    page.addView(tintRow);
  }

  private void buildRelightPage(Object cfg, int relightMode) {
    LinearLayout modes = new LinearLayout(getContext());
    for (int i = 0; i < RELIGHT_NAMES.length; i++) {
      final int m = i;
      TextView chip = pillButton(RELIGHT_NAMES[i], 10, m == relightMode);
      chip.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjInt(next, "relightMode", m);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(0, dp(32), 1f);
      lp.setMargins(dp(2), dp(2), dp(2), dp(2));
      modes.addView(chip, lp);
    }
    page.addView(modes);

    float az = HyperionAdapter.getObjFloat(cfg, "relightAzimuthDeg", 35f);
    float el = HyperionAdapter.getObjFloat(cfg, "relightElevationDeg", 42f);
    float pwr = HyperionAdapter.getObjFloat(cfg, "relightIntensity", 0.85f);
    page.addView(
        sliderControl(
            "Key Azimuth",
            Math.round(az + 180f),
            360,
            "°",
            215,
            v -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "relightAzimuthDeg", v - 180f);
              scheduleOpticsApply(next);
            },
            v -> (v - 180) + "°"));
    page.addView(
        sliderControl(
            "Key Elevation",
            Math.round(el - 5f),
            80,
            "°",
            37,
            v -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "relightElevationDeg", v + 5f);
              scheduleOpticsApply(next);
            },
            v -> (v + 5) + "°"));
    page.addView(
        sliderControl(
            "Relight Power",
            Math.round(pwr * 100f),
            150,
            "%",
            85,
            pct -> {
              Object next = adapter.getOpticsConfigCopy();
              HyperionAdapter.setObjFloat(next, "relightIntensity", pct / 100f);
              scheduleOpticsApply(next);
            }));

    int gelCol = HyperionAdapter.getObjInt(cfg, "relightColorArgb", RELIGHT_COLORS[0]);
    LinearLayout gelRow = new LinearLayout(getContext());
    for (int i = 0; i < RELIGHT_GELS.length; i++) {
      final int col = RELIGHT_COLORS[i];
      TextView chip = pillButton(RELIGHT_GELS[i], 10, gelCol == col);
      chip.setOnClickListener(
          v -> {
            Object next = adapter.getOpticsConfigCopy();
            HyperionAdapter.setObjInt(next, "relightColorArgb", col);
            adapter.applyOpticsConfig(next);
            refresh();
          });
      LayoutParams lp = new LayoutParams(0, dp(30), 1f);
      lp.setMargins(dp(2), dp(2), dp(2), dp(2));
      gelRow.addView(chip, lp);
    }
    page.addView(gelRow);

    TextView resetAll = pillButton("Reset All Optics to Clean", 11, false);
    resetAll.setTextColor(p.accentFilm);
    resetAll.setOnClickListener(
        v -> {
          try {
            Class<?> cls = Class.forName("com.s24film.camera.WavefrontOpticsConfig");
            Object clean = cls.getConstructor().newInstance();
            adapter.applyOpticsConfig(clean);
            refresh();
          } catch (Throwable ignored) {
          }
        });
    LayoutParams rLp = new LayoutParams(-1, dp(34));
    rLp.setMargins(dp(2), dp(4), dp(2), 0);
    page.addView(resetAll, rLp);
  }

  private void scheduleOpticsApply(Object cfg) {
    pendingCfg = cfg;
    if (pendingCommit) return;
    pendingCommit = true;
    postOnAnimation(
        () -> {
          pendingCommit = false;
          if (pendingCfg != null) {
            adapter.applyOpticsConfig(pendingCfg);
          }
        });
  }

  private interface IntAction {
    void onValue(int val);
  }

  private interface Formatter {
    String format(int val);
  }

  private View sliderControl(
      String title, int current, int max, String unit, int defVal, IntAction onChange) {
    return sliderControl(title, current, max, unit, defVal, onChange, v -> v + unit);
  }

  private View sliderControl(
      String title,
      int current,
      int max,
      String unit,
      int defVal,
      IntAction onChange,
      Formatter fmt) {
    LinearLayout wrap = new LinearLayout(getContext());
    wrap.setOrientation(VERTICAL);
    wrap.setPadding(dp(2), dp(3), dp(2), dp(1));

    LinearLayout top = new LinearLayout(getContext());
    top.setGravity(Gravity.CENTER_VERTICAL);
    TextView lbl = label(title, 10, p.textSecondary);
    lbl.setGravity(Gravity.START);
    top.addView(lbl, new LayoutParams(0, -2, 1f));

    TextView valView = label(fmt.format(current), 10, p.accentFilm);
    StudioTokens.applyTabular(valView);
    top.addView(valView, new LayoutParams(-2, -2));

    TextView rst = label("Reset", 10, p.textMuted);
    rst.setPadding(dp(10), dp(2), dp(2), dp(2));
    top.addView(rst, new LayoutParams(-2, -2));
    wrap.addView(top);

    SeekBar sb = new SeekBar(getContext());
    sb.setMax(max);
    sb.setProgress(Math.max(0, Math.min(max, current)));
    sb.setProgressTintList(ColorStateList.valueOf(p.accentFilm));
    sb.setThumbTintList(ColorStateList.valueOf(p.accentFilm));
    sb.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
            valView.setText(fmt.format(progress));
            if (fromUser) onChange.onValue(progress);
          }

          @Override
          public void onStartTrackingTouch(SeekBar s) {}

          @Override
          public void onStopTrackingTouch(SeekBar s) {
            onChange.onValue(s.getProgress());
            summaryLabel.post(() -> refresh());
          }
        });
    rst.setOnClickListener(
        v -> {
          sb.setProgress(defVal);
          onChange.onValue(defVal);
          refresh();
        });
    wrap.addView(sb, new LayoutParams(-1, dp(26)));
    return wrap;
  }

  private TextView sectionTitle(String title) {
    TextView t = label(title, 9, p.accentFilm);
    t.setLetterSpacing(0.10f);
    t.setGravity(Gravity.START);
    t.setPadding(dp(2), dp(5), 0, dp(2));
    return t;
  }

  private TextView pillButton(String text, int sp, boolean active) {
    TextView t = label(text, sp, active ? p.accentOnDark : p.textPrimary);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(8), 0, dp(8), 0);
    t.setBackground(
        StudioTokens.rippleRect(
            getContext(),
            active ? p.accentFilm : p.bgElevated,
            9,
            active ? p.accentFilm : p.borderHairline,
            1f));
    return t;
  }

  private TextView label(String text, int sp, int color) {
    TextView t = new TextView(getContext());
    t.setText(text);
    t.setTextSize(sp);
    t.setTextColor(color);
    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return t;
  }

  private int dp(int v) {
    return StudioTokens.dp(getContext(), v);
  }

  /** Lightweight visual preview badge showing lens character & bokeh geometry. */
  private static final class BokehPreviewView extends View {
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int lensIdx = 0;
    private int shape = 0;
    private boolean enabled = true;
    private float apertureF = 2.0f;

    BokehPreviewView(Context ctx) {
      super(ctx);
      StudioTokens.Palette p = StudioTokens.active();
      bg.setStyle(Paint.Style.FILL);
      bg.setColor(p.bgElevated);
      ring.setStyle(Paint.Style.STROKE);
      ring.setStrokeWidth(StudioTokens.dpF(ctx, 1.4f));
      ring.setColor(p.accentMeasure);
      dot.setStyle(Paint.Style.FILL);
      dot.setColor(p.accentFilm);
    }

    void update(int lensIdx, int shape, boolean enabled, float apertureF) {
      this.lensIdx = lensIdx;
      this.shape = shape;
      this.enabled = enabled;
      this.apertureF = apertureF;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
      float cx = getWidth() * 0.5f;
      float cy = getHeight() * 0.5f;
      float r = Math.min(cx, cy) - 2f;
      c.drawCircle(cx, cy, r, bg);
      if (!enabled || lensIdx == 0) {
        ring.setColor(StudioTokens.active().textMuted);
        c.drawCircle(cx, cy, r * 0.65f, ring);
        return;
      }
      ring.setColor(StudioTokens.active().accentMeasure);
      float blurScale = Math.max(0.35f, Math.min(0.88f, 2.2f / Math.max(1.0f, apertureF)));
      float br = r * blurScale;
      if (shape == 4) { // Anamorphic oval
        c.save();
        c.scale(0.62f, 1.0f, cx, cy);
        c.drawCircle(cx, cy, br, ring);
        c.restore();
      } else {
        c.drawCircle(cx, cy, br, ring);
      }
      if (lensIdx == 4) { // Trioplan soap-bubble bright rim
        c.drawCircle(cx, cy, br * 0.85f, ring);
      } else if (lensIdx == 1 || lensIdx == 7) { // Helios / Petzval swirl hint
        c.drawCircle(cx - r * 0.25f, cy - r * 0.25f, r * 0.14f, dot);
        c.drawCircle(cx + r * 0.25f, cy + r * 0.25f, r * 0.14f, dot);
      } else {
        c.drawCircle(cx, cy, r * 0.18f, dot);
      }
    }
  }
}
