package studio;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

/**
 * Magix Glass Screen 08: Dedicated Optics Workspace preserving live camera preview
 * in the upper window while offering smoked-glass tabs (Lens | Iris | Depth | Light | Mist | Detail),
 * Master Bypass/Restore, per-section resets, and Return to finder CTA.
 * Mutates only WavefrontOpticsConfig fields verified in WavefrontOpticsConfig.java;
 * never modifies native optical processing algorithms.
 */
public final class GlassOpticsView extends FrameLayout {
  private static final String[] TABS = {"Lens", "Iris", "Depth", "Light", "Mist", "Detail"};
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
  private static final String[] SHAPE_NAMES = {"Iris", "Circle", "Heart", "Star", "Anamorphic"};
  private static final String[] VIS_NAMES = {"Off", "Turbo", "Inferno", "Gray", "Contours"};
  private static final String[] RELIGHT_NAMES = {"Off", "Key", "Rim", "Blinds", "Window"};

  private final Activity activity;
  private final HyperionAdapter adapter;
  private final CameraUiState state;
  private final Runnable onClose;

  private int activeTab = 0;
  private Object cfg;

  private LinearLayout topBar;
  private TextView bypassBtn;
  private TextView previewPill;
  private LinearLayout sheetCard;
  private LinearLayout tabRow;
  private LinearLayout controlsBody;
  private int topInsetPx = 0;
  private int bottomInsetPx = 0;

  public GlassOpticsView(
      Activity activity, HyperionAdapter adapter, CameraUiState state, Runnable onClose) {
    super(activity);
    this.activity = activity;
    this.adapter = adapter;
    this.state = state;
    this.onClose = onClose;
    this.cfg = adapter.getOpticsConfigCopy();

    setBackgroundColor(Color.TRANSPARENT);
    buildUi();
    applyInsets();
    refresh();
  }

