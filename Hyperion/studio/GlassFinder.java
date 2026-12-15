package studio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.List;
import java.util.Locale;

/**
 * Magix Glass native Photo Finder matching docs/glass/prototype.html, All screens.png,
 * and Controls.png, wired exclusively to real Hyperion engine state and single-owner actions.
 * Preserves Studio 8.0 Hybrid and Studio 7.8 Classic behind GlassTokens.getUiMode().
 */
public final class GlassFinder {
  private static final int POLL_MS = 180;
  private static final String[] MODE_LABELS = {
    "Photo", "Portrait", "Compute", "XPan", "Pro", "Cinema"
  };
  private static final String[] LENS_BASE = {".6", "1", "2", "3", "5"};
  private static final boolean[] LENS_IS_CROP = {false, false, true, false, true};

  private final Activity activity;
  private final HyperionAdapter adapter;
  private final CameraUiState state = new CameraUiState();
  private final StudioCatalog catalog;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final DecelerateInterpolator easeOut = new DecelerateInterpolator(1.6f);

  private FrameLayout overlayRoot;
  private GlassRatioGuideView ratioGuide;
  private LinearLayout topContainer;
  private LinearLayout topBar;
  private LinearLayout cleanTopBar;
  private LinearLayout telemetryBar;
  private LinearLayout safetyRow;
  private LinearLayout toolsCapsule;
  private LinearLayout lensRow;
  private LinearLayout lensPillRail;
  private HorizontalScrollView modeScroll;
  private LinearLayout modeRow;
  private LinearLayout dockRow;

  // Top controls
  private FrameLayout settingsWrap;
  private FrameLayout filmPillWrap;
  private LinearLayout filmPill;
  private final View[] filmSwatches = new View[3];
  private TextView filmPillText;
  private FrameLayout ratioPillWrap;
  private TextView ratioPillText;
  private FrameLayout quickWrap;
  private TextView cleanTitlePill;

  // Telemetry & safety
  private TextView telLeft;
  private TextView telRight;
  private TextView thermalChip;
  private TextView lockChip;
  private TextView warningChip;
  private TextView noticeToast;

  // Lens rail & mode rail
  private final FrameLayout[] lensCells = new FrameLayout[5];
  private final TextView[] lensTexts = new TextView[5];
  private final TextView[] modeTexts = new TextView[6];
  private final View[] modeLines = new View[6];

  // Dock
  private FrameLayout thumbWrap;
  private ImageView thumbView;
  private View thumbPendingBorder;
  private GlassShutterView shutterView;
  private FrameLayout flipWrap;
  private Bitmap lastThumb;

  // Floating mode context pill strip
  private HorizontalScrollView contextScroll;
  private LinearLayout contextRow;
  private final String[] manualTabHolder = {"ISO"};
  private int lastBuiltCtxMode = -1;
  private int preXpanGate = 0;
  private boolean inXpanAutoGate = false;
  private long recordStartMs = 0L;
  private int lastCapturedRollFrame = -1;
  private long lastCaptureTriggerMs = 0L;
  private int lastCaptureRatioIdx = 0;

  // Sheet overlay
  private View sheetScrim;
  private LinearLayout sheetCard;
  private ScrollView sheetScroll;
  private LinearLayout sheetBody;
  private String activeSheet = "";

  // Full-screen Glass overlay host (Screens 07, 08, 09, 12)
  private FrameLayout pageHost;
  private String activePage = ""; // "", "FilmLib", "Optics", "ExpLab", "Settings"
  private Runnable pageRefresher;
  private int alternateLook = -1;
  private boolean isLandscape = false;

  // State & lifecycle
  private boolean installed = false;
  private boolean resumed = false;
  private boolean cleanMode = false;
  private boolean lastReduceGlass = false;
  private boolean lastOpaque;
  private int displayedRatio = -1;
  private String contextKey = "";
  private int topInsetPx = 0;
  private int bottomInsetPx = 0;
  private OnBackInvokedCallback backCallback;
  private boolean backRegistered = false;

  private final Runnable hideNoticeTask =
      () -> {
        if (noticeToast != null) noticeToast.setVisibility(View.GONE);
      };

  private final Runnable pollTask =
      new Runnable() {
        @Override
        public void run() {
          if (!resumed || activity.isDestroyed()) return;
          tick();
          main.postDelayed(this, POLL_MS);
        }
      };

  public GlassFinder(Activity activity) {
    this.activity = activity;
    this.adapter = new HyperionAdapter(activity);
    this.catalog = new StudioCatalog(activity);
  }

  public void install() {
    if (installed) return;
    View root = adapter.v("root_layout");
    if (!(root instanceof ViewGroup)) return;
    ViewGroup rootGroup = (ViewGroup) root;

    installed = true;
    resumed = true;
    lastReduceGlass = GlassTokens.isReduceGlass(activity);
    state.resetReadinessOnResume(SystemClock.uptimeMillis());

    buildUi(rootGroup);
    applyInsets(rootGroup);
    syncRatioToEngine(GlassTokens.getGuideRatio(activity), false);

    catalog.loadAsync(
        stocks -> {
          if (!activity.isDestroyed()) {
            refreshStockViews();
            if ("Film".equals(activeSheet)) rebuildSheet();
          }
        });

    tick();
    main.removeCallbacks(pollTask);
    main.postDelayed(pollTask, POLL_MS);
  }

  public void onResume() {
    if (!installed) return;
    resumed = true;
    state.resetReadinessOnResume(SystemClock.uptimeMillis());
    tick();
    main.removeCallbacks(pollTask);
    main.postDelayed(pollTask, POLL_MS);
  }

  public void onPause() {
    resumed = false;
    main.removeCallbacks(pollTask);
    main.removeCallbacks(hideNoticeTask);
    if (state.originalCompareActive) {
      state.originalCompareActive = false;
      adapter.endOriginalCompare();
    }
    unregisterBackCallback();
  }

  public void onDestroy() {
    resumed = false;
    main.removeCallbacks(pollTask);
    main.removeCallbacks(hideNoticeTask);
    unregisterBackCallback();
  }

