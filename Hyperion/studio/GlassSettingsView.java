package studio;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.Consumer;

/**
 * Magix Glass Screen 12: Settings with Finder | Capture | Feedback tabs,
 * live Preview shutter feedback test, reversible 3-way UI mode selector
 * (Magix Glass / Studio 8.0 Hybrid / Studio 7.8 Classic), and direct entry
 * to Diagnostics (Forge X-Ray, Test Series) & all Legacy Hyperion settings.
 */
public final class GlassSettingsView extends FrameLayout {
  private static final String[] TABS = {"Finder", "Capture", "Feedback"};

  private final Activity activity;
  private final HyperionAdapter adapter;
  private final CameraUiState state;
  private final Runnable onMaterialChanged;
  private final Runnable onFinderPrefChanged;
  private final Consumer<String> onOpenSheet;
  private final Runnable onClose;

  private int activeTab = 0;
  private LinearLayout rootCol;
  private LinearLayout tabRow;
  private LinearLayout listBody;
  private TextView feedbackHint;

  public GlassSettingsView(
      Activity activity,
      HyperionAdapter adapter,
      CameraUiState state,
      Runnable onMaterialChanged,
      Runnable onFinderPrefChanged,
      Consumer<String> onOpenSheet,
      Runnable onClose) {
    super(activity);
    this.activity = activity;
    this.adapter = adapter;
    this.state = state;
    this.onMaterialChanged = onMaterialChanged;
    this.onFinderPrefChanged = onFinderPrefChanged;
    this.onOpenSheet = onOpenSheet;
    this.onClose = onClose;

    setBackgroundColor(GlassTokens.BG_APP);
    buildUi();
    applyInsets();
    refresh();
  }