  private void buildUi() {
    // 1. Top floating Glass header over transparent live camera preview band
    topBar = row();
    topBar.setPadding(dp(10), dp(8), dp(12), dp(8));

    FrameLayout back = iconHit(GlassIcons.CHEVRON_LEFT, "Return to finder", GlassTokens.TEXT_PRIMARY);
    back.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
        });
    topBar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

    TextView title = label("Optics", 18, GlassTokens.TEXT_PRIMARY);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    title.setShadowLayer(4f, 0f, 1.5f, 0xBB000000);
    if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

    bypassBtn = label("Bypass", 12, GlassTokens.TEXT_PRIMARY);
    bypassBtn.setPadding(dp(14), 0, dp(14), 0);
    bypassBtn.setMinimumHeight(dp(40));
    bypassBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          ensureCfg();
          boolean enabled = HyperionAdapter.getObjBool(cfg, "lensFxEnabled", true);
          HyperionAdapter.setObjBool(cfg, "lensFxEnabled", !enabled);
          pushCfg();
          refresh();
        });
    topBar.addView(bypassBtn, new LinearLayout.LayoutParams(-2, dp(40)));
    addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    // Floating lens preview badge above bottom sheet
    previewPill = label("Helios 44-2 · f/2.0", 12, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(previewPill);
    previewPill.setPadding(dp(14), dp(7), dp(14), dp(7));
    previewPill.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
          adapter.openLegacyOptics();
        });
    FrameLayout.LayoutParams plp =
        new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    plp.bottomMargin = dp(430);
    addView(previewPill, plp);

    // 2. Bottom smoked-glass Optics drawer (~55% height, keeping live camera clear above)
    sheetCard = new LinearLayout(activity);
    sheetCard.setOrientation(LinearLayout.VERTICAL);
    sheetCard.setPadding(dp(12), dp(10), dp(12), dp(12));
    sheetCard.setClickable(true);

    HorizontalScrollView tabScroll = new HorizontalScrollView(activity);
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabRow = row();
    tabScroll.addView(tabRow);
    sheetCard.addView(tabScroll, new LinearLayout.LayoutParams(-1, -2));

    ScrollView bodyScroll = new ScrollView(activity);
    bodyScroll.setVerticalScrollBarEnabled(false);
    controlsBody = new LinearLayout(activity);
    controlsBody.setOrientation(LinearLayout.VERTICAL);
    controlsBody.setPadding(0, dp(8), 0, dp(8));
    bodyScroll.addView(controlsBody, new FrameLayout.LayoutParams(-1, -2));
    sheetCard.addView(bodyScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

    // Footer: Reset tab + Legacy + Return to finder CTA
    LinearLayout footRow = row();
    footRow.setPadding(0, dp(6), 0, 0);
    TextView resetBtn = label("Reset section", 12, GlassTokens.TEXT_SECONDARY);
    resetBtn.setMinimumHeight(dp(48));
    resetBtn.setPadding(dp(12), 0, dp(12), 0);
    resetBtn.setBackground(GlassMaterials.glassPill(activity, 20, isSolid()));
    resetBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          resetActiveSection();
        });
    footRow.addView(resetBtn, new LinearLayout.LayoutParams(-2, dp(48)));

    TextView returnBtn = label("Return to finder", 14, GlassTokens.ACCENT_ON_WARM);
    returnBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    returnBtn.setBackground(GlassMaterials.warmButton(activity, 24));
    returnBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
        });
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dp(48), 1f);
    rlp.setMargins(dp(8), 0, 0, 0);
    footRow.addView(returnBtn, rlp);
    sheetCard.addView(footRow, new LinearLayout.LayoutParams(-1, -2));

    FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, dp(416), Gravity.BOTTOM);
    slp.setMargins(dp(8), 0, dp(8), dp(8));
    addView(sheetCard, slp);
  }

  public void refresh() {
    ensureCfg();
    boolean solid = isSolid();
    sheetCard.setBackground(GlassMaterials.glassSheet(activity, solid));
    previewPill.setBackground(GlassMaterials.glassPill(activity, 22, solid));

    boolean enabled = HyperionAdapter.getObjBool(cfg, "lensFxEnabled", true);
    int lensIdx = Math.max(0, Math.min(LENS_NAMES.length - 1, HyperionAdapter.getObjInt(cfg, "lensIndex", 0)));
    float apF = HyperionAdapter.getObjFloat(cfg, "apertureF", 2.0f);

    bypassBtn.setText(enabled ? "Bypass" : "Bypassed · Restore");
    bypassBtn.setTextColor(enabled ? GlassTokens.TEXT_PRIMARY : GlassTokens.ACCENT_RECORD);
    bypassBtn.setBackground(
        enabled ? GlassMaterials.glassPill(activity, 20, solid) : GlassMaterials.dangerButton(activity, 20));

    previewPill.setText(
        enabled
            ? String.format(Locale.US, "%s · f/%.1f", LENS_NAMES[lensIdx], apF)
            : "Optics Bypassed · Original");
    previewPill.setTextColor(enabled ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_SECONDARY);

    rebuildTabs();
    rebuildTabBody();
  }

  private void rebuildTabs() {
    tabRow.removeAllViews();
    for (int i = 0; i < TABS.length; i++) {
      final int idx = i;
      boolean sel = (idx == activeTab);
      TextView tab = GlassModeSheets.choiceChip(activity, TABS[i], sel);
      tab.setMinimumHeight(dp(40));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
      lp.setMargins(0, 0, dp(6), 0);
      tab.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            activeTab = idx;
            refresh();
          });
      tabRow.addView(tab, lp);
    }
  }

  private void rebuildTabBody() {
    controlsBody.removeAllViews();
    if (activeTab == 0) {
      int curLens = HyperionAdapter.getObjInt(cfg, "lensIndex", 0);
      HorizontalScrollView hs = new HorizontalScrollView(activity);
      hs.setHorizontalScrollBarEnabled(false);
      LinearLayout cards = row();
      for (int i = 0; i < LENS_NAMES.length; i++) {
        final int idx = i;
        boolean sel = (idx == curLens);
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setMinimumWidth(dp(126));
        card.setBackground(
            sel
                ? GlassMaterials.glassCardSelected(activity, isSolid())
                : GlassMaterials.glassCard(activity, isSolid()));
        TextView n = label(LENS_NAMES[i], 13, sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        n.setGravity(Gravity.START);
        TextView s = label(LENS_SUBTITLES[i], 11, GlassTokens.TEXT_SECONDARY);
        s.setGravity(Gravity.START);
        card.addView(n);
        card.addView(s);
        card.setOnClickListener(
            v -> {
              GlassHaptics.selectionTick(v);
              HyperionAdapter.setObjInt(cfg, "lensIndex", idx);
              HyperionAdapter.setObjBool(cfg, "lensFxEnabled", idx != 0 || HyperionAdapter.getObjBool(cfg, "lensFxEnabled", true));
              pushCfg();
              refresh();
            });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(68));
        clp.setMargins(0, 0, dp(8), dp(6));
        cards.addView(card, clp);
      }
      hs.addView(cards);
      controlsBody.addView(hs, new LinearLayout.LayoutParams(-1, -2));

      addSliderRow(
          "Aperture",
          "apertureF",
          0.95f,
          8.0f,
          0.05f,
          2.0f,
          v -> String.format(Locale.US, "f/%.2f", v));
    } else if (activeTab == 1) {
      addChoiceStrip("Diaphragm shape", "bokehShape", SHAPE_NAMES);
      addSliderRow(
          "Aperture",
          "apertureF",
          0.95f,
          16.0f,
          0.05f,
          2.0f,
          v -> String.format(Locale.US, "f/%.2f", v));
      addSliderRow(
          "Diffraction starburst",
          "diffractionStrength",
          0f,
          1f,
          0.02f,
          0.55f,
          v -> Math.round(v * 100f) + "%");
    } else if (activeTab == 2) {
      addSwitchRow(
          "Live depth bokeh",
          "liveDepthBokeh",
          HyperionAdapter.getObjBool(cfg, "liveDepthBokeh", false));
      addChoiceStrip("Depth map view", "depthVisMode", VIS_NAMES);
      addSwitchRow(
          "Tilt-Shift plane",
          "tiltShiftEnabled",
          HyperionAdapter.getObjBool(cfg, "tiltShiftEnabled", false));
      addSliderRow(
          "Tilt strength",
          "tiltStrength",
          0f,
          1f,
          0.02f,
          0.55f,
          v -> Math.round(v * 100f) + "%");
      addSliderRow(
          "Tilt angle",
          "tiltAngleDeg",
          -45f,
          45f,
          1f,
          0f,
          v -> Math.round(v) + "°");
      addSliderRow(
          "Focus plane center",
          "tiltCenter",
          0.1f,
          0.9f,
          0.02f,
          0.5f,
          v -> Math.round(v * 100f) + "%");
    } else if (activeTab == 3) {
      addChoiceStrip("Studio relight", "relightMode", RELIGHT_NAMES);
      addSliderRow(
          "Relight intensity",
          "relightIntensity",
          0f,
          1.5f,
          0.05f,
          0.85f,
          v -> Math.round(v * 100f) + "%");
      addSliderRow(
          "Light azimuth",
          "relightAzimuthDeg",
          -180f,
          180f,
          5f,
          35f,
          v -> Math.round(v) + "°");
      addSliderRow(
          "Light elevation",
          "relightElevationDeg",
          5f,
          85f,
          2f,
          42f,
          v -> Math.round(v) + "°");
    } else if (activeTab == 4) {
      addSliderRow(
          "Atmosphere mist density",
          "mistDensity",
          0f,
          1f,
          0.02f,
          0f,
          v -> Math.round(v * 100f) + "%");
      addSliderRow(
          "Mist depth start",
          "mistStart",
          0f,
          0.9f,
          0.02f,
          0.25f,
          v -> Math.round(v * 100f) + "%");
    } else {
      addSliderRow(
          "Chromatic LoCA",
          "locaStrength",
          0f,
          1f,
          0.02f,
          0.45f,
          v -> Math.round(v * 100f) + "%");
      addSliderRow(
          "Diffraction micro-contrast",
          "diffractionStrength",
          0f,
          1f,
          0.02f,
          0.55f,
          v -> Math.round(v * 100f) + "%");
    }
  }

  private void resetActiveSection() {
    ensureCfg();
    if (activeTab == 0) {
      HyperionAdapter.setObjInt(cfg, "lensIndex", 0);
      HyperionAdapter.setObjBool(cfg, "lensFxEnabled", true);
    } else if (activeTab == 1) {
      HyperionAdapter.setObjFloat(cfg, "apertureF", 2.0f);
      HyperionAdapter.setObjInt(cfg, "bokehShape", 0);
    } else if (activeTab == 2) {
      HyperionAdapter.setObjBool(cfg, "liveDepthBokeh", false);
      HyperionAdapter.setObjInt(cfg, "depthVisMode", 0);
      HyperionAdapter.setObjBool(cfg, "tiltShiftEnabled", false);
      HyperionAdapter.setObjFloat(cfg, "tiltAngleDeg", 0f);
      HyperionAdapter.setObjFloat(cfg, "tiltStrength", 0.55f);
      HyperionAdapter.setObjFloat(cfg, "tiltCenter", 0.5f);
    } else if (activeTab == 3) {
      HyperionAdapter.setObjInt(cfg, "relightMode", 0);
      HyperionAdapter.setObjFloat(cfg, "relightIntensity", 0.85f);
      HyperionAdapter.setObjFloat(cfg, "relightAzimuthDeg", 35f);
      HyperionAdapter.setObjFloat(cfg, "relightElevationDeg", 42f);
    } else if (activeTab == 4) {
      HyperionAdapter.setObjFloat(cfg, "mistDensity", 0f);
      HyperionAdapter.setObjFloat(cfg, "mistStart", 0.25f);
    } else {
      HyperionAdapter.setObjFloat(cfg, "locaStrength", 0.45f);
      HyperionAdapter.setObjFloat(cfg, "diffractionStrength", 0.55f);
    }
    pushCfg();
    refresh();
  }

  private void addChoiceStrip(String title, String field, String[] labels) {
    TextView th = label(title, 12, GlassTokens.TEXT_SECONDARY);
    th.setGravity(Gravity.START);
    th.setPadding(dp(2), dp(6), 0, dp(4));
    controlsBody.addView(th);

    int cur = HyperionAdapter.getObjInt(cfg, field, 0);
    HorizontalScrollView hs = new HorizontalScrollView(activity);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout r = row();
    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      TextView chip = GlassModeSheets.choiceChip(activity, labels[i], cur == idx);
      chip.setMinimumHeight(dp(44));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
      lp.setMargins(0, 0, dp(6), 0);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            HyperionAdapter.setObjInt(cfg, field, idx);
            pushCfg();
            refresh();
          });
      r.addView(chip, lp);
    }
    hs.addView(r);
    controlsBody.addView(hs, new LinearLayout.LayoutParams(-1, -2));
  }

  private void addSwitchRow(String title, String field, boolean initial) {
    LinearLayout line = row();
    line.setMinimumHeight(dp(48));
    TextView t = label(title, 14, GlassTokens.TEXT_PRIMARY);
    t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

    final boolean[] st = {initial};
    FrameLayout track = new FrameLayout(activity);
    View knob = new View(activity);
    Runnable render =
        () -> {
          GradientDrawable tr = new GradientDrawable();
          tr.setCornerRadius(dp(15));
          tr.setColor(st[0] ? GlassTokens.ACCENT_WARM : 0x30FFFFFF);
          track.setBackground(tr);
          GradientDrawable kb = new GradientDrawable();
          kb.setShape(GradientDrawable.OVAL);
          kb.setColor(st[0] ? 0xFF312416 : 0xFFFFFFFF);
          knob.setBackground(kb);
          FrameLayout.LayoutParams klp =
              new FrameLayout.LayoutParams(
                  dp(15), dp(15), (st[0] ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
          klp.setMargins(dp(3), 0, dp(3), 0);
          knob.setLayoutParams(klp);
        };
    track.addView(knob);
    render.run();
    line.addView(track, new LinearLayout.LayoutParams(dp(35), dp(21)));
    line.setOnClickListener(
        v -> {
          st[0] = !st[0];
          GlassHaptics.selectionTick(v);
          render.run();
          HyperionAdapter.setObjBool(cfg, field, st[0]);
          pushCfg();
        });
    controlsBody.addView(line, new LinearLayout.LayoutParams(-1, dp(48)));
  }

  private interface FloatFmt {
    String fmt(float v);
  }

  private void addSliderRow(
      String title, String field, float min, float max, float step, float defVal, FloatFmt fmt) {
    float cur = HyperionAdapter.getObjFloat(cfg, field, defVal);
    LinearLayout top = row();
    top.setPadding(0, dp(6), 0, 0);
    TextView lbl = label(title, 13, GlassTokens.TEXT_PRIMARY);
    lbl.setGravity(Gravity.START);
    top.addView(lbl, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView valView = label(fmt.fmt(cur), 12, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(valView);
    top.addView(valView);
    controlsBody.addView(top);

    GlassRulerSeekBar ruler = new GlassRulerSeekBar(activity);
    ruler.configure(min, max, step, defVal, cur);
    ruler.setOnValueChangeListener(
        (v, dragging) -> {
          HyperionAdapter.setObjFloat(cfg, field, v);
          valView.setText(fmt.fmt(v));
          pushCfg();
          if ("apertureF".equals(field)) {
            int li = Math.max(0, Math.min(LENS_NAMES.length - 1, HyperionAdapter.getObjInt(cfg, "lensIndex", 0)));
            previewPill.setText(String.format(Locale.US, "%s · f/%.1f", LENS_NAMES[li], v));
          }
        });
    controlsBody.addView(ruler, new LinearLayout.LayoutParams(-1, dp(48)));
  }

  private void ensureCfg() {
    if (cfg == null) cfg = adapter.getOpticsConfigCopy();
  }

  private void pushCfg() {
    if (cfg != null) adapter.applyOpticsConfig(cfg);
  }

  private boolean isSolid() {
    return GlassTokens.isReduceGlass(activity) || state.thermalStage >= 3;
  }

  private void applyInsets() {
    setOnApplyWindowInsetsListener(
        (v, insets) -> {
          int top = 0;
          int bot = 0;
          if (Build.VERSION.SDK_INT >= 30) {
            top =
                insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout())
                    .top;
            bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
          }
          if (top == 0) top = dp(24);
          topInsetPx = top;
          bottomInsetPx = bot;
          FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
          tlp.topMargin = topInsetPx;
          topBar.setLayoutParams(tlp);

          FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) sheetCard.getLayoutParams();
          slp.bottomMargin = bottomInsetPx + dp(8);
          sheetCard.setLayoutParams(slp);

          FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) previewPill.getLayoutParams();
          plp.bottomMargin = bottomInsetPx + dp(432);
          previewPill.setLayoutParams(plp);
          return insets;
        });
    requestApplyInsets();
  }

  private FrameLayout iconHit(int iconKind, String desc, int color) {
    FrameLayout wrap = new FrameLayout(activity);
    wrap.setMinimumWidth(dp(48));
    wrap.setMinimumHeight(dp(48));
    wrap.setContentDescription(desc);
    ImageView iv = new ImageView(activity);
    iv.setImageDrawable(GlassIcons.icon(activity, iconKind, 20, color));
    wrap.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
    return wrap;
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(activity);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private TextView label(String txt, int sp, int col) {
    TextView t = new TextView(activity);
    t.setText(txt);
    t.setTextSize(sp);
    t.setTextColor(col);
    t.setGravity(Gravity.CENTER);
    return t;
  }

  private int dp(int v) {
    return GlassTokens.dp(activity, v);
  }
}
