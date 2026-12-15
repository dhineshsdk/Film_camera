package studio;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

/**
 * Magix Glass Screen 09: Experimental lab showcasing all 12 calibrated lab techniques
 * (verified against ExperimentalLabConfig.java) with real shooting cues, parameter dials,
 * Try in Photo primary CTA, and fallback to the legacy ExperimentalLabSheet.
 */
public final class GlassExpLabView extends FrameLayout {
  private static final String[] LAB_NAMES = {
    "Off",
    "Trichrome RGB",
    "Double Exp",
    "Slit-Scan",
    "Light Paint",
    "Star Tracker",
    "3D Wigglegram",
    "Split-Diopter",
    "Sabattier",
    "Aerochrome IR",
    "Cross-Process",
    "Light Leaks",
    "Tray Agitation"
  };

  private static final String[] LAB_CUES = {
    "Standard single-frame pipeline without experimental modifications.",
    "Captures 3 monochrome passes and synthesizes physical RGB plates.",
    "Blends base plate & over-exposure using physical photon add or multiply.",
    "Sweeps spatial slice across time for sculptural motion distortion.",
    "Accumulates live peak luminance highlights against dark scenes.",
    "Aligns multi-second night sky frames for pinpoint star trails.",
    "Captures parallax stereo plates for animated lenticular 3D depth.",
    "Splits near diopter and infinity focus across an adjustable optical seam.",
    "Solarizes bright highlight reversals with Mackie edge halos.",
    "Infrared color shift turning foliage magenta and skies deep cyan.",
    "E-6 reversal processed in C-41 chemistry (or inverse) for punchy cross color.",
    "Physical film-gate sprocket leaks with randomized organic emulsion burn.",
    "Simulates rotary vs stand tray developer edge-effect agitation."
  };

  private final Activity activity;
  private final HyperionAdapter adapter;
  private final CameraUiState state;
  private final Runnable onTryInPhoto;
  private final Runnable onClose;

  private Object cfg;
  private LinearLayout rootCol;
  private LinearLayout heroCard;
  private TextView heroTitle;
  private TextView heroCue;
  private LinearLayout heroParamWrap;
  private LinearLayout gridBody;

  public GlassExpLabView(
      Activity activity,
      HyperionAdapter adapter,
      CameraUiState state,
      Runnable onTryInPhoto,
      Runnable onClose) {
    super(activity);
    this.activity = activity;
    this.adapter = adapter;
    this.state = state;
    this.onTryInPhoto = onTryInPhoto;
    this.onClose = onClose;
    this.cfg = adapter.getExpLabConfigCopy();

    setBackgroundColor(GlassTokens.BG_APP);
    buildUi();
    applyInsets();
    refresh();
  }