  private void buildUi() {
    rootCol = new LinearLayout(activity);
    rootCol.setOrientation(LinearLayout.VERTICAL);

    // Header: < Settings
    LinearLayout head = row();
    head.setMinimumHeight(dp(52));
    head.setPadding(dp(8), dp(4), dp(12), dp(4));

    FrameLayout back = iconHit(GlassIcons.CHEVRON_LEFT, "Return to finder", GlassTokens.TEXT_PRIMARY);
    back.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
        });
    head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

    TextView title = label("Settings", 18, GlassTokens.TEXT_PRIMARY);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
    rootCol.addView(head, new LinearLayout.LayoutParams(-1, -2));

    // 3 Tabs: Finder | Capture | Feedback
    tabRow = row();
    tabRow.setPadding(dp(12), dp(4), dp(12), dp(8));
    rootCol.addView(tabRow, new LinearLayout.LayoutParams(-1, -2));

    ScrollView scroll = new ScrollView(activity);
    scroll.setVerticalScrollBarEnabled(false);
    listBody = new LinearLayout(activity);
    listBody.setOrientation(LinearLayout.VERTICAL);
    listBody.setPadding(dp(12), dp(4), dp(12), dp(24));
    scroll.addView(listBody, new FrameLayout.LayoutParams(-1, -2));
    rootCol.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

    addView(rootCol, new FrameLayout.LayoutParams(-1, -1));
  }

  public void refresh() {
    rebuildTabs();
    rebuildBody();
  }

  private void rebuildTabs() {
    tabRow.removeAllViews();
    for (int i = 0; i < TABS.length; i++) {
      final int idx = i;
      boolean sel = (idx == activeTab);
      TextView tab = GlassModeSheets.choiceChip(activity, TABS[i], sel);
      tab.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            activeTab = idx;
            refresh();
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
      lp.setMargins(i == 0 ? 0 : dp(4), 0, i == 2 ? 0 : dp(4), 0);
      tabRow.addView(tab, lp);
    }
  }

  private void rebuildBody() {
    listBody.removeAllViews();
    LinearLayout sectionCard = new LinearLayout(activity);
    sectionCard.setOrientation(LinearLayout.VERTICAL);
    sectionCard.setPadding(dp(14), dp(6), dp(14), dp(6));
    sectionCard.setBackground(GlassMaterials.glassCard(activity, isSolid()));

    if (activeTab == 0) {
      sectionCard.addView(
          switchRow("Grid", adapter.isGridEnabled(), on -> adapter.setGridEnabled(on)));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Show meter",
              GlassTokens.isShowMeter(activity),
              on -> {
                GlassTokens.setShowMeter(activity, on);
                onFinderPrefChanged.run();
              }));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Left handed",
              StudioTokens.isLeftHanded(activity),
              on -> {
                StudioTokens.setLeftHanded(activity, on);
                onFinderPrefChanged.run();
              }));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Reduce glass",
              GlassTokens.isReduceGlass(activity),
              on -> {
                GlassTokens.setReduceGlass(activity, on);
                onMaterialChanged.run();
                refresh();
              }));
      sectionCard.addView(divider());
      sectionCard.addView(
          navRow(
              "Photo ratio",
              GlassTokens.RATIO_LABELS[GlassTokens.getGuideRatio(activity)],
              v -> onOpenSheet.accept("Ratio")));
      sectionCard.addView(divider());
      sectionCard.addView(
          navRow("All screens", "12 ›", v -> onOpenSheet.accept("Modes")));
    } else if (activeTab == 1) {
      sectionCard.addView(
          navRow(
              "Output format",
              state.saveDng ? "JPEG + RAW (DNG)" : "JPEG only",
              v -> {
                adapter.clickQuiet("btn_save_raw");
                postDelayed(this::refresh, 80L);
              }));
      sectionCard.addView(divider());
      String[] tLabels = {"Off", "3 s", "10 s", "3× Int"};
      String tVal =
          state.timerMode >= 0 && state.timerMode < tLabels.length ? tLabels[state.timerMode] : "Off";
      sectionCard.addView(
          navRow(
              "Shutter timer",
              tVal,
              v -> {
                adapter.clickQuiet("btn_top_timer");
                postDelayed(this::refresh, 80L);
              }));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Live depth bokeh",
              adapter.isLiveDepthBokeh(),
              on -> adapter.setLiveDepthBokeh(on)));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Cinema zebra",
              adapter.isCinemaZebra(),
              on -> adapter.setCinemaZebra(on)));
      sectionCard.addView(divider());
      sectionCard.addView(switchRow("Adaptive exposure & JPEG · Auto Photo",
          GlassTokens.prefs(activity).getBoolean(StillWorker.PREF,true),
          on -> GlassTokens.prefs(activity).edit().putBoolean(StillWorker.PREF,on).apply()));
      sectionCard.addView(divider());
      sectionCard.addView(switchRow("Auto HDR · backlit stills (~2 s)",
          GlassTokens.prefs(activity).getBoolean(FilmHdr.PREF,true),
          on -> GlassTokens.prefs(activity).edit().putBoolean(FilmHdr.PREF,on).apply()));
      sectionCard.addView(divider());
      boolean cropOn = GlassTokens.isCustomJpegCropVerified(activity);
      sectionCard.addView(
          switchRow(
              "Custom JPEG crop (1:1, 4:5, 2:3)",
              cropOn,
              on -> {
                GlassTokens.setCustomJpegCropVerified(activity, on);
                refresh();
              }));
      TextView cropNote =
          label(
              cropOn
                  ? "Enabled: 1:1, 4:5, and 2:3 crop JPEG in background; RAW stays uncropped."
                  : "Guide-only offline default until verified on S24+ hardware.",
              11,
              GlassTokens.TEXT_SECONDARY);
      cropNote.setGravity(Gravity.START);
      cropNote.setPadding(0, 0, 0, dp(8));
      sectionCard.addView(cropNote);
    } else {
      boolean sysOn = GlassHaptics.isSystemHapticsOnFresh(activity);
      sectionCard.addView(
          switchRow(
              "Haptics",
              GlassTokens.isHapticsEnabled(activity),
              on -> {
                GlassTokens.setHapticsEnabled(activity, on);
                refresh();
              }));
      sectionCard.addView(divider());
      sectionCard.addView(
          switchRow(
              "Reduce motion",
              GlassTokens.isReduceMotion(activity),
              on -> {
                GlassTokens.setReduceMotion(activity, on);
                refresh();
              }));
      sectionCard.addView(divider());

      TextView previewBtn = label("Preview shutter feedback", 14, GlassTokens.ACCENT_WARM);
      previewBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      previewBtn.setMinimumHeight(dp(48));
      previewBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      previewBtn.setOnClickListener(
          v -> {
            boolean fired = GlassHaptics.previewShutterFeedback(v);
            if (feedbackHint != null) {
              feedbackHint.setText(
                  fired
                      ? "Triggered firm shutter pulse (suppressed automatically while recording)."
                      : "Blocked: turn on both Android System Touch Feedback and Magix Haptics.");
            }
          });
      sectionCard.addView(previewBtn, new LinearLayout.LayoutParams(-1, dp(48)));

      feedbackHint =
          label(
              sysOn
                  ? "System touch vibration: On · Suppressed automatically during video & exposure."
                  : "System touch vibration: Off in Android Settings.",
              11,
              sysOn ? GlassTokens.TEXT_SECONDARY : GlassTokens.ACCENT_RECORD);
      feedbackHint.setGravity(Gravity.START);
      feedbackHint.setPadding(0, 0, 0, dp(8));
      sectionCard.addView(feedbackHint);
    }

    listBody.addView(sectionCard, new LinearLayout.LayoutParams(-1, -2));

    // Reversible 3-Way UI Mode Selector
    listBody.addView(sectionHeader("INTERFACE THEME (REVERSIBLE)"));
    LinearLayout uiCard = new LinearLayout(activity);
    uiCard.setOrientation(LinearLayout.HORIZONTAL);
    uiCard.setPadding(dp(8), dp(8), dp(8), dp(8));
    uiCard.setBackground(GlassMaterials.glassCard(activity, isSolid()));
    int curUi = GlassTokens.getUiMode(activity);
    String[] uiLabels = {"Classic 7.8", "8.0 Hybrid", "Magix Glass"};
    for (int m = 0; m < 3; m++) {
      final int modeVal = m;
      boolean sel = (m == curUi);
      TextView chip = GlassModeSheets.choiceChip(activity, uiLabels[m], sel);
      chip.setOnClickListener(
          v -> {
            if (modeVal == GlassTokens.getUiMode(activity)) return;
            GlassHaptics.selectionTick(v);
            GlassTokens.setUiMode(activity, modeVal);
            activity.recreate();
          });
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(48), 1f);
      clp.setMargins(dp(3), 0, dp(3), 0);
      uiCard.addView(chip, clp);
    }
    listBody.addView(uiCard, new LinearLayout.LayoutParams(-1, -2));

    // Advanced, Creative Decks & Legacy Settings
    listBody.addView(sectionHeader("ADVANCED TOOLS & DIAGNOSTICS"));
    LinearLayout advCard = new LinearLayout(activity);
    advCard.setOrientation(LinearLayout.VERTICAL);
    advCard.setPadding(dp(14), dp(4), dp(14), dp(4));
    advCard.setBackground(GlassMaterials.glassCard(activity, isSolid()));

    advCard.addView(
        navRow(
            "Director deck",
            "ND · Scopes ›",
            v -> {
              onClose.run();
              adapter.openDirectorDeck();
            }));
    advCard.addView(divider());
    advCard.addView(
        navRow(
            "Film recipes",
            "Presets ›",
            v -> {
              onClose.run();
              adapter.openLegacyQuick("btn_quick_recipes");
            }));
    advCard.addView(divider());
    advCard.addView(
        navRow(
            "Split stock compare",
            "2× / 4× ›",
            v -> {
              onClose.run();
              adapter.openLegacyQuick("btn_quick_split");
            }));
    advCard.addView(divider());
    advCard.addView(
        navRow(
            "Diagnostics, Calibration & Legacy Settings",
            "All ›",
            v -> {
              onClose.run();
              adapter.openLegacySettings();
            }));
    listBody.addView(advCard, new LinearLayout.LayoutParams(-1, -2));
  }

  private LinearLayout switchRow(String title, boolean initial, Consumer<Boolean> cb) {
    LinearLayout line = row();
    line.setMinimumHeight(dp(50));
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
          line.setStateDescription(st[0] ? "On" : "Off");
        };
    track.addView(knob);
    render.run();
    line.addView(track, new LinearLayout.LayoutParams(dp(35), dp(21)));
    line.setOnClickListener(
        v -> {
          st[0] = !st[0];
          GlassHaptics.selectionTick(v);
          render.run();
          cb.accept(st[0]);
        });
    return line;
  }

  private LinearLayout navRow(String title, String val, View.OnClickListener click) {
    LinearLayout line = row();
    line.setMinimumHeight(dp(50));
    TextView t = label(title, 14, GlassTokens.TEXT_PRIMARY);
    t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView r = label(val, 12, GlassTokens.ACCENT_WARM);
    r.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    line.addView(r);
    line.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          click.onClick(v);
        });
    return line;
  }

  private TextView sectionHeader(String txt) {
    TextView tv = label(txt, 11, GlassTokens.TEXT_SECONDARY);
    GlassTokens.applyMono(tv);
    tv.setGravity(Gravity.START);
    tv.setPadding(dp(4), dp(16), 0, dp(6));
    if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    return tv;
  }

  private View divider() {
    View v = new View(activity);
    v.setBackgroundColor(GlassTokens.DIVIDER);
    v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
    return v;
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