  private void buildUi(ViewGroup rootGroup) {
    overlayRoot = new FrameLayout(activity);
    overlayRoot.setClipChildren(false);
    overlayRoot.setClipToPadding(false);

    int insertIdx = rootGroup.getChildCount();
    View bottomBar = adapter.v("bottom_bar");
    if (bottomBar != null) {
      int bi = rootGroup.indexOfChild(bottomBar);
      if (bi >= 0) insertIdx = bi + 1;
    }
    if (rootGroup instanceof RelativeLayout) {
      rootGroup.addView(overlayRoot, insertIdx, new RelativeLayout.LayoutParams(-1, -1));
    } else {
      rootGroup.addView(overlayRoot, insertIdx, new ViewGroup.LayoutParams(-1, -1));
    }

    // Preserve SurfaceView, FocusTapListener, FocusReticleView & all existing modal sheets
    setVisible(adapter.v("top_bar"), View.INVISIBLE);
    setVisible(adapter.v("hud_status_row"), View.INVISIBLE);
    setVisible(adapter.v("bottom_bar"), View.INVISIBLE);
    setVisible(adapter.v("strip_stocks"), View.GONE);
    hideLegacyFloatingStatus("tv_shutter_status");
    hideLegacyFloatingStatus("warn_bar");

    // 1. Ratio guide & grid overlay (non-blocking pass-through)
    ratioGuide = new GlassRatioGuideView(activity);
    overlayRoot.addView(ratioGuide, new FrameLayout.LayoutParams(-1, -1));

    // 2. Top chrome (top bar, clean bar, telemetry row, safety/thermal row)
    buildTopChrome();

    // 3. Right floating glass tools capsule (Optics, Exposure, Clean)
    buildToolsCapsule();

    // 3b. Floating contextual pill bar for Portrait/Compute/XPan/Pro/Cinema
    buildContextBar();

    // 4. Bottom finder controls (Lens row, Mode row, Dock)
    buildLensRow();
    buildModeRow();
    buildDockRow();

    // 5. Modal glass bottom sheet container
    buildSheetContainer();

    // 6. Full-screen Studio/Settings overlay host (07 Film Lib, 08 Optics, 09 Exp Lab, 12 Settings)
    pageHost = new FrameLayout(activity);
    pageHost.setVisibility(View.GONE);
    pageHost.setClickable(true);
    overlayRoot.addView(pageHost, new FrameLayout.LayoutParams(-1, -1));

    // 7. Glass toast notice (always on top)
    buildNoticePill();

    overlayRoot.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or2, ob) -> {
          boolean land = (r - l) > (b - t);
          if (land != isLandscape) {
            isLandscape = land;
            applyResponsiveLayout();
          }
        });

    applyAllMaterialStyles();
    refreshModeUi(state.cameraMode);
    refreshCleanAndSheetVisibility();
  }

  private void hideLegacyFloatingStatus(String id) {
    View v = adapter.v(id);
    if (v != null) {
      v.setScaleX(0f);
      v.setScaleY(0f);
    }
  }

  private void buildTopChrome() {
    topContainer = col();
    topContainer.setPadding(dp(10), dp(4), dp(10), 0);

    // Standard Top Bar: Settings | Film Pill | Ratio Pill | Quick Controls
    topBar = row();
    topBar.setMinimumHeight(dp(48));

    settingsWrap = circleTouchBtn(GlassIcons.SETTINGS_2, "Settings");
    settingsWrap.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openPage("Settings");
        });
    topBar.addView(settingsWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));

    // Film Pill (tap -> Film sheet, hold -> Original compare)
    filmPillWrap = new FrameLayout(activity);
    filmPillWrap.setMinimumHeight(dp(48));
    filmPill = row();
    filmPill.setGravity(Gravity.CENTER);
    filmPill.setPadding(dp(12), 0, dp(11), 0);

    LinearLayout swWrap = row();
    swWrap.setClipToOutline(true);
    swWrap.setOutlineProvider(roundRectOutline(dp(4)));
    for (int i = 0; i < 3; i++) {
      View sw = new View(activity);
      sw.setBackgroundColor(i == 0 ? 0xFFF4CE86 : (i == 1 ? 0xFFE48255 : 0xFF85BDB4));
      filmSwatches[i] = sw;
      swWrap.addView(sw, new LinearLayout.LayoutParams(dp(7), dp(14)));
    }
    filmPill.addView(swWrap, new LinearLayout.LayoutParams(dp(21), dp(14)));

    filmPillText = label("Portra 400", 12, GlassTokens.TEXT_PRIMARY);
    filmPillText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    filmPillText.setPadding(dp(7), 0, dp(5), 0);
    filmPillText.setMaxLines(1);
    filmPillText.setMaxWidth(dp(106));
    filmPillText.setEllipsize(TextUtils.TruncateAt.END);
    filmPill.addView(filmPillText);

    ImageView chev = new ImageView(activity);
    chev.setImageDrawable(GlassIcons.icon(activity, GlassIcons.CHEVRON_DOWN, 15, GlassTokens.TEXT_PRIMARY));
    filmPill.addView(chev, new LinearLayout.LayoutParams(dp(15), dp(15)));

    filmPillWrap.addView(filmPill, new FrameLayout.LayoutParams(-2, dp(36), Gravity.CENTER));
    filmPillWrap.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openSheet("Film");
        });
    filmPillWrap.setOnTouchListener(
        new View.OnTouchListener() {
          private boolean held = false;
          private final Runnable startHold =
              () -> {
                held = true;
                state.originalCompareActive = true;
                adapter.beginOriginalCompare();
                showNotice("Original · RAW bypass");
                GlassHaptics.selectionTick(filmPillWrap);
              };

          @Override
          public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
              held = false;
              main.postDelayed(startHold, 350L);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
              main.removeCallbacks(startHold);
              if (held) {
                state.originalCompareActive = false;
                adapter.endOriginalCompare();
                showNotice("Film restored");
                return true;
              }
            }
            return false;
          }
        });
    filmPillWrap.setContentDescription("Active film stock. Tap to choose, hold for original.");

    LinearLayout topCenter = row();
    topCenter.setGravity(Gravity.CENTER);
    topCenter.addView(filmPillWrap, new LinearLayout.LayoutParams(-2, dp(48)));

    // Ratio Pill
    ratioPillWrap = new FrameLayout(activity);
    ratioPillWrap.setMinimumHeight(dp(48));
    ratioPillText = label("3:4", 12, GlassTokens.TEXT_PRIMARY);
    ratioPillText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    ratioPillText.setPadding(dp(13), 0, dp(13), 0);
    ratioPillText.setGravity(Gravity.CENTER);
    ratioPillWrap.addView(ratioPillText, new FrameLayout.LayoutParams(-2, dp(36), Gravity.CENTER));
    ratioPillWrap.setContentDescription("Frame aspect ratio");
    ratioPillWrap.setOnClickListener(
        v -> {
          if (state.recording) {
            GlassHaptics.warning(v);
            showNotice("Ratio locked while recording");
            return;
          }
          GlassHaptics.selectionTick(v);
          openSheet("Ratio");
        });
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, dp(48));
    rlp.setMargins(dp(4), 0, 0, 0);
    topCenter.addView(ratioPillWrap, rlp);

    topBar.addView(topCenter, new LinearLayout.LayoutParams(0, dp(48), 1f));

    quickWrap = circleTouchBtn(GlassIcons.SLIDERS_HORIZONTAL, "Quick controls");
    quickWrap.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openSheet("Quick");
        });
    topBar.addView(quickWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));
    topContainer.addView(topBar, new LinearLayout.LayoutParams(-1, dp(48)));

    // Clean-mode top bar (Minimize + Clean / Rec pill)
    cleanTopBar = row();
    cleanTopBar.setMinimumHeight(dp(48));
    cleanTopBar.setVisibility(View.GONE);
    FrameLayout exitCleanBtn = circleTouchBtn(GlassIcons.MINIMIZE_2, "Exit clean view");
    exitCleanBtn.setOnClickListener(
        v -> {
          if (state.recording) return;
          GlassHaptics.selectionTick(v);
          cleanMode = false;
          refreshCleanAndSheetVisibility();
          if (activeSheet.isEmpty() && activePage.isEmpty()) unregisterBackCallback();
        });
    cleanTopBar.addView(exitCleanBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout cleanMid = new FrameLayout(activity);
    cleanTitlePill = label("Clean", 12, GlassTokens.TEXT_PRIMARY);
    cleanTitlePill.setPadding(dp(14), 0, dp(14), 0);
    cleanTitlePill.setGravity(Gravity.CENTER);
    cleanMid.addView(cleanTitlePill, new FrameLayout.LayoutParams(-2, dp(36), Gravity.CENTER));
    cleanTopBar.addView(cleanMid, new LinearLayout.LayoutParams(0, dp(48), 1f));
    cleanTopBar.addView(new View(activity), new LinearLayout.LayoutParams(dp(48), dp(48)));
    topContainer.addView(cleanTopBar, new LinearLayout.LayoutParams(-1, dp(48)));

    // Telemetry Bar (y ~ 85 dp): real sensor speed, ISO, EI | format, EV
    telemetryBar = row();
    telemetryBar.setPadding(dp(7), dp(2), dp(7), dp(2));
    telLeft = label("", 11, GlassTokens.TEXT_PRIMARY);
    GlassTokens.applyMono(telLeft);
    telLeft.setShadowLayer(4f, 0f, 1.5f, 0xCC000000);
    telLeft.setGravity(Gravity.START);
    telemetryBar.addView(telLeft, new LinearLayout.LayoutParams(0, -2, 1f));

    telRight = label("", 11, GlassTokens.TEXT_PRIMARY);
    GlassTokens.applyMono(telRight);
    telRight.setShadowLayer(4f, 0f, 1.5f, 0xCC000000);
    telRight.setGravity(Gravity.END);
    telemetryBar.addView(telRight, new LinearLayout.LayoutParams(-2, -2));
    topContainer.addView(telemetryBar, new LinearLayout.LayoutParams(-1, dp(22)));

    // Always-visible safety / thermal / lock row
    safetyRow = row();
    safetyRow.setGravity(Gravity.CENTER);
    safetyRow.setPadding(0, dp(4), 0, 0);

    thermalChip = chipLabel(GlassTokens.ACCENT_WARM);
    thermalChip.setVisibility(View.GONE);
    safetyRow.addView(thermalChip, marginWrap(4));

    lockChip = chipLabel(GlassTokens.ACCENT_WARM);
    lockChip.setText("AE/AF LOCK  ×");
    lockChip.setVisibility(View.GONE);
    lockChip.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.clearAeAfLock();
        });
    safetyRow.addView(lockChip, marginWrap(4));

    warningChip = chipLabel(GlassTokens.ACCENT_RECORD);
    warningChip.setVisibility(View.GONE);
    safetyRow.addView(warningChip, marginWrap(4));

    topContainer.addView(safetyRow, new LinearLayout.LayoutParams(-1, -2));

    overlayRoot.addView(topContainer, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
  }

  private void buildToolsCapsule() {
    toolsCapsule = col();
    toolsCapsule.setPadding(0, dp(4), 0, dp(4));

    FrameLayout optBtn = iconHit(GlassIcons.APERTURE, "Optics", GlassTokens.TEXT_PRIMARY);
    optBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openPage("Optics");
        });
    toolsCapsule.addView(optBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout evBtn = iconHit(GlassIcons.SUN, "Exposure", GlassTokens.TEXT_PRIMARY);
    evBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openSheet("Exposure");
        });
    toolsCapsule.addView(evBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout clnBtn = iconHit(GlassIcons.MAXIMIZE, "Clean finder", GlassTokens.TEXT_PRIMARY);
    clnBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          cleanMode = true;
          refreshCleanAndSheetVisibility();
          registerBackCallback();
        });
    toolsCapsule.addView(clnBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
    lp.setMargins(0, 0, dp(8), dp(256));
    overlayRoot.addView(toolsCapsule, lp);
  }

  private void buildLensRow() {
    lensRow = row();
    lensRow.setPadding(dp(6), 0, dp(6), 0);

    FrameLayout labBtn = iconHit(GlassIcons.FLASK_CONICAL, "Experimental lab", GlassTokens.TEXT_PRIMARY);
    labBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openPage("ExpLab");
        });
    lensRow.addView(labBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    lensPillRail = row();
    lensPillRail.setPadding(dp(4), 0, dp(4), 0);
    for (int i = 0; i < 5; i++) {
      final int slot = i;
      FrameLayout cell = new FrameLayout(activity);
      cell.setMinimumWidth(dp(40));
      cell.setMinimumHeight(dp(48));
      TextView t = label(LENS_BASE[i], 12, GlassTokens.TEXT_PRIMARY);
      GlassTokens.applyTabular(t);
      t.setGravity(Gravity.CENTER);
      t.setPadding(dp(4), 0, dp(4), 0);
      cell.addView(t, new FrameLayout.LayoutParams(-2, dp(34), Gravity.CENTER));
      if (LENS_IS_CROP[i]) {
        LinearLayout dashes = row();
        dashes.setGravity(Gravity.CENTER);
        for (int d = 0; d < 2; d++) {
          View seg = new View(activity);
          seg.setBackgroundColor(0xAAFFFFFF);
          LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(4), Math.max(1, dp(1)));
          slp.setMargins(dp(1), 0, dp(1), 0);
          dashes.addView(seg, slp);
        }
        FrameLayout.LayoutParams dlp =
            new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dlp.bottomMargin = dp(8);
        cell.addView(dashes, dlp);
      }
      cell.setContentDescription(
          LENS_BASE[i] + (LENS_IS_CROP[i] ? "× crop" : "× optical lens"));
      cell.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            adapter.switchLens(state, slot);
            refreshLensRail();
          });
      cell.setOnLongClickListener(
          v -> {
            String[] ids = {"btn_06x", "btn_1x", "btn_2x", "btn_3x", "btn_5x"};
            return adapter.longClickView(ids[slot]);
          });
      lensCells[i] = cell;
      lensTexts[i] = t;
      lensPillRail.addView(cell, new LinearLayout.LayoutParams(dp(40), dp(44)));
    }

    FrameLayout midWrap = new FrameLayout(activity);
    midWrap.addView(lensPillRail, new FrameLayout.LayoutParams(-2, dp(42), Gravity.CENTER));
    lensRow.addView(midWrap, new LinearLayout.LayoutParams(0, dp(48), 1f));

    FrameLayout gridMenuBtn = iconHit(GlassIcons.LAYOUT_GRID, "All screens", GlassTokens.TEXT_PRIMARY);
    gridMenuBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          openSheet("Modes");
        });
    lensRow.addView(gridMenuBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
    lp.setMargins(0, 0, 0, dp(156));
    overlayRoot.addView(lensRow, lp);
  }

  private void buildModeRow() {
    modeScroll = new HorizontalScrollView(activity);
    modeScroll.setHorizontalScrollBarEnabled(false);
    modeScroll.setFillViewport(true);
    modeRow = row();
    modeRow.setGravity(Gravity.CENTER);
    for (int i = 0; i < MODE_LABELS.length; i++) {
      final int modeIdx = i;
      LinearLayout item = col();
      item.setGravity(Gravity.CENTER);
      item.setMinimumHeight(dp(48));
      item.setPadding(dp(9), 0, dp(9), 0);
      TextView mt = label(MODE_LABELS[i], 12, GlassTokens.TEXT_SECONDARY);
      mt.setSingleLine(true);
      View ul = new View(activity);
      ul.setBackground(roundRectDrawable(GlassTokens.ACCENT_WARM, 3));
      item.addView(mt, new LinearLayout.LayoutParams(-2, -2));
      LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(14), dp(3));
      ulp.setMargins(0, dp(4), 0, 0);
      item.addView(ul, ulp);
      item.setOnClickListener(
          v -> {
            if (state.recording) {
              GlassHaptics.warning(v);
              showNotice("Finish recording before switching mode");
              return;
            }
            GlassHaptics.selectionTick(v);
            switchMode(modeIdx);
          });
      modeTexts[i] = mt;
      modeLines[i] = ul;
      modeRow.addView(item, new LinearLayout.LayoutParams(-2, dp(48)));
    }
    modeScroll.addView(modeRow, new FrameLayout.LayoutParams(-2, dp(48)));

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
    lp.setMargins(0, 0, 0, dp(106));
    overlayRoot.addView(modeScroll, lp);
  }

  private void buildDockRow() {
    dockRow = row();
    dockRow.setPadding(dp(12), 0, dp(12), 0);
    dockRow.setGravity(Gravity.CENTER_VERTICAL);

    thumbWrap = new FrameLayout(activity);
    thumbWrap.setMinimumWidth(dp(48));
    thumbWrap.setMinimumHeight(dp(48));
    FrameLayout thumbInner = new FrameLayout(activity);
    thumbInner.setClipToOutline(true);
    thumbInner.setOutlineProvider(roundRectOutline(dp(14)));
    thumbView = new ImageView(activity);
    thumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumbInner.addView(thumbView, new FrameLayout.LayoutParams(-1, -1));
    View innerStroke = new View(activity);
    GradientDrawable st = new GradientDrawable();
    st.setColor(Color.TRANSPARENT);
    st.setCornerRadius(dp(14));
    st.setStroke(Math.max(1, dp(1)), 0x55FFFFFF);
    innerStroke.setBackground(st);
    thumbInner.addView(innerStroke, new FrameLayout.LayoutParams(-1, -1));
    thumbPendingBorder = new View(activity);
    GradientDrawable pb = new GradientDrawable();
    pb.setColor(Color.TRANSPARENT);
    pb.setCornerRadius(dp(14));
    pb.setStroke(dp(2), GlassTokens.ACCENT_FOCUS);
    thumbPendingBorder.setBackground(pb);
    thumbPendingBorder.setVisibility(View.GONE);
    thumbInner.addView(thumbPendingBorder, new FrameLayout.LayoutParams(-1, -1));

    thumbWrap.addView(thumbInner, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
    thumbWrap.setContentDescription("Gallery");
    thumbWrap.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.openGallery();
        });

    FrameLayout shutterCenter = new FrameLayout(activity);
    shutterView = new GlassShutterView(activity);
    shutterView.setOnClickListener(
        v -> {
          if (state.cameraMode == 5) {
            GlassHaptics.recordToggle(v, !state.recording);
            adapter.toggleVideoRecording();
            return;
          }
          if (!state.isCaptureReady()) {
            GlassHaptics.warning(v);
            String reason = state.getReadinessStatusLabel();
            showNotice(TextUtils.isEmpty(reason) ? "Waiting for live frames…" : reason);
            return;
          }
          lastCaptureTriggerMs = SystemClock.uptimeMillis();
          lastCaptureRatioIdx = GlassTokens.getGuideRatio(activity);
          lastCapturedRollFrame = state.rollFrame;
          if (adapter.triggerShutterQuiet()) {
            GlassHaptics.shutterClick(v);
          } else {
            GlassHaptics.warning(v);
            showNotice("Camera busy");
          }
        });
    shutterCenter.addView(shutterView, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));

    flipWrap = circleTouchBtn(GlassIcons.SWITCH_CAMERA, "Flip camera");
    flipWrap.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          adapter.flipCamera(state);
        });

    layoutDockOrder(shutterCenter);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(84), Gravity.BOTTOM);
    lp.setMargins(0, 0, 0, dp(19));
    overlayRoot.addView(dockRow, lp);
  }

  private void layoutDockOrder(View shutterCenter) {
    dockRow.removeAllViews();
    boolean leftHanded = StudioTokens.isLeftHanded(activity);
    View left = leftHanded ? flipWrap : thumbWrap;
    View right = leftHanded ? thumbWrap : flipWrap;
    dockRow.addView(left, new LinearLayout.LayoutParams(dp(48), dp(48)));
    dockRow.addView(shutterCenter, new LinearLayout.LayoutParams(0, dp(84), 1f));
    dockRow.addView(right, new LinearLayout.LayoutParams(dp(48), dp(48)));
  }

  private void buildNoticePill() {
    noticeToast = label("", 12, GlassTokens.TEXT_PRIMARY);
    noticeToast.setPadding(dp(17), dp(10), dp(17), dp(10));
    noticeToast.setVisibility(View.GONE);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    lp.topMargin = dp(119);
    overlayRoot.addView(noticeToast, lp);
  }

  private void buildSheetContainer() {
    sheetScrim = new View(activity);
    sheetScrim.setBackgroundColor(GlassTokens.SCRIM);
    sheetScrim.setVisibility(View.GONE);
    sheetScrim.setOnClickListener(v -> closeSheet());
    overlayRoot.addView(sheetScrim, new FrameLayout.LayoutParams(-1, -1));

    sheetCard = col();
    sheetCard.setPadding(dp(14), dp(6), dp(14), dp(15));
    sheetCard.setClickable(true);
    sheetCard.setVisibility(View.GONE);

    View handle = new View(activity);
    handle.setBackground(roundRectDrawable(0x55FFFFFF, 4));
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(33), dp(3));
    hlp.setMargins(0, dp(3), 0, dp(6));
    sheetCard.addView(handle, hlp);

    sheetScroll = new ScrollView(activity);
    sheetScroll.setVerticalScrollBarEnabled(false);
    sheetBody = col();
    sheetBody.setGravity(Gravity.START);
    sheetScroll.addView(sheetBody, new FrameLayout.LayoutParams(-1, -2));
    sheetCard.addView(sheetScroll, new LinearLayout.LayoutParams(-1, -2));

    FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
    slp.setMargins(dp(8), 0, dp(8), dp(16));
    overlayRoot.addView(sheetCard, slp);
  }

  private void applyAllMaterialStyles() {
    boolean solid = GlassTokens.isReduceGlass(activity) || state.thermalStage >= 3;
    lastOpaque = solid;
    setCircleBg(settingsWrap, solid);
    setCircleBg(quickWrap, solid);
    setCircleBg(flipWrap, solid);
    setCircleBg((FrameLayout) cleanTopBar.getChildAt(0), solid);
    cleanTitlePill.setBackground(GlassMaterials.glassPill(activity, 25, solid));
    filmPill.setBackground(GlassMaterials.glassPill(activity, 25, solid));
    ratioPillText.setBackground(GlassMaterials.glassPill(activity, 25, solid));
    toolsCapsule.setBackground(GlassMaterials.glassToolsCapsule(activity, solid));
    contextRow.setBackground(GlassMaterials.glassPill(activity, 22, solid));
    lensPillRail.setBackground(GlassMaterials.glassPill(activity, 25, solid));
    noticeToast.setBackground(GlassMaterials.glassPill(activity, 25, solid));
    sheetCard.setBackground(GlassMaterials.glassSheet(activity, solid));
    if (pageRefresher != null) pageRefresher.run();
  }

  private void setCircleBg(FrameLayout wrap, boolean solid) {
    if (wrap == null || wrap.getChildCount() == 0) return;
    wrap.getChildAt(0).setBackground(GlassMaterials.glassCircle(activity, solid));
  }

  private void applyInsets(ViewGroup root) {
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          int top = 0;
          int bot = 0;
          if (Build.VERSION.SDK_INT >= 30) {
            top = insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
            bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
          }
          if (top == 0) top = dp(24);
          topInsetPx = top;
          bottomInsetPx = bot;

          topContainer.setPadding(dp(10), topInsetPx + dp(4), dp(10), 0);

          FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) toolsCapsule.getLayoutParams();
          tLp.bottomMargin = bottomInsetPx + dp(256);
          toolsCapsule.setLayoutParams(tLp);

          FrameLayout.LayoutParams cLp = (FrameLayout.LayoutParams) contextScroll.getLayoutParams();
          cLp.bottomMargin = bottomInsetPx + dp(212);
          contextScroll.setLayoutParams(cLp);

          FrameLayout.LayoutParams lLp = (FrameLayout.LayoutParams) lensRow.getLayoutParams();
          lLp.bottomMargin = bottomInsetPx + dp(156);
          lensRow.setLayoutParams(lLp);

          FrameLayout.LayoutParams mLp = (FrameLayout.LayoutParams) modeScroll.getLayoutParams();
          mLp.bottomMargin = bottomInsetPx + dp(106);
          modeScroll.setLayoutParams(mLp);

          FrameLayout.LayoutParams dLp = (FrameLayout.LayoutParams) dockRow.getLayoutParams();
          dLp.bottomMargin = bottomInsetPx + dp(12);
          dockRow.setLayoutParams(dLp);

          FrameLayout.LayoutParams nLp = (FrameLayout.LayoutParams) noticeToast.getLayoutParams();
          nLp.topMargin = topInsetPx + dp(86);
          noticeToast.setLayoutParams(nLp);

          FrameLayout.LayoutParams sLp = (FrameLayout.LayoutParams) sheetCard.getLayoutParams();
          sLp.bottomMargin = bottomInsetPx + dp(12);
          sheetCard.setLayoutParams(sLp);

          return v.onApplyWindowInsets(insets);
        });
    root.requestApplyInsets();
  }

  private void tick() {
    boolean wasRecording = state.recording;
    int dirty = state.updateFromEngine(adapter, SystemClock.uptimeMillis(), System.nanoTime());

    GlassHaptics.setCameraBusy(state.recording || state.captureInFlight);
    if (!wasRecording && state.recording) {
      recordStartMs = SystemClock.uptimeMillis();
      closeSheet();
      if (!activePage.isEmpty()) closePage();
    } else if (wasRecording && !state.recording) {
      recordStartMs = 0L;
      refreshCleanAndSheetVisibility();
    }

    if (lastCapturedRollFrame >= 0
        && state.rollFrame != lastCapturedRollFrame
        && GlassTokens.isCustomJpegCropVerified(activity)
        && GlassAspectCropper.isCustomCropRatio(lastCaptureRatioIdx)) {
      GlassAspectCropper.scheduleCropIfVerified(
          activity, lastCaptureRatioIdx, lastCaptureTriggerMs);
      lastCapturedRollFrame = -1;
    }

    boolean reduceNow = GlassTokens.isReduceGlass(activity);
    if (reduceNow != lastReduceGlass || (reduceNow || state.thermalStage >= 3) != lastOpaque) {
      lastReduceGlass = reduceNow;
      applyAllMaterialStyles();
    }

    if ((dirty & CameraUiState.DIRTY_STOCK) != 0) {
      refreshStockViews();
    }
    if ((dirty
            & (CameraUiState.DIRTY_TELEMETRY
                | CameraUiState.DIRTY_STOCK
                | CameraUiState.DIRTY_GRADE
                | CameraUiState.DIRTY_CAPTURE))
        != 0) {
      refreshTelemetry();
    }
    if ((dirty & CameraUiState.DIRTY_LENS) != 0) {
      refreshLensRail();
    }
    if ((dirty
            & (CameraUiState.DIRTY_STATUS
                | CameraUiState.DIRTY_THERMAL
                | CameraUiState.DIRTY_CAPTURE))
        != 0) {
      refreshSafetyAndCapture();
    }
    if ((dirty & CameraUiState.DIRTY_MODE) != 0) {
      refreshModeUi(state.cameraMode);
      refreshTelemetry();
    }

    // Mirror ratio pill & guide overlay
    int ratioIdx = GlassTokens.getGuideRatio(activity);
    int shown = state.cameraMode == 3 ? -2 : ratioIdx;
    if (displayedRatio != shown) {
      displayedRatio = shown;
      ratioPillText.setText(shown == -2 ? "65:24" : GlassTokens.RATIO_LABELS[ratioIdx]);
      if (ratioGuide != null) ratioGuide.setGuide(shown == -2 ? 0 : ratioIdx, false);
    }

    if (state.cameraMode != 0 && activePage.isEmpty() && activeSheet.isEmpty()) {
      rebuildContextBar();
    }

    Bitmap bmp = adapter.getGalleryThumbBitmap();
    if (bmp != null && bmp != lastThumb) {
      lastThumb = bmp;
      thumbView.setImageBitmap(bmp);
    }
  }

  private void refreshStockViews() {
    StudioCatalog.Stock s = catalog.findByIndex(state.activeLookIndex);
    String title = shortStockName(s != null ? s.title : state.activeLookName);
    if (!TextUtils.equals(filmPillText.getText(), title)) {
      filmPillText.setText(title);
    }
    if (s != null) {
      filmSwatches[0].setBackgroundColor(s.colors[4]);
      filmSwatches[1].setBackgroundColor(s.colors[1]);
      filmSwatches[2].setBackgroundColor(s.colors[3]);
    }
  }

  private static String shortStockName(String full) {
    if (full == null) return "Portra 400";
    String s = full.replaceFirst("^(Kodak|Fujifilm|Agfa|Ilford) ", "");
    int paren = s.indexOf(" (");
    if (paren > 0) s = s.substring(0, paren);
    return s;
  }

  private void refreshTelemetry() {
    if (state.cameraMode == 3) {
      String spd = HyperionAdapter.formatShutterSpeed(state.shutterNs);
      String iso = state.sensorIso > 0 ? ("ISO " + state.sensorIso) : "ISO —";
      telLeft.setText("XPAN · " + spd + "  " + iso);
      telRight.setText(
          adapter.isTriptychArmed()
              ? ("TRIPTYCH " + adapter.getTriptychCount() + "/3")
              : "30 MP · 65×24");
      return;
    }
    String spd = HyperionAdapter.formatShutterSpeed(state.shutterNs);
    String iso = state.sensorIso > 0 ? ("ISO " + state.sensorIso) : "ISO —";
    String ei = state.effectiveEi > 0 ? ("  EI " + state.effectiveEi) : "";
    telLeft.setText(spd + "   " + iso + ei);

    String fmt = state.cameraMode == 5 ? "VIDEO" : (state.saveDng ? "JPEG+RAW" : "JPEG");
    String evStr =
        Math.abs(state.evStops) < 0.05f
            ? "0 EV"
            : String.format(Locale.US, "%+.1f EV", state.evStops);
    telRight.setText(fmt + "   " + evStr);
  }

  private void refreshLensRail() {
    int slot = state.activeConfirmedLensSlot();
    for (int i = 0; i < 5; i++) {
      boolean active = (i == slot);
      lensTexts[i].setText(active ? (LENS_BASE[i] + "×") : LENS_BASE[i]);
      lensTexts[i].setBackground(active ? GlassMaterials.activePillHighlight(activity) : null);
      lensTexts[i].setTextColor(active ? GlassTokens.TEXT_PRIMARY : GlassTokens.TEXT_SECONDARY);
      if (lensCells[i] != null) lensCells[i].setStateDescription(active ? "Active" : null);
    }
  }

  private void refreshSafetyAndCapture() {
    boolean stats = StudioTokens.isStatsEnabled(activity);
    if (state.thermalStage >= 2 || stats) {
      String[] stages = {"NORM", "WARM", "HOT", "CRYO", "CRIT"};
      String st =
          state.thermalEco
              ? "ECO"
              : stages[Math.max(0, Math.min(stages.length - 1, state.thermalStage))];
      thermalChip.setText(String.format(Locale.US, "%.0f°C %s", state.thermalTempC, st));
      int col = state.thermalStage >= 3 ? GlassTokens.ACCENT_RECORD : GlassTokens.ACCENT_WARM;
      thermalChip.setTextColor(col);
      thermalChip.setVisibility(View.VISIBLE);
    } else {
      thermalChip.setVisibility(View.GONE);
    }

    lockChip.setVisibility(state.aeAfLocked ? View.VISIBLE : View.GONE);

    if (state.rawStalled) {
      warningChip.setText("Reconnecting stream…");
      warningChip.setVisibility(View.VISIBLE);
    } else if (!TextUtils.isEmpty(state.warningText)) {
      warningChip.setText(state.warningText);
      warningChip.setVisibility(View.VISIBLE);
    } else {
      warningChip.setVisibility(View.GONE);
    }

    boolean pending = state.captureInFlight || state.inFlightSaves > 0;
    shutterView.setState(pending, state.isCaptureReady(), state.cameraMode == 5, state.recording);
    thumbPendingBorder.setVisibility(pending ? View.VISIBLE : View.GONE);

    if (state.recording) {
      long sec = recordStartMs > 0L ? Math.max(0L, (SystemClock.uptimeMillis() - recordStartMs) / 1000L) : 0L;
      cleanTitlePill.setText(
          String.format(Locale.US, "● REC  %02d:%02d", sec / 60L, sec % 60L));
      cleanTitlePill.setTextColor(GlassTokens.ACCENT_RECORD);
    } else {
      cleanTitlePill.setText("Clean");
      cleanTitlePill.setTextColor(GlassTokens.TEXT_PRIMARY);
    }
    if (cleanMode || state.recording) {
      refreshCleanAndSheetVisibility();
    }

    if (!TextUtils.isEmpty(state.statusText) && !state.originalCompareActive
        && !state.statusText.startsWith("● REC")) {
      showNotice(state.statusText);
    }
  }

  private void switchMode(int mode) {
    if (mode == 3 && !inXpanAutoGate) {
      preXpanGate = adapter.getCinemaGate();
      inXpanAutoGate = true;
      adapter.setCameraMode(3);
      adapter.setCinemaGate(3);
    } else {
      if (inXpanAutoGate && mode != 3) {
        inXpanAutoGate = false;
        adapter.setCameraMode(mode);
        adapter.setCinemaGate(preXpanGate);
      } else {
        adapter.setCameraMode(mode);
      }
    }
    refreshModeUi(mode);
  }

  private void refreshModeUi(int mode) {
    for (int i = 0; i < 6; i++) {
      boolean active = (i == mode);
      modeTexts[i].setTextColor(active ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_SECONDARY);
      modeTexts[i].setTypeface(
          Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      modeTexts[i].setStateDescription(active ? "Selected mode" : null);
      modeLines[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
    }
    // Keep legacy contextual_mode_bar hidden since GlassFinder renders native Glass .context bar
    View ctxBar = adapter.v("contextual_mode_bar");
    if (ctxBar != null) {
      ctxBar.setVisibility(View.GONE);
    }
    applyToolsCapsuleLayout();
    rebuildContextBar();
    refreshCleanAndSheetVisibility();
  }

  private void refreshCleanAndSheetVisibility() {
    boolean sheetOpen = !activeSheet.isEmpty();
    boolean pageOpen = !activePage.isEmpty();
    boolean hideChrome = cleanMode || state.recording || sheetOpen || pageOpen;

    topBar.setVisibility((cleanMode || state.recording || pageOpen) ? View.GONE : View.VISIBLE);
    cleanTopBar.setVisibility((cleanMode || state.recording) && !pageOpen ? View.VISIBLE : View.GONE);
    telemetryBar.setVisibility(
        (!cleanMode && !state.recording && !pageOpen && GlassTokens.isShowMeter(activity))
            ? View.VISIBLE
            : View.GONE);

    int chromeVis = hideChrome ? View.GONE : View.VISIBLE;
    toolsCapsule.setVisibility(chromeVis);
    contextScroll.setVisibility(
        (!hideChrome && state.cameraMode != 0) ? View.VISIBLE : View.GONE);
    lensRow.setVisibility(chromeVis);
    modeScroll.setVisibility(chromeVis);

    thumbWrap.setVisibility(hideChrome ? View.INVISIBLE : View.VISIBLE);
    flipWrap.setVisibility(hideChrome ? View.INVISIBLE : View.VISIBLE);
    dockRow.setVisibility((sheetOpen || pageOpen) ? View.GONE : View.VISIBLE);
  }

  private void buildContextBar() {
    contextScroll = new HorizontalScrollView(activity);
    contextScroll.setHorizontalScrollBarEnabled(false);
    contextRow = row();
    contextRow.setPadding(dp(6), dp(2), dp(6), dp(2));
    contextScroll.addView(contextRow, new FrameLayout.LayoutParams(-2, dp(42)));
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    lp.setMargins(dp(12), 0, dp(12), dp(212));
    overlayRoot.addView(contextScroll, lp);
  }

  private void rebuildContextBar() {
    if (contextRow == null) return;
    int m = state.cameraMode;
    // Retain the actual controls (and any touch in progress) between telemetry ticks.
    String key = switch (m) {
      case 1 -> adapter.getOpticsApertureF()+":"+adapter.getOpticsRelightMode()+":"+adapter.isLiveDepthBokeh();
      case 2 -> adapter.getStackChoice()+":"+adapter.getSuperEngineMode()+":"+adapter.isLightningArmed()+":"+adapter.getZslScrubOffsetBack();
      case 3 -> state.cinemaGate+":"+adapter.getTriptychCount()+":"+adapter.isTriptychArmed();
      case 4 -> adapter.getManualIso()+":"+adapter.getManualShutterNs()+":"+adapter.isAutoSceneWb()+":"+adapter.getManualWbKelvin()+":"+state.evStops+":"+adapter.isManualFocusActive()+":"+(adapter.isManualFocusActive()?adapter.getLastFocusDiopters():0);
      case 5 -> adapter.getVideoRes()+":"+adapter.getVideoFps()+":"+adapter.getVideoAngle()+":"+adapter.getVideoRangeMode()+":"+(adapter.getFocusMarkA()>=0||adapter.getFocusMarkB()>=0)+":"+state.recording;
      default -> "";
    };
    if (lastBuiltCtxMode == m && contextKey.equals(key)) return;
    contextKey = key;
    lastBuiltCtxMode = m;
    contextRow.removeAllViews();
    if (m == 1) {
      // Portrait: f/2.0 v | Light: Off v
      float f = adapter.getOpticsApertureF();
      String fTxt = f < 1f ? "f/0.95 ▾" : String.format(Locale.US, "f/%.1f ▾", f);
      addContextChip(fTxt, true, () -> openSheet("Aperture"));
      String[] rel = {"Off", "Key", "Rim", "Blinds", "Window"};
      int rm = adapter.getOpticsRelightMode();
      String rTxt = "Light: " + (rm >= 0 && rm < rel.length ? rel[rm] : "Off") + " ▾";
      addContextChip(rTxt, rm != 0, () -> openSheet("Light"));
      if (adapter.isLiveDepthBokeh()) {
        addContextChip("Depth", true, () -> openSheet("Aperture"));
      }
    } else if (m == 2) {
      // Compute: Program pill + ZSL pill + Busy indicator
      String[] stackNames = {"Single", "Burst", "HDR 3", "2s", "4s", "8s", "Trails"};
      int st = adapter.getStackChoice();
      int sup = adapter.getSuperEngineMode();
      String label =
          sup == 1
              ? "50MP"
              : (sup == 2
                  ? "Macro"
                  : (adapter.isLightningArmed()
                      ? "Spike"
                      : stackNames[Math.max(0, Math.min(stackNames.length - 1, st))]));
      addContextChip("Program: " + label + " ▾", st != 0 || sup != 0, () -> openSheet("Program"));
      int zsl = adapter.getZslScrubOffsetBack();
      addContextChip(zsl < 0 ? ("ZSL " + zsl + "f") : "ZSL", zsl < 0, () -> openSheet("Program"));
    } else if (m == 3) {
      // XPan: 65:24 | 30MP Sweep | Triptych
      addContextChip("65:24", state.cinemaGate == 3, () -> openSheet("Panorama"));
      addContextChip("30MP Sweep", false, () -> adapter.clickXpanBar(1));
      addContextChip(
          "Triptych " + adapter.getTriptychCount() + "/3",
          adapter.isTriptychArmed(),
          () -> openSheet("Panorama"));
    } else if (m == 4) {
      // Pro: ISO | S | WB | EV | MF
      int iso = adapter.getManualIso();
      addContextChip(
          iso > 0 ? ("ISO " + iso) : "ISO Auto",
          iso > 0,
          () -> {
            manualTabHolder[0] = "ISO";
            openSheet("Manual");
          });
      long mNs = adapter.getManualShutterNs();
      addContextChip(
          mNs > 0 ? ("S " + HyperionAdapter.formatShutterSpeed(mNs)) : "S Auto",
          mNs > 0,
          () -> {
            manualTabHolder[0] = "Shutter";
            openSheet("Manual");
          });
      int wb = adapter.isAutoSceneWb() ? 0 : adapter.getManualWbKelvin();
      addContextChip(
          wb > 0 ? (wb + "K") : "WB Auto",
          wb > 0,
          () -> {
            manualTabHolder[0] = "WB";
            openSheet("Manual");
          });
      addContextChip(
          Math.abs(state.evStops) < 0.05f ? "EV 0" : String.format(Locale.US, "EV %+.1f", state.evStops),
          Math.abs(state.evStops) >= 0.05f,
          () -> {
            manualTabHolder[0] = "EV";
            openSheet("Manual");
          });
      boolean mf = adapter.isManualFocusActive();
      float d = adapter.getLastFocusDiopters();
      String mfTxt = !mf ? "AF" : (d < 0.08f ? "MF ∞" : String.format(Locale.US, "MF %.1fm", 1f / d));
      addContextChip(
          mfTxt,
          mf,
          () -> {
            manualTabHolder[0] = "MF";
            openSheet("Manual");
          });
    } else if (m == 5) {
      // Cinema: Res/FPS/Angle | Range | Focus A/B | Snap while recording
      String[] rn = {"1080p", "1440p", "OG", "4K"};
      int r = adapter.getVideoRes();
      String rLbl = rn[Math.max(0, Math.min(rn.length - 1, r))];
      addContextChip(
          rLbl + " · " + adapter.getVideoFps() + "p · " + Math.round(adapter.getVideoAngle()) + "°",
          true,
          () -> openSheet("Video"));
      String[] rg = {"SDR", "HLG", "LogC4"};
      int rm = adapter.getVideoRangeMode();
      addContextChip(
          rg[Math.max(0, Math.min(rg.length - 1, rm))],
          rm != 0,
          () -> openSheet("Video"));
      boolean abReady = adapter.getFocusMarkA() >= 0f || adapter.getFocusMarkB() >= 0f;
      addContextChip("Focus A↔B", abReady, () -> openSheet("FocusAB"));
      if (state.recording) {
        addContextChip("Snap", true, () -> adapter.captureVideoSnap());
      }
    }
  }

  private void addContextChip(String txt, boolean highlight, Runnable action) {
    TextView chip =
        label(txt, 12, highlight ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
    chip.setTypeface(Typeface.create("sans-serif-medium", highlight ? Typeface.BOLD : Typeface.NORMAL));
    chip.setSingleLine(true);
    chip.setMinimumHeight(dp(40));
    chip.setPadding(dp(11), 0, dp(11), 0);
    if (highlight) {
      chip.setBackground(GlassMaterials.activePillHighlight(activity));
    }
    chip.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          action.run();
        });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(38));
    lp.setMargins(dp(2), 0, dp(2), 0);
    contextRow.addView(chip, lp);
  }

  private void applyToolsCapsuleLayout() {
    if (toolsCapsule == null) return;
    boolean horizontal = isLandscape || state.cameraMode == 3;
    toolsCapsule.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) toolsCapsule.getLayoutParams();
    if (isLandscape) {
      lp.gravity = Gravity.TOP | Gravity.END;
      lp.setMargins(0, topInsetPx + dp(58), dp(12), 0);
    } else if (state.cameraMode == 3) {
      lp.gravity = Gravity.TOP | Gravity.END;
      lp.setMargins(0, topInsetPx + dp(78), dp(10), 0);
    } else {
      lp.gravity = Gravity.BOTTOM | Gravity.END;
      lp.setMargins(0, 0, dp(8), bottomInsetPx + dp(256));
    }
    toolsCapsule.setLayoutParams(lp);
  }

  private void applyResponsiveLayout() {
    applyToolsCapsuleLayout();
    FrameLayout.LayoutParams lLp = (FrameLayout.LayoutParams) lensRow.getLayoutParams();
    FrameLayout.LayoutParams mLp = (FrameLayout.LayoutParams) modeScroll.getLayoutParams();
    FrameLayout.LayoutParams dLp = (FrameLayout.LayoutParams) dockRow.getLayoutParams();
    FrameLayout.LayoutParams cLp = (FrameLayout.LayoutParams) contextScroll.getLayoutParams();
    if (isLandscape) {
      dockRow.setOrientation(LinearLayout.VERTICAL);
      dLp.width = dp(88);
      dLp.height = -1;
      dLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
      dLp.setMargins(0, topInsetPx + dp(50), dp(10), bottomInsetPx + dp(12));
      lLp.width = -1;
      lLp.gravity = Gravity.BOTTOM;
      lLp.setMargins(dp(8), 0, dp(104), bottomInsetPx + dp(56));
      mLp.width = -1;
      mLp.gravity = Gravity.BOTTOM;
      mLp.setMargins(dp(8), 0, dp(104), bottomInsetPx + dp(8));
      cLp.bottomMargin = bottomInsetPx + dp(108);
    } else {
      dockRow.setOrientation(LinearLayout.HORIZONTAL);
      dLp.width = -1;
      dLp.height = dp(84);
      dLp.gravity = Gravity.BOTTOM;
      dLp.setMargins(0, 0, 0, bottomInsetPx + dp(12));
      lLp.width = -1;
      lLp.gravity = Gravity.BOTTOM;
      lLp.setMargins(0, 0, 0, bottomInsetPx + dp(156));
      mLp.width = -1;
      mLp.gravity = Gravity.BOTTOM;
      mLp.setMargins(0, 0, 0, bottomInsetPx + dp(106));
      cLp.bottomMargin = bottomInsetPx + dp(212);
    }
    dockRow.setLayoutParams(dLp);
    lensRow.setLayoutParams(lLp);
    modeScroll.setLayoutParams(mLp);
    contextScroll.setLayoutParams(cLp);
  }

  private void showNotice(String msg) {
    if (TextUtils.isEmpty(msg)) return;
    noticeToast.setText(msg);
    noticeToast.setVisibility(View.VISIBLE);
    main.removeCallbacks(hideNoticeTask);
    main.postDelayed(hideNoticeTask, 1500L);
  }

  // --- Glass Modal Sheets (Ratio, Film, Quick, Exposure, Modes) ---

  private void openSheet(String name) {
    activeSheet = name;
    rebuildSheet();
    sheetScrim.setVisibility(View.VISIBLE);
    sheetCard.setVisibility(View.VISIBLE);
    int dur = GlassTokens.durationTray(activity);
    if (dur > 0) {
      sheetCard.setTranslationY(dp(12));
      sheetCard.setAlpha(0f);
      sheetCard
          .animate()
          .translationY(0f)
          .alpha(1f)
          .setDuration(dur)
          .setInterpolator(easeOut)
          .start();
    } else {
      sheetCard.setTranslationY(0f);
      sheetCard.setAlpha(1f);
    }
    refreshCleanAndSheetVisibility();
    registerBackCallback();
  }

  private void closeSheet() {
    if (activeSheet.isEmpty()) return;
    activeSheet = "";
    sheetScrim.setVisibility(View.GONE);
    sheetCard.setVisibility(View.GONE);
    refreshCleanAndSheetVisibility();
    unregisterBackCallback();
  }

  private void rebuildSheet() {
    sheetBody.removeAllViews();
    if ("Ratio".equals(activeSheet)) {
      buildRatioSheet();
    } else if ("Film".equals(activeSheet)) {
      buildFilmSheet();
    } else if ("Quick".equals(activeSheet)) {
      buildQuickSheet();
    } else if ("Exposure".equals(activeSheet)) {
      buildExposureSheet();
    } else if ("Modes".equals(activeSheet)) {
      buildModesSheet();
    } else if ("Aperture".equals(activeSheet)) {
      GlassModeSheets.buildApertureSheet(
          activity, adapter, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("Light".equals(activeSheet)) {
      GlassModeSheets.buildLightSheet(
          activity, adapter, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("Program".equals(activeSheet)) {
      GlassModeSheets.buildProgramSheet(
          activity, adapter, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("Panorama".equals(activeSheet)) {
      GlassModeSheets.buildPanoramaSheet(
          activity, adapter, state, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("Manual".equals(activeSheet)) {
      GlassModeSheets.buildManualSheet(
          activity, adapter, state, manualTabHolder, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("Video".equals(activeSheet)) {
      GlassModeSheets.buildVideoSheet(
          activity, adapter, state.recording, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    } else if ("FocusAB".equals(activeSheet)) {
      GlassModeSheets.buildFocusABSheet(
          activity, adapter, sheetBody, this::rebuildSheet, this::closeSheet, this::rebuildContextBar);
    }
  }

  private LinearLayout sheetHeader(String titleText) {
    LinearLayout head = row();
    head.setMinimumHeight(dp(48));
    TextView h = label(titleText, 16, GlassTokens.TEXT_PRIMARY);
    h.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    h.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
    head.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));

    FrameLayout close = iconHit(GlassIcons.CLOSE, "Close", GlassTokens.TEXT_PRIMARY);
    close.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          closeSheet();
        });
    head.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
    return head;
  }

  private void buildRatioSheet() {
    sheetBody.addView(sheetHeader("Frame ratio"), new LinearLayout.LayoutParams(-1, -2));

    int curRatio = GlassTokens.getGuideRatio(activity);
    LinearLayout ratioGrid = row();
    for (int i = 0; i < GlassTokens.RATIO_LABELS.length; i++) {
      final int idx = i;
      boolean sel = (i == curRatio);
      LinearLayout opt = col();
      opt.setGravity(Gravity.CENTER);
      opt.setMinimumHeight(dp(72));
      opt.setPadding(dp(2), dp(6), dp(2), dp(6));
      if (sel) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x18FFFFFF);
        bg.setCornerRadius(dp(12));
        opt.setBackground(bg);
      }

      FrameLayout boxWrap = new FrameLayout(activity);
      float wh = GlassTokens.RATIO_WH[i];
      int bw = Math.round(dp(24) * Math.min(1f, wh));
      int bh = Math.round(dp(24) / Math.max(1f, wh));
      if (wh >= 1f) {
        bw = dp(24);
        bh = Math.max(dp(9), Math.round(dp(24) / wh));
      } else {
        bh = dp(24);
        bw = Math.max(dp(10), Math.round(dp(24) * wh));
      }
      View box = new View(activity);
      GradientDrawable bd = new GradientDrawable();
      bd.setColor(Color.TRANSPARENT);
      bd.setCornerRadius(dp(3));
      bd.setStroke(Math.max(1, Math.round(GlassTokens.dpF(activity, 1.5f))), sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_SECONDARY);
      box.setBackground(bd);
      boxWrap.addView(box, new FrameLayout.LayoutParams(bw, bh, Gravity.CENTER));
      opt.addView(boxWrap, new LinearLayout.LayoutParams(dp(28), dp(28)));

      TextView lbl = label(GlassTokens.RATIO_LABELS[i], 12, sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_SECONDARY);
      lbl.setPadding(0, dp(6), 0, 0);
      opt.addView(lbl);

      opt.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            syncRatioToEngine(idx, true);
            closeSheet();
          });
      ratioGrid.addView(opt, new LinearLayout.LayoutParams(0, dp(72), 1f));
    }
    sheetBody.addView(ratioGrid, new LinearLayout.LayoutParams(-1, -2));

    sheetBody.addView(
        switchLine("Grid", adapter.isGridEnabled(), on -> adapter.setGridEnabled(on)));

    boolean isGuideOnly =
        (curRatio == 1 || curRatio == 2 || curRatio == 3)
            && !GlassTokens.isCustomJpegCropVerified(activity);
    TextView note =
        label(
            isGuideOnly
                ? "Guide only · JPEG saves full 3:4 and RAW saves full sensor frame."
                : "Preview & JPEG crop · RAW keeps the full sensor frame.",
            12,
            GlassTokens.TEXT_SECONDARY);
    note.setGravity(Gravity.START);
    note.setPadding(0, dp(8), 0, dp(4));
    sheetBody.addView(note);
  }

  private void syncRatioToEngine(int ratioIdx, boolean userTriggered) {
    GlassTokens.setGuideRatio(activity, ratioIdx);
    int gate = 0;
    if (ratioIdx == 4) gate = 1; // 9:16 portrait/16:9
    else if (ratioIdx == 5) gate = 2; // 2.39:1
    if (userTriggered || adapter.getCinemaGate() != gate) {
      adapter.setCinemaGate(gate);
    }
    ratioPillText.setText(GlassTokens.RATIO_LABELS[ratioIdx]);
    if (ratioGuide != null) ratioGuide.setGuide(ratioIdx, false);
  }

  private void buildFilmSheet() {
    sheetBody.addView(sheetHeader("Film"), new LinearLayout.LayoutParams(-1, -2));

    int activeIdx = state.activeLookIndex;
    StudioCatalog.Stock cur = catalog.findByIndex(activeIdx);
    String title = cur != null ? cur.title : state.activeLookName;
    String fam =
        (cur != null && cur.group >= 0 && cur.group < StudioCatalog.FAMILY_FULL.length)
            ? StudioCatalog.FAMILY_FULL[cur.group]
            : "Calibrated Emulsion";
    int iso = cur != null ? cur.iso : 400;

    TextView h2 = label(title, 22, GlassTokens.TEXT_PRIMARY);
    h2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    h2.setGravity(Gravity.START);
    sheetBody.addView(h2);

    TextView sub = label(fam + " · EI " + (iso > 0 ? iso : "Auto"), 12, GlassTokens.TEXT_SECONDARY);
    sub.setGravity(Gravity.START);
    sub.setPadding(0, dp(2), 0, dp(10));
    sheetBody.addView(sub);

    if (state.cameraMode == 0) {
      LinearLayout neutral = pillAction(GlassIcons.CAMERA, "Neutral  ·  1×  ·  JPEG", GlassTokens.ACCENT_WARM, v -> {
        if (state.recording || state.captureInFlight || !state.isCaptureReady()) {
          showNotice("Wait for the camera to finish");
          return;
        }
        GlassHaptics.selectionTick(v);
        closeSheet();
        activity.startActivity(new Intent(activity, NeutralPhoto.class));
      });
      neutral.setContentDescription("Open Neutral camera");
      neutral.setBackground(GlassMaterials.glassPill(activity, 24, false));
      sheetBody.addView(neutral, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    LinearLayout bar = row();
    boolean isFav = catalog.isFavorite(activeIdx);
    bar.addView(
        pillAction(
            isFav ? GlassIcons.HEART_FILLED : GlassIcons.HEART,
            "Save",
            isFav ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY,
            v -> {
              catalog.toggleFavorite(activeIdx);
              GlassHaptics.selectionTick(v);
              rebuildSheet();
            }),
        new LinearLayout.LayoutParams(0, dp(48), 1f));

    bar.addView(
        pillAction(
            -1,
            "A / B",
            alternateLook >= 0 ? GlassTokens.TEXT_PRIMARY : GlassTokens.TEXT_MUTED,
            v -> {
              if (alternateLook >= 0) {
                GlassHaptics.selectionTick(v);
                selectStock(alternateLook);
                rebuildSheet();
              }
            }),
        new LinearLayout.LayoutParams(0, dp(48), 0.9f));

    bar.addView(
        pillAction(
            GlassIcons.ARROW_UP_RIGHT,
            "All " + Math.max(243, catalog.getStocks().size()),
            GlassTokens.ACCENT_WARM,
            v -> {
              GlassHaptics.selectionTick(v);
              closeSheet();
              openPage("FilmLib");
            }),
        new LinearLayout.LayoutParams(0, dp(48), 1f));
    sheetBody.addView(bar, new LinearLayout.LayoutParams(-1, -2));

    // Quick stock lines (Portra 400, Ektar 100, Tri-X 400, Vision3 500T, Velvia 100 + favorites)
    int[] picks = {24, 19, 87, 40, 52, 76};
    for (int id : picks) {
      StudioCatalog.Stock s = catalog.findByIndex(id);
      if (s == null) continue;
      boolean sel = (s.index == activeIdx);
      LinearLayout line = row();
      line.setMinimumHeight(dp(50));
      ImageView iv = new ImageView(activity);
      iv.setImageDrawable(
          GlassIcons.icon(
              activity,
              GlassIcons.FILM,
              18,
              sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY));
      line.addView(iv, new LinearLayout.LayoutParams(dp(26), dp(24)));

      TextView name = label(s.title, 14, sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
      name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      name.setPadding(dp(6), 0, dp(6), 0);
      line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

      TextView ei = label("EI " + (s.iso > 0 ? s.iso : "Auto"), 12, GlassTokens.TEXT_SECONDARY);
      GlassTokens.applyMono(ei);
      line.addView(ei);

      line.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            selectStock(s.index);
            closeSheet();
          });
      sheetBody.addView(line, new LinearLayout.LayoutParams(-1, dp(50)));
      sheetBody.addView(dividerLine());
    }
  }

  private void selectStock(int lookIndex) {
    int prev = state.activeLookIndex;
    if (adapter.pickLook(lookIndex)) {
      if (prev >= 0 && prev != lookIndex) alternateLook = prev;
      catalog.recordRecent(lookIndex);
      state.activeLookIndex = lookIndex;
      StudioCatalog.Stock s = catalog.findByIndex(lookIndex);
      if (s != null) state.activeLookName = s.title;
      refreshStockViews();
      refreshTelemetry();
    }
  }

  private void buildQuickSheet() {
    sheetBody.addView(sheetHeader("Quick controls"), new LinearLayout.LayoutParams(-1, -2));

    String flashVal =
        state.modelingFill
            ? "Fill"
            : (state.flashMode == 1 ? "Auto" : (state.flashMode == 2 ? "On" : "Off"));
    sheetBody.addView(
        actionLine(
            GlassIcons.ZAP,
            "Flash",
            flashVal,
            v -> {
              GlassHaptics.selectionTick(v);
              adapter.clickQuiet("btn_top_flash");
              main.postDelayed(() -> { tick(); if ("Quick".equals(activeSheet)) rebuildSheet(); }, 60L);
            }));
    sheetBody.addView(dividerLine());

    String[] tLabels = {"Off", "3 s", "10 s", "3× Int"};
    String tVal =
        state.timerMode >= 0 && state.timerMode < tLabels.length ? tLabels[state.timerMode] : "Off";
    sheetBody.addView(
        actionLine(
            GlassIcons.TIMER,
            "Timer",
            tVal,
            v -> {
              GlassHaptics.selectionTick(v);
              adapter.clickQuiet("btn_top_timer");
              main.postDelayed(() -> { tick(); if ("Quick".equals(activeSheet)) rebuildSheet(); }, 60L);
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        actionLine(
            GlassIcons.IMAGE,
            "Format",
            state.saveDng ? "JPEG + RAW" : "JPEG",
            v -> {
              GlassHaptics.selectionTick(v);
              adapter.clickQuiet("btn_save_raw");
              main.postDelayed(() -> { tick(); if ("Quick".equals(activeSheet)) rebuildSheet(); }, 60L);
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        switchLine("Grid", adapter.isGridEnabled(), on -> adapter.setGridEnabled(on)));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        switchLine(
            "Show meter",
            GlassTokens.isShowMeter(activity),
            on -> {
              GlassTokens.setShowMeter(activity, on);
              refreshCleanAndSheetVisibility();
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        switchLine(
            "Left handed",
            StudioTokens.isLeftHanded(activity),
            on -> {
              StudioTokens.setLeftHanded(activity, on);
              View shutterCenter = dockRow.getChildAt(1);
              layoutDockOrder(shutterCenter);
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        switchLine(
            "Reduce glass",
            GlassTokens.isReduceGlass(activity),
            on -> {
              GlassTokens.setReduceGlass(activity, on);
              applyAllMaterialStyles();
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        switchLine(
            "Haptics",
            GlassTokens.isHapticsEnabled(activity),
            on -> GlassTokens.setHapticsEnabled(activity, on)));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        actionLine(
            GlassIcons.LAYERS,
            "Switch UI Theme",
            "8.0 Hybrid ›",
            v -> {
              GlassHaptics.selectionTick(v);
              GlassTokens.setUiMode(activity, GlassTokens.UI_MODE_HYBRID_80);
              activity.recreate();
            }));
    sheetBody.addView(dividerLine());

    sheetBody.addView(
        actionLine(
            GlassIcons.SETTINGS_2,
            "Settings",
            "›",
            v -> {
              GlassHaptics.selectionTick(v);
              closeSheet();
              openPage("Settings");
            }));
  }

  private void buildExposureSheet() {
    sheetBody.addView(sheetHeader("Exposure"), new LinearLayout.LayoutParams(-1, -2));

    LinearLayout top = row();
    top.setMinimumHeight(dp(42));
    TextView lbl = label("EV Compensation", 14, GlassTokens.TEXT_PRIMARY);
    lbl.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    top.addView(lbl, new LinearLayout.LayoutParams(0, -2, 1f));

    TextView valView =
        label(String.format(Locale.US, "%+.1f EV", state.evStops), 13, GlassTokens.ACCENT_WARM);
    GlassTokens.applyMono(valView);
    top.addView(valView);

    GlassRulerSeekBar ruler = new GlassRulerSeekBar(activity);
    ruler.configure(-2.5f, 2.5f, 0.1f, 0f, state.evStops);
    ruler.setOnValueChangeListener(
        (val, dragging) -> {
          state.evStops = val;
          valView.setText(String.format(Locale.US, "%+.1f EV", val));
          adapter.setEvStops(val, dragging);
          refreshTelemetry();
        });

    FrameLayout rst = iconHit(GlassIcons.ROTATE_CCW, "Reset EV", GlassTokens.TEXT_PRIMARY);
    rst.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          ruler.setValue(0f);
          state.evStops = 0f;
          valView.setText("+0.0 EV");
          adapter.setEvStops(0f, false);
          refreshTelemetry();
        });
    top.addView(rst, new LinearLayout.LayoutParams(dp(48), dp(48)));
    sheetBody.addView(top, new LinearLayout.LayoutParams(-1, -2));
    sheetBody.addView(ruler, new LinearLayout.LayoutParams(-1, dp(48)));
  }

  private void buildModesSheet() {
    sheetBody.addView(sheetHeader("All screens"), new LinearLayout.LayoutParams(-1, -2));

    String[][] entries = {
      {"Photo", "mode:0"},
      {"Portrait", "mode:1"},
      {"Compute", "mode:2"},
      {"XPan", "mode:3"},
      {"Pro", "mode:4"},
      {"Cinema", "mode:5"},
      {"Film library", "page:FilmLib"},
      {"Optics", "page:Optics"},
      {"Experimental lab", "page:ExpLab"},
      {"Director deck", "view:btn_quick_deck"},
      {"Gallery", "gallery"},
      {"Settings", "page:Settings"}
    };
    int[] icons = {
      GlassIcons.CAMERA,
      GlassIcons.SUN,
      GlassIcons.LAYERS,
      GlassIcons.IMAGE,
      GlassIcons.SLIDERS_HORIZONTAL,
      GlassIcons.VIDEO,
      GlassIcons.FILM,
      GlassIcons.APERTURE,
      GlassIcons.FLASK_CONICAL,
      GlassIcons.BLEND,
      GlassIcons.IMAGES,
      GlassIcons.SETTINGS_2
    };

    for (int i = 0; i < entries.length; i += 2) {
      LinearLayout rowPair = row();
      for (int c = 0; c < 2; c++) {
        int idx = i + c;
        boolean sel = (idx == state.cameraMode);
        LinearLayout tile = row();
        tile.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackground(
            GlassMaterials.glassCard(
                activity, GlassTokens.isReduceGlass(activity) || state.thermalStage >= 3));
        if (sel) {
          GradientDrawable selBg = new GradientDrawable();
          selBg.setColor(0x20FFCD81);
          selBg.setCornerRadius(dp(GlassTokens.CARD_RADIUS_DP));
          selBg.setStroke(dp(1), GlassTokens.ACCENT_WARM);
          tile.setBackground(selBg);
        }
        ImageView iv = new ImageView(activity);
        iv.setImageDrawable(
            GlassIcons.icon(
                activity,
                icons[idx],
                18,
                sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY));
        tile.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView lbl =
            label(entries[idx][0], 13, sel ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
        lbl.setPadding(dp(8), 0, 0, 0);
        lbl.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        tile.addView(lbl, new LinearLayout.LayoutParams(0, -2, 1f));

        final String route = entries[idx][1];
        tile.setOnClickListener(
            v -> {
              GlassHaptics.selectionTick(v);
              closeSheet();
              if (route.startsWith("mode:")) {
                int m = Integer.parseInt(route.substring(5));
                switchMode(m);
              } else if (route.startsWith("page:")) {
                openPage(route.substring(5));
              } else if (route.startsWith("view:")) {
                adapter.clickQuiet(route.substring(5));
              } else if ("gallery".equals(route)) {
                adapter.openGallery();
              }
            });

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        tlp.setMargins(dp(4), dp(4), dp(4), dp(4));
        rowPair.addView(tile, tlp);
      }
      sheetBody.addView(rowPair, new LinearLayout.LayoutParams(-1, -2));
    }

    // Direct reversible UI mode switches
    LinearLayout rbRow = row();
    rbRow.setPadding(0, dp(8), 0, 0);
    rbRow.addView(
        pillAction(
            GlassIcons.LAYERS,
            "Studio 8.0 Hybrid",
            GlassTokens.TEXT_SECONDARY,
            v -> {
              GlassTokens.setUiMode(activity, GlassTokens.UI_MODE_HYBRID_80);
              activity.recreate();
            }),
        new LinearLayout.LayoutParams(0, dp(48), 1f));
    rbRow.addView(
        pillAction(
            GlassIcons.ROTATE_CCW,
            "Classic 7.8",
            GlassTokens.TEXT_SECONDARY,
            v -> {
              GlassTokens.setUiMode(activity, GlassTokens.UI_MODE_CLASSIC_78);
              activity.recreate();
            }),
        new LinearLayout.LayoutParams(0, dp(48), 1f));
    sheetBody.addView(rbRow);
  }

  public void openPage(String name) {
    if (pageHost == null) return;
    closeSheet();
    activePage = name;
    pageHost.removeAllViews();
    pageRefresher = null;

    View content = null;
    if ("FilmLib".equals(name)) {
      GlassFilmLibraryView flv =
          new GlassFilmLibraryView(
              activity,
              adapter,
              catalog,
              state,
              idx -> {
                selectStock(idx);
              },
              this::closePage);
      content = flv;
      pageRefresher = flv::refresh;
    } else if ("Optics".equals(name)) {
      GlassOpticsView ov = new GlassOpticsView(activity, adapter, state, this::closePage);
      content = ov;
      pageRefresher = ov::refresh;
    } else if ("ExpLab".equals(name)) {
      GlassExpLabView ev =
          new GlassExpLabView(
              activity,
              adapter,
              state,
              () -> {
                closePage();
                switchMode(0);
              },
              this::closePage);
      content = ev;
      pageRefresher = ev::refresh;
    } else if ("Settings".equals(name)) {
      GlassSettingsView sv =
          new GlassSettingsView(
              activity,
              adapter,
              state,
              this::applyAllMaterialStyles,
              () -> {
                refreshCleanAndSheetVisibility();
                View shutterCenter = dockRow.getChildAt(1);
                layoutDockOrder(shutterCenter);
              },
              sheet -> {
                closePage();
                openSheet(sheet);
              },
              this::closePage);
      content = sv;
      pageRefresher = sv::refresh;
    }

    if (content == null) {
      activePage = "";
      return;
    }
    pageHost.addView(content, new FrameLayout.LayoutParams(-1, -1));
    pageHost.setVisibility(View.VISIBLE);
    int dur = GlassTokens.durationTray(activity);
    if (dur > 0) {
      pageHost.setAlpha(0f);
      pageHost.setTranslationY(dp(12));
      pageHost.animate().alpha(1f).translationY(0f).setDuration(dur).setInterpolator(easeOut).start();
    } else {
      pageHost.setAlpha(1f);
      pageHost.setTranslationY(0f);
    }
    refreshCleanAndSheetVisibility();
    registerBackCallback();
  }

  public void closePage() {
    if (activePage.isEmpty() || pageHost == null) return;
    activePage = "";
    pageRefresher = null;
    pageHost.setVisibility(View.GONE);
    pageHost.removeAllViews();
    refreshCleanAndSheetVisibility();
    if (activeSheet.isEmpty()) unregisterBackCallback();
  }

  private void handleBack() {
    if (!activeSheet.isEmpty()) {
      closeSheet();
    } else if (!activePage.isEmpty()) {
      closePage();
    } else if (cleanMode && !state.recording) {
      cleanMode = false;
      refreshCleanAndSheetVisibility();
      unregisterBackCallback();
    } else {
      unregisterBackCallback();
    }
  }

  private void registerBackCallback() {
    if (Build.VERSION.SDK_INT < 33 || backRegistered) return;
    if (backCallback == null) {
      backCallback = this::handleBack;
    }
    try {
      activity
          .getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
      backRegistered = true;
    } catch (Throwable ignored) {
    }
  }

  private void unregisterBackCallback() {
    if (Build.VERSION.SDK_INT < 33 || !backRegistered || backCallback == null) return;
    try {
      activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
    } catch (Throwable ignored) {
    }
    backRegistered = false;
  }

  // --- UI Helpers ---

  private void setVisible(View v, int vis) {
    if (v != null && v.getVisibility() != vis) v.setVisibility(vis);
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(activity);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private LinearLayout col() {
    LinearLayout l = new LinearLayout(activity);
    l.setOrientation(LinearLayout.VERTICAL);
    l.setGravity(Gravity.CENTER_HORIZONTAL);
    return l;
  }

  private TextView label(String txt, int sp, int col) {
    TextView t = new TextView(activity);
    t.setText(txt);
    t.setTextSize(sp);
    t.setTextColor(col);
    t.setGravity(Gravity.CENTER);
    t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    return t;
  }

  private FrameLayout circleTouchBtn(int iconKind, String desc) {
    FrameLayout wrap = new FrameLayout(activity);
    wrap.setMinimumWidth(dp(48));
    wrap.setMinimumHeight(dp(48));
    wrap.setContentDescription(desc);
    ImageView circle = new ImageView(activity);
    circle.setScaleType(ImageView.ScaleType.CENTER);
    circle.setImageDrawable(GlassIcons.icon(activity, iconKind, 17, GlassTokens.TEXT_PRIMARY));
    wrap.addView(circle, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
    return wrap;
  }

  private FrameLayout iconHit(int iconKind, String desc, int color) {
    FrameLayout wrap = new FrameLayout(activity);
    wrap.setMinimumWidth(dp(48));
    wrap.setMinimumHeight(dp(48));
    wrap.setContentDescription(desc);
    ImageView iv = new ImageView(activity);
    iv.setScaleType(ImageView.ScaleType.CENTER);
    iv.setImageDrawable(GlassIcons.icon(activity, iconKind, 20, color));
    wrap.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
    return wrap;
  }

  private LinearLayout pillAction(int iconKind, String txt, int col, View.OnClickListener click) {
    LinearLayout l = row();
    l.setGravity(Gravity.CENTER);
    l.setMinimumHeight(dp(48));
    if (iconKind >= 0) {
      ImageView iv = new ImageView(activity);
      iv.setImageDrawable(GlassIcons.icon(activity, iconKind, 16, col));
      l.addView(iv, new LinearLayout.LayoutParams(dp(16), dp(16)));
    }
    TextView t = label(txt, 13, col);
    t.setPadding(iconKind >= 0 ? dp(6) : 0, 0, 0, 0);
    l.addView(t);
    l.setOnClickListener(click);
    return l;
  }

  private LinearLayout actionLine(int iconKind, String title, String value, View.OnClickListener click) {
    LinearLayout line = row();
    line.setMinimumHeight(dp(50));
    ImageView iv = new ImageView(activity);
    iv.setImageDrawable(GlassIcons.icon(activity, iconKind, 18, GlassTokens.TEXT_PRIMARY));
    line.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));
    TextView t = label(title, 14, GlassTokens.TEXT_PRIMARY);
    t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    t.setPadding(dp(9), 0, dp(9), 0);
    line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView r = label(value, 12, GlassTokens.TEXT_SECONDARY);
    line.addView(r);
    line.setOnClickListener(click);
    return line;
  }

  private interface ToggleListener {
    void onChanged(boolean enabled);
  }

  private LinearLayout switchLine(String title, boolean initial, ToggleListener cb) {
    LinearLayout line = row();
    line.setMinimumHeight(dp(50));
    TextView t = label(title, 14, GlassTokens.TEXT_PRIMARY);
    t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

    final boolean[] state = {initial};
    FrameLayout track = new FrameLayout(activity);
    View knob = new View(activity);
    Runnable renderSwitch =
        () -> {
          GradientDrawable tr = new GradientDrawable();
          tr.setCornerRadius(dp(15));
          tr.setColor(state[0] ? GlassTokens.ACCENT_WARM : 0x30FFFFFF);
          track.setBackground(tr);

          GradientDrawable kb = new GradientDrawable();
          kb.setShape(GradientDrawable.OVAL);
          kb.setColor(state[0] ? 0xFF312416 : 0xFFFFFFFF);
          knob.setBackground(kb);
          FrameLayout.LayoutParams klp =
              new FrameLayout.LayoutParams(dp(15), dp(15), (state[0] ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
          klp.setMargins(dp(3), 0, dp(3), 0);
          knob.setLayoutParams(klp);
        };
    track.addView(knob);
    renderSwitch.run();
    line.addView(track, new LinearLayout.LayoutParams(dp(35), dp(21)));
    line.setOnClickListener(
        v -> {
          state[0] = !state[0];
          GlassHaptics.selectionTick(v);
          renderSwitch.run();
          cb.onChanged(state[0]);
        });
    return line;
  }

  private View dividerLine() {
    View v = new View(activity);
    v.setBackgroundColor(GlassTokens.DIVIDER);
    return v;
  }

  private TextView chipLabel(int color) {
    TextView t = label("", 11, color);
    t.setPadding(dp(10), dp(4), dp(10), dp(4));
    t.setBackground(GlassMaterials.glassPill(activity, 14, false));
    GlassTokens.applyMono(t);
    return t;
  }

  private LinearLayout.LayoutParams marginWrap(int sideDp) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
    lp.setMargins(dp(sideDp), 0, dp(sideDp), 0);
    return lp;
  }

  private static GradientDrawable roundRectDrawable(int color, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(radiusDp * 3f);
    return d;
  }

  private static android.view.ViewOutlineProvider roundRectOutline(int radiusPx) {
    return new android.view.ViewOutlineProvider() {
      @Override
      public void getOutline(View view, android.graphics.Outline outline) {
        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
      }
    };
  }

  private int dp(int v) {
    return GlassTokens.dp(activity, v);
  }
}