  private void buildUi() {
    rootCol = new LinearLayout(activity);
    rootCol.setOrientation(LinearLayout.VERTICAL);

    // Header: < Experimental lab | Reset | Legacy ›
    LinearLayout head = row();
    head.setMinimumHeight(dp(52));
    head.setPadding(dp(8), dp(4), dp(10), dp(4));

    FrameLayout back = iconHit(GlassIcons.CHEVRON_LEFT, "Return to finder", GlassTokens.TEXT_PRIMARY);
    back.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
        });
    head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

    TextView title = label("Experimental lab", 18, GlassTokens.TEXT_PRIMARY);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

    TextView resetBtn = label("Reset", 12, GlassTokens.TEXT_SECONDARY);
    resetBtn.setMinimumHeight(dp(48));
    resetBtn.setPadding(dp(10), 0, dp(10), 0);
    resetBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          ensureCfg();
          HyperionAdapter.setObjInt(cfg, "labMode", 0);
          HyperionAdapter.setObjInt(cfg, "superEngineMode", 0);
          pushCfg();
          refresh();
        });
    head.addView(resetBtn);

    TextView legacyBtn = label("Legacy ›", 12, GlassTokens.ACCENT_WARM);
    legacyBtn.setMinimumHeight(dp(48));
    legacyBtn.setPadding(dp(8), 0, dp(6), 0);
    legacyBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
          adapter.openLegacyExpLab();
        });
    head.addView(legacyBtn);
    rootCol.addView(head, new LinearLayout.LayoutParams(-1, -2));

    ScrollView scroll = new ScrollView(activity);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout inner = new LinearLayout(activity);
    inner.setOrientation(LinearLayout.VERTICAL);
    inner.setPadding(dp(12), dp(4), dp(12), dp(16));

    // Active Hero Card
    heroCard = new LinearLayout(activity);
    heroCard.setOrientation(LinearLayout.VERTICAL);
    heroCard.setPadding(dp(14), dp(14), dp(14), dp(14));
    heroTitle = label("Standard", 17, GlassTokens.ACCENT_WARM);
    heroTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    heroTitle.setGravity(Gravity.START);
    heroCard.addView(heroTitle);

    heroCue = label("", 12, GlassTokens.TEXT_SECONDARY);
    heroCue.setGravity(Gravity.START);
    heroCue.setPadding(0, dp(4), 0, dp(8));
    heroCard.addView(heroCue);

    heroParamWrap = new LinearLayout(activity);
    heroParamWrap.setOrientation(LinearLayout.VERTICAL);
    heroCard.addView(heroParamWrap, new LinearLayout.LayoutParams(-1, -2));

    TextView tryCta = label("Try in Photo", 14, GlassTokens.ACCENT_ON_WARM);
    tryCta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tryCta.setBackground(GlassMaterials.warmButton(activity, 24));
    tryCta.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          pushCfg();
          onTryInPhoto.run();
        });
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, dp(48));
    tlp.setMargins(0, dp(8), 0, 0);
    heroCard.addView(tryCta, tlp);
    inner.addView(heroCard, new LinearLayout.LayoutParams(-1, -2));

    TextView gridHead = label("12 LAB PROCESSES", 11, GlassTokens.TEXT_SECONDARY);
    GlassTokens.applyMono(gridHead);
    gridHead.setGravity(Gravity.START);
    gridHead.setPadding(dp(4), dp(14), 0, dp(6));
    if (Build.VERSION.SDK_INT >= 28) gridHead.setAccessibilityHeading(true);
    inner.addView(gridHead);

    gridBody = new LinearLayout(activity);
    gridBody.setOrientation(LinearLayout.VERTICAL);
    inner.addView(gridBody, new LinearLayout.LayoutParams(-1, -2));

    scroll.addView(inner, new FrameLayout.LayoutParams(-1, -2));
    rootCol.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    addView(rootCol, new FrameLayout.LayoutParams(-1, -1));
  }

  public void refresh() {
    ensureCfg();
    heroCard.setBackground(GlassMaterials.glassCard(activity, isSolid()));
    int mode = Math.max(0, Math.min(12, HyperionAdapter.getObjInt(cfg, "labMode", 0)));
    heroTitle.setText(mode == 0 ? "Standard Pipeline (Off)" : LAB_NAMES[mode]);
    heroCue.setText(LAB_CUES[mode]);
    rebuildHeroParam(mode);
    rebuildTechniqueGrid(mode);
  }

  private void rebuildHeroParam(int mode) {
    heroParamWrap.removeAllViews();
    if (mode == 2) {
      addParamSlider("Double exp balance", "doubleExpBalance", 0f, 1f, 0.05f, 0.5f, v -> Math.round(v * 100f) + "%");
    } else if (mode == 7) {
      addParamSlider("Split-diopter blur", "splitDiopterBlur", 0f, 1f, 0.05f, 0.55f, v -> Math.round(v * 100f) + "%");
      addParamSlider("Seam angle", "splitDiopterAngleDeg", -90f, 90f, 5f, 0f, v -> Math.round(v) + "°");
    } else if (mode == 8) {
      addParamSlider("Sabattier threshold", "sabattierThreshold", 0.1f, 0.9f, 0.02f, 0.52f, v -> Math.round(v * 100f) + "%");
    } else if (mode == 9) {
      addParamSlider("Infrared chroma shift", "aerochromeShift", 0f, 1f, 0.05f, 0.85f, v -> Math.round(v * 100f) + "%");
    } else if (mode == 10) {
      addParamSlider("Cross-process strength", "crossProcessStrength", 0f, 1f, 0.05f, 0.8f, v -> Math.round(v * 100f) + "%");
    } else if (mode == 11) {
      addParamSlider("Light leak intensity", "lightLeakIntensity", 0f, 1f, 0.05f, 0.65f, v -> Math.round(v * 100f) + "%");
    } else if (mode == 6) {
      addParamSlider("Wiggle parallax", "wiggleParallaxPx", 4f, 28f, 1f, 14f, v -> Math.round(v) + " px");
    } else if (mode == 12) {
      addParamSlider("Agitation edge strength", "trayAgitationProgress", 0f, 1f, 0.05f, 0.5f, v -> Math.round(v * 100f) + "%");
    }
  }

  private void addParamSlider(
      String title, String field, float min, float max, float step, float defVal, FloatFmt fmt) {
    float cur = HyperionAdapter.getObjFloat(cfg, field, defVal);
    LinearLayout top = row();
    TextView l = label(title, 12, GlassTokens.TEXT_PRIMARY);
    l.setGravity(Gravity.START);
    top.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView rv = label(fmt.fmt(cur), 12, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(rv);
    top.addView(rv);
    heroParamWrap.addView(top);

    GlassRulerSeekBar ruler = new GlassRulerSeekBar(activity);
    ruler.configure(min, max, step, defVal, cur);
    ruler.setOnValueChangeListener(
        (v, dragging) -> {
          HyperionAdapter.setObjFloat(cfg, field, v);
          rv.setText(fmt.fmt(v));
          pushCfg();
        });
    heroParamWrap.addView(ruler, new LinearLayout.LayoutParams(-1, dp(48)));
  }

  private interface FloatFmt {
    String fmt(float v);
  }

  private void rebuildTechniqueGrid(int activeMode) {
    gridBody.removeAllViews();
    for (int i = 1; i <= 12; i += 2) {
      LinearLayout pair = row();
      for (int c = 0; c < 2; c++) {
        int m = i + c;
        if (m > 12) break;
        boolean sel = (m == activeMode);
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackground(
            sel
                ? GlassMaterials.glassCardSelected(activity, isSolid())
                : GlassMaterials.glassCard(activity, isSolid()));
        tile.setMinimumHeight(dp(74));

        LinearLayout tRow = row();
        ImageView iv = new ImageView(activity);
        iv.setImageDrawable(
            GlassIcons.icon(
                activity,
                GlassIcons.FLASK_CONICAL,
                16,
                sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY));
        tRow.addView(iv, new LinearLayout.LayoutParams(dp(18), dp(18)));

        TextView nm = label(LAB_NAMES[m], 13, sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
        nm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nm.setGravity(Gravity.START);
        nm.setPadding(dp(6), 0, 0, 0);
        tRow.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
        tile.addView(tRow);

        TextView desc = label(LAB_CUES[m], 11, GlassTokens.TEXT_SECONDARY);
        desc.setGravity(Gravity.START);
        desc.setMaxLines(2);
        desc.setPadding(0, dp(6), 0, 0);
        tile.addView(desc);

        tile.setOnClickListener(
            v -> {
              GlassHaptics.selectionTick(v);
              ensureCfg();
              int target = (HyperionAdapter.getObjInt(cfg, "labMode", 0) == m) ? 0 : m;
              HyperionAdapter.setObjInt(cfg, "labMode", target);
              pushCfg();
              refresh();
            });

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.setMargins(c == 0 ? 0 : dp(4), dp(4), c == 0 ? dp(4) : 0, dp(4));
        pair.addView(tile, tlp);
      }
      gridBody.addView(pair, new LinearLayout.LayoutParams(-1, -2));
    }
  }

  private void ensureCfg() {
    if (cfg == null) cfg = adapter.getExpLabConfigCopy();
  }

  private void pushCfg() {
    if (cfg != null) adapter.applyExpLabConfig(cfg);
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
          rootCol.setPadding(0, top, 0, bot);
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
