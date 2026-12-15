package studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.List;
import java.util.Locale;

/**
 * Magix Studio 8.0 Hybrid Finder shell for MainActivity.
 * Keeps Camera2 SurfaceView, FocusReticleView, VulkanRenderer, and existing sheets intact
 * while rendering a one-handed, tabular, matte-charcoal/amber/cyan Photo workspace
 * behind the reversible StudioTokens.isV8Enabled() flag.
 */
public final class HybridFinder {
  private static final int POLL_MS = 180;
  private static final long AUTO_FADE_MS = 4500L;

  private static final String[][] TOOL_ACTIONS = {
    {"Adjust", "strip_stocks"},
    {"Recipes", "btn_quick_recipes"},
    {"Frame", "btn_quick_frame"},
    {"Scopes", "btn_quick_scopes"},
    {"Lighting", "btn_quick_light"},
    {"Optics", "btn_quick_optics"},
    {"Director", "btn_quick_deck"},
    {"Split", "btn_quick_split"},
    {"Lab", "btn_quick_lab"}
  };

  private static final String[] MODE_LABELS = {
    "PHOTO", "Portrait", "Compute", "XPan", "Pro", "Cinema"
  };

  private static final String[] LENS_LABELS = {".6", "1×", "2", "3×", "5"};
  private static final boolean[] LENS_IS_CROP = {false, false, true, false, true};

  private final Activity activity;
  private final HyperionAdapter adapter;
  private final CameraUiState state = new CameraUiState();
  private final StudioCatalog catalog;
  private final StudioTokens.Palette p = StudioTokens.active();
  private final Handler main = new Handler(Looper.getMainLooper());

  private FrameLayout overlayRoot;
  private LinearLayout topContainer;
  private LinearLayout topBar;
  private LinearLayout telemetryBar;
  private LinearLayout safetyRow;
  private LinearLayout bottomContainer;
  private LinearLayout contextualRow;
  private LinearLayout modeRow;
  private LinearLayout shutterDock;

  // Top bar widgets
  private ImageView settingsBtn;
  private LinearLayout filmPill;
  private final View[] filmPillSwatches = new View[6];
  private TextView filmPillTitle;
  private TextView flashBadge;
  private TextView timerBadge;
  private ImageView cleanBtn;
  private StudioIcons.VectorDrawable cleanIcon;

  // Telemetry widgets
  private TextView telSpeedIso;
  private TextView telEiOptics;
  private TextView telFormatRoll;

  // Safety / status widgets (visible even in Clean Mode)
  private TextView thermalChip;
  private TextView lockChip;
  private TextView warningChip;
  private TextView statusChip;
  private TextView cleanExitPill;

  // Contextual lens row
  private LinearLayout shortcutBtn;
  private TextView shortcutLabel;
  private LinearLayout toolsBtn;
  private final LinearLayout[] lensBtns = new LinearLayout[5];
  private final TextView[] lensTexts = new TextView[5];
  private final View[] lensCues = new View[5];

  // Mode rail
  private final TextView[] modeTabs = new TextView[6];
  private final View[] modeLines = new View[6];

  // Shutter dock
  private ImageView thumbView;
  private View thumbPendingRing;
  private ShutterButtonView shutterBtn;
  private ImageView flipBtn;
  private Bitmap lastBoundThumb;

  // Height-stable Adjust Tray
  private LinearLayout tray;
  private final TextView[] trayTabs = new TextView[4];
  private final View[] trayLines = new View[4];
  private FrameLayout trayContent;
  private OpticsWorkspace opticsWorkspace;
  private boolean trayOpen = false;
  private int trayTab = 0; // 0=Film, 1=Grade, 2=Camera, 3=Optics
  private int filmCollection = 0;
  private boolean searchVisible = false;
  private String searchQuery = "";
  private int alternateLook = -1;
  private int gradeParam = 0; // 0=EV, 1=Grain, 2=Halation
  private boolean infoCardOpen = false;
  private LinearLayout infoOverlay;
  private TextView infoTitle;
  private TextView infoMeta;
  private TextView infoDesc;
  private final View[] infoSwatches = new View[6];

  // Lifecycle & scheduling
  private boolean installed = false;
  private boolean resumed = false;
  private boolean faded = false;
  private long lastInteractionMs = SystemClock.uptimeMillis();
  private int topInsetPx = 0;
  private int bottomInsetPx = 0;
  private OnBackInvokedCallback backCallback;
  private boolean backRegistered = false;

  private final Runnable pollTask =
      new Runnable() {
        @Override
        public void run() {
          if (!resumed || activity.isDestroyed()) return;
          tick();
          main.postDelayed(this, POLL_MS);
        }
      };

  private final Runnable autoFadeTask =
      new Runnable() {
        @Override
        public void run() {
          if (!resumed || trayOpen || state.recording || state.rawStalled || StudioTokens.isCleanMode(activity)) {
            return;
          }
          if (!StudioTokens.isAutoFadeEnabled(activity) || StudioTokens.isReducedMotion(activity)) {
            return;
          }
          if (SystemClock.uptimeMillis() - lastInteractionMs >= AUTO_FADE_MS - 100) {
            setComposingFade(true);
          }
        }
      };

  public HybridFinder(Activity activity) {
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
    state.resetReadinessOnResume(SystemClock.uptimeMillis());

    buildUi(rootGroup);
    applyInsets(rootGroup);
    catalog.loadAsync(
        stocks -> {
          if (!activity.isDestroyed()) {
            refreshStockViews();
            if (trayOpen && trayTab == 0) rebuildTrayContent();
          }
        });

    tick();
    scheduleAutoFade();
    main.removeCallbacks(pollTask);
    main.postDelayed(pollTask, POLL_MS);
  }

  public void onResume() {
    if (!installed) return;
    resumed = true;
    state.resetReadinessOnResume(SystemClock.uptimeMillis());
    wakeFromFade();
    tick();
    main.removeCallbacks(pollTask);
    main.postDelayed(pollTask, POLL_MS);
  }

  public void onPause() {
    resumed = false;
    main.removeCallbacks(pollTask);
    main.removeCallbacks(autoFadeTask);
    if (state.originalCompareActive) {
      state.originalCompareActive = false;
      adapter.endOriginalCompare();
    }
    unregisterBackCallback();
  }

  public void onDestroy() {
    resumed = false;
    main.removeCallbacks(pollTask);
    main.removeCallbacks(autoFadeTask);
    unregisterBackCallback();
  }

  private void buildUi(ViewGroup rootGroup) {
    overlayRoot = new FrameLayout(activity);
    overlayRoot.setClipChildren(false);
    overlayRoot.setClipToPadding(false);

    // Insert right above legacy bottom_bar so all Hyperion modal sheets remain on top!
    int insertIdx = rootGroup.getChildCount();
    View bottomBar = adapter.v("bottom_bar");
    if (bottomBar != null) {
      int bi = rootGroup.indexOfChild(bottomBar);
      if (bi >= 0) insertIdx = bi + 1;
    }
    if (rootGroup instanceof RelativeLayout) {
      RelativeLayout.LayoutParams rlp = new RelativeLayout.LayoutParams(-1, -1);
      rootGroup.addView(overlayRoot, insertIdx, rlp);
    } else {
      rootGroup.addView(overlayRoot, insertIdx, new ViewGroup.LayoutParams(-1, -1));
    }

    // Legacy bar hiding: use INVISIBLE so RelativeLayout anchors stay valid
    setVisible(adapter.v("top_bar"), View.INVISIBLE);
    setVisible(adapter.v("hud_status_row"), View.INVISIBLE);
    setVisible(adapter.v("bottom_bar"), View.INVISIBLE);
    setVisible(adapter.v("strip_stocks"), View.GONE);
    // Keep status/warning text readable via adapter without double-drawing over viewfinder
    View legacyStatus = adapter.v("tv_shutter_status");
    if (legacyStatus != null) {
      legacyStatus.setScaleX(0f);
      legacyStatus.setScaleY(0f);
    }
    View legacyWarn = adapter.v("warn_bar");
    if (legacyWarn != null) {
      legacyWarn.setScaleX(0f);
      legacyWarn.setScaleY(0f);
    }

    buildTopChrome();
    buildBottomChrome();
    buildTray();
    buildInfoCard();
    refreshModeVisibility(state.cameraMode);
    applyHandednessAndCleanState();
  }

  private void buildTopChrome() {
    topContainer = col();
    topContainer.setPadding(dp(10), dp(4), dp(10), dp(2));

    // Top bar (48 dp touch targets)
    topBar = row();
    topBar.setMinimumHeight(dp(48));

    settingsBtn = iconButton(StudioIcons.GEAR, "Settings", p.textPrimary);
    settingsBtn.setOnClickListener(
        v -> {
          wakeFromFade();
          hideTray();
          adapter.clickView("btn_settings");
        });
    topBar.addView(settingsBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    // Centered Film Pill (Tap = Film tray, Hold = Original Compare)
    FrameLayout pillWrap = new FrameLayout(activity);
    filmPill = row();
    filmPill.setGravity(Gravity.CENTER);
    filmPill.setPadding(dp(10), 0, dp(10), 0);
    filmPill.setMinimumHeight(dp(40));
    filmPill.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 20, 0x66F0B74A, 1f));

    LinearLayout swatchBar = row();
    swatchBar.setBackground(StudioTokens.rect(activity, p.bgApp, 3, 0x33FFFFFF, 0.75f));
    swatchBar.setPadding(1, 1, 1, 1);
    for (int i = 0; i < 6; i++) {
      View sw = new View(activity);
      sw.setBackgroundColor(0xFF414343);
      filmPillSwatches[i] = sw;
      swatchBar.addView(sw, new LinearLayout.LayoutParams(dp(4), dp(11)));
    }
    filmPill.addView(swatchBar, new LinearLayout.LayoutParams(-2, dp(13)));

    filmPillTitle = label("Portra 400", 12, p.textPrimary);
    filmPillTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    filmPillTitle.setPadding(dp(7), 0, dp(5), 0);
    filmPillTitle.setMaxLines(1);
    filmPillTitle.setEllipsize(TextUtils.TruncateAt.END);
    filmPill.addView(filmPillTitle, new LinearLayout.LayoutParams(-2, -2));

    ImageView chev = new ImageView(activity);
    chev.setImageDrawable(StudioIcons.icon(activity, StudioIcons.CHEVRON_DOWN, 14, p.accentFilm));
    filmPill.addView(chev, new LinearLayout.LayoutParams(dp(14), dp(14)));

    FrameLayout.LayoutParams fplp = new FrameLayout.LayoutParams(-2, dp(40), Gravity.CENTER);
    pillWrap.addView(filmPill, fplp);
    pillWrap.setMinimumHeight(dp(48));
    pillWrap.setOnClickListener(
        v -> {
          wakeFromFade();
          if (trayOpen && trayTab == 0) hideTray();
          else openTray(0);
        });
    pillWrap.setOnTouchListener(
        new View.OnTouchListener() {
          private boolean longHeld = false;
          private final Runnable holdStart =
              () -> {
                longHeld = true;
                state.originalCompareActive = true;
                adapter.beginOriginalCompare();
                refreshTopAndStatus();
                pillWrap.performHapticFeedback(0);
              };

          @Override
          public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
              longHeld = false;
              main.postDelayed(holdStart, 350L);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
              main.removeCallbacks(holdStart);
              if (longHeld) {
                state.originalCompareActive = false;
                adapter.endOriginalCompare();
                refreshTopAndStatus();
                return true;
              }
            }
            return false;
          }
        });
    pillWrap.setContentDescription("Active film stock. Tap to choose film, press and hold to compare Original.");
    topBar.addView(pillWrap, new LinearLayout.LayoutParams(0, dp(48), 1f));

    // Flash button with badge
    FrameLayout flashWrap = new FrameLayout(activity);
    ImageView flashIv = iconButton(StudioIcons.FLASH, "Flash mode", p.textPrimary);
    flashWrap.addView(flashIv, new FrameLayout.LayoutParams(dp(48), dp(48)));
    flashBadge = microBadge(p.accentMeasure);
    FrameLayout.LayoutParams fblp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
    fblp.setMargins(0, 0, dp(5), dp(5));
    flashWrap.addView(flashBadge, fblp);
    flashWrap.setOnClickListener(
        v -> {
          wakeFromFade();
          adapter.clickView("btn_top_flash");
        });
    topBar.addView(flashWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));

    // Timer button with badge
    FrameLayout timerWrap = new FrameLayout(activity);
    ImageView timerIv = iconButton(StudioIcons.TIMER, "Self-timer", p.textPrimary);
    timerWrap.addView(timerIv, new FrameLayout.LayoutParams(dp(48), dp(48)));
    timerBadge = microBadge(p.accentFilm);
    FrameLayout.LayoutParams tblp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
    tblp.setMargins(0, 0, dp(5), dp(5));
    timerWrap.addView(timerBadge, tblp);
    timerWrap.setOnClickListener(
        v -> {
          wakeFromFade();
          adapter.clickView("btn_top_timer");
        });
    topBar.addView(timerWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));

    // Clean distraction-free toggle
    cleanIcon = (StudioIcons.VectorDrawable) StudioIcons.icon(activity, StudioIcons.CLEAN_EYE, 20, p.textPrimary);
    cleanBtn = new ImageView(activity);
    cleanBtn.setScaleType(ImageView.ScaleType.CENTER);
    cleanBtn.setImageDrawable(cleanIcon);
    cleanBtn.setContentDescription("Toggle distraction-free mode");
    cleanBtn.setBackground(StudioTokens.rippleRect(activity, Color.TRANSPARENT, 14, Color.TRANSPARENT, 0f));
    cleanBtn.setOnClickListener(
        v -> {
          boolean next = !StudioTokens.isCleanMode(activity);
          StudioTokens.setCleanMode(activity, next);
          if (next) hideTray();
          applyHandednessAndCleanState();
        });
    topBar.addView(cleanBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
    topContainer.addView(topBar, new LinearLayout.LayoutParams(-1, dp(48)));

    // Telemetry Strip (Cyan live sensor, Amber film rating, Warm paper format/roll)
    telemetryBar = row();
    telemetryBar.setPadding(dp(8), dp(2), dp(8), dp(2));
    telemetryBar.setMinimumHeight(dp(24));

    telSpeedIso = label("", 11, p.accentMeasure);
    StudioTokens.applyTabular(telSpeedIso);
    telemetryBar.addView(telSpeedIso, new LinearLayout.LayoutParams(-2, -2));

    telEiOptics = label("", 11, p.accentFilm);
    StudioTokens.applyTabular(telEiOptics);
    telEiOptics.setPadding(dp(10), 0, dp(10), 0);
    telEiOptics.setMaxLines(1);
    telEiOptics.setEllipsize(TextUtils.TruncateAt.END);
    telemetryBar.addView(telEiOptics, new LinearLayout.LayoutParams(0, -2, 1f));

    telFormatRoll = label("", 10, p.textPrimary);
    StudioTokens.applyTabular(telFormatRoll);
    telFormatRoll.setPadding(dp(6), dp(2), dp(6), dp(2));
    telFormatRoll.setBackground(StudioTokens.rect(activity, p.bgSurface, 6, p.borderHairline, 0.8f));
    telemetryBar.addView(telFormatRoll, new LinearLayout.LayoutParams(-2, -2));

    telemetryBar.setOnClickListener(
        v -> {
          wakeFromFade();
          openTray(1); // Open Grade/Exposure detail
        });
    topContainer.addView(telemetryBar, new LinearLayout.LayoutParams(-1, dp(26)));

    // Safety / Status Strip (NEVER hidden in Clean Mode)
    safetyRow = row();
    safetyRow.setGravity(Gravity.CENTER);
    safetyRow.setPadding(dp(4), dp(4), dp(4), 0);

    thermalChip = statusPill(p.bgTray, p.accentFilm, p.accentFilm);
    thermalChip.setVisibility(View.GONE);
    safetyRow.addView(thermalChip, marginWrap(4));

    lockChip = statusPill(p.bgTray, p.accentFilm, p.accentFilm);
    lockChip.setText("AE/AF LOCK  ×");
    lockChip.setVisibility(View.GONE);
    lockChip.setOnClickListener(
        v -> {
          wakeFromFade();
          adapter.clearAeAfLock();
        });
    safetyRow.addView(lockChip, marginWrap(4));

    warningChip = statusPill(0xE8240E10, p.danger, p.danger);
    warningChip.setVisibility(View.GONE);
    safetyRow.addView(warningChip, marginWrap(4));

    statusChip = statusPill(p.bgTray, p.textPrimary, p.accentMeasure);
    statusChip.setVisibility(View.GONE);
    safetyRow.addView(statusChip, marginWrap(4));

    cleanExitPill = statusPill(p.bgTray, p.textSecondary, p.borderHairline);
    cleanExitPill.setText("Clean · Show UI");
    cleanExitPill.setVisibility(View.GONE);
    cleanExitPill.setOnClickListener(
        v -> {
          StudioTokens.setCleanMode(activity, false);
          applyHandednessAndCleanState();
        });
    safetyRow.addView(cleanExitPill, marginWrap(4));

    topContainer.addView(safetyRow, new LinearLayout.LayoutParams(-1, -2));

    FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
    overlayRoot.addView(topContainer, topLp);
  }

  private void buildBottomChrome() {
    bottomContainer = col();
    bottomContainer.setBackgroundColor(Color.TRANSPARENT);
    bottomContainer.setPadding(0, 0, 0, 0);

    // 1. Contextual Lens Rail (52 dp, floating over bottom edge of preview, left-handed swappable)
    contextualRow = row();
    contextualRow.setMinimumHeight(dp(50));
    contextualRow.setPadding(dp(8), dp(2), dp(8), dp(4));

    shortcutBtn = row();
    shortcutBtn.setGravity(Gravity.CENTER);
    shortcutBtn.setMinimumWidth(dp(72));
    shortcutBtn.setMinimumHeight(dp(48));
    shortcutBtn.setPadding(dp(10), 0, dp(10), 0);
    shortcutBtn.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 14, 0x66F0B74A, 1f));
    ImageView adjIv = new ImageView(activity);
    adjIv.setImageDrawable(StudioIcons.icon(activity, StudioIcons.ADJUST, 14, p.accentFilm));
    shortcutBtn.addView(adjIv, new LinearLayout.LayoutParams(dp(14), dp(14)));
    shortcutLabel = label("Adjust", 12, p.textPrimary);
    shortcutLabel.setPadding(dp(5), 0, 0, 0);
    shortcutBtn.addView(shortcutLabel);
    shortcutBtn.setOnClickListener(
        v -> {
          wakeFromFade();
          runPinnedShortcut(StudioTokens.getPin(activity));
        });
    shortcutBtn.setOnLongClickListener(
        v -> {
          openToolsDialog();
          return true;
        });

    // Optical vs crop lens rail
    LinearLayout lensPill = row();
    lensPill.setPadding(dp(4), dp(2), dp(4), dp(2));
    lensPill.setBackground(StudioTokens.rect(activity, p.bgSurface, 22, p.borderHairline, 1f));
    for (int i = 0; i < 5; i++) {
      final int slot = i;
      LinearLayout cell = col();
      cell.setGravity(Gravity.CENTER);
      cell.setMinimumWidth(dp(40));
      cell.setMinimumHeight(dp(44));
      TextView lt = label(LENS_LABELS[i], 12, LENS_IS_CROP[i] ? p.textMuted : p.textSecondary);
      StudioTokens.applyTabular(lt);
      lt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      View cue = new View(activity);
      GradientDrawable cueD = new GradientDrawable();
      if (LENS_IS_CROP[i]) {
        cueD.setShape(GradientDrawable.RECTANGLE);
        cueD.setColor(p.textMuted);
        cell.addView(lt);
        cell.addView(cue, new LinearLayout.LayoutParams(dp(8), dp(2)));
      } else {
        cueD.setShape(GradientDrawable.OVAL);
        cueD.setColor(p.textSecondary);
        cell.addView(lt);
        cell.addView(cue, new LinearLayout.LayoutParams(dp(4), dp(4)));
      }
      cue.setBackground(cueD);
      cell.setContentDescription(
          LENS_LABELS[i] + (LENS_IS_CROP[i] ? " digital sensor crop" : " optical lens"));
      cell.setOnClickListener(
          v -> {
            wakeFromFade();
            adapter.switchLens(state, slot);
            refreshLensRail();
          });
      cell.setOnLongClickListener(
          v -> {
            String[] ids = {"btn_06x", "btn_1x", "btn_2x", "btn_3x", "btn_5x"};
            return adapter.longClickView(ids[slot]);
          });
      lensBtns[i] = cell;
      lensTexts[i] = lt;
      lensCues[i] = cue;
      lensPill.addView(cell, new LinearLayout.LayoutParams(dp(42), dp(44)));
    }

    toolsBtn = row();
    toolsBtn.setGravity(Gravity.CENTER);
    toolsBtn.setMinimumWidth(dp(70));
    toolsBtn.setMinimumHeight(dp(48));
    toolsBtn.setPadding(dp(10), 0, dp(10), 0);
    toolsBtn.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 14, p.borderHairline, 1f));
    ImageView tlsIv = new ImageView(activity);
    tlsIv.setImageDrawable(StudioIcons.icon(activity, StudioIcons.TOOLS, 14, p.textPrimary));
    toolsBtn.addView(tlsIv, new LinearLayout.LayoutParams(dp(14), dp(14)));
    TextView tlsLbl = label("Tools", 12, p.textPrimary);
    tlsLbl.setPadding(dp(5), 0, 0, 0);
    toolsBtn.addView(tlsLbl);
    toolsBtn.setOnClickListener(
        v -> {
          wakeFromFade();
          openToolsDialog();
        });

    layoutContextualOrder(lensPill);
    bottomContainer.addView(contextualRow, new LinearLayout.LayoutParams(-1, dp(52)));

    // 2. Mode Rail (40 dp) + Fixed Shutter Dock (88 dp) share matte charcoal floor below 3:4 gate
    LinearLayout dockFloor = col();
    dockFloor.setBackgroundColor(0xEB0F1114);
    dockFloor.setPadding(dp(8), dp(2), dp(8), dp(4));

    HorizontalScrollView modeScroll = new HorizontalScrollView(activity);
    modeScroll.setHorizontalScrollBarEnabled(false);
    modeScroll.setFillViewport(true);
    modeRow = row();
    modeRow.setGravity(Gravity.CENTER);
    for (int i = 0; i < MODE_LABELS.length; i++) {
      final int modeIdx = i;
      LinearLayout item = col();
      item.setGravity(Gravity.CENTER);
      item.setMinimumHeight(dp(40));
      item.setPadding(dp(10), 0, dp(10), 0);
      TextView mt = label(MODE_LABELS[i], 12, p.textMuted);
      mt.setSingleLine(true);
      mt.setLetterSpacing(0.05f);
      View ul = new View(activity);
      ul.setBackgroundColor(p.accentFilm);
      item.addView(mt, new LinearLayout.LayoutParams(-2, -2));
      LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(18), dp(2));
      ulp.setMargins(0, dp(3), 0, 0);
      item.addView(ul, ulp);
      item.setOnClickListener(
          v -> {
            wakeFromFade();
            if (modeIdx != 0) hideTray();
            adapter.setCameraMode(modeIdx);
            refreshModeVisibility(modeIdx);
          });
      modeTabs[i] = mt;
      modeLines[i] = ul;
      modeRow.addView(item, new LinearLayout.LayoutParams(-2, dp(40)));
    }
    modeScroll.addView(modeRow, new FrameLayout.LayoutParams(-2, dp(40)));
    dockFloor.addView(modeScroll, new LinearLayout.LayoutParams(-1, dp(40)));

    // 3. Fixed Shutter Dock (84 dp)
    shutterDock = row();
    shutterDock.setPadding(dp(16), dp(4), dp(16), dp(4));
    shutterDock.setMinimumHeight(dp(84));

    FrameLayout thumbWrap = new FrameLayout(activity);
    thumbWrap.setBackground(StudioTokens.rect(activity, p.bgSurface, 12, p.borderHairline, 1.4f));
    thumbView = new ImageView(activity);
    thumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumbView.setClipToOutline(true);
    thumbView.setOutlineProvider(
        new android.view.ViewOutlineProvider() {
          @Override
          public void getOutline(View v, android.graphics.Outline outline) {
            outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(11));
          }
        });
    thumbWrap.addView(thumbView, new FrameLayout.LayoutParams(-1, -1));
    thumbPendingRing = new View(activity);
    thumbPendingRing.setBackground(StudioTokens.rect(activity, Color.TRANSPARENT, 12, p.accentMeasure, 2f));
    thumbPendingRing.setVisibility(View.GONE);
    thumbWrap.addView(thumbPendingRing, new FrameLayout.LayoutParams(-1, -1));
    thumbWrap.setContentDescription("Open Film Roll");
    thumbWrap.setOnClickListener(
        v -> {
          wakeFromFade();
          adapter.openGallery();
        });
    shutterDock.addView(thumbWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));

    FrameLayout shutterCenter = new FrameLayout(activity);
    shutterBtn = new ShutterButtonView(activity);
    shutterBtn.setOnClickListener(
        v -> {
          wakeFromFade();
          if (!state.isCaptureReady()) {
            Toast.makeText(activity, "Waiting for live sensor frames…", Toast.LENGTH_SHORT).show();
            return;
          }
          if (!adapter.triggerShutter()) {
            Toast.makeText(activity, "Camera busy", Toast.LENGTH_SHORT).show();
          }
        });
    shutterCenter.addView(shutterBtn, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
    shutterDock.addView(shutterCenter, new LinearLayout.LayoutParams(0, dp(80), 1f));

    flipBtn = new ImageView(activity);
    flipBtn.setScaleType(ImageView.ScaleType.CENTER);
    flipBtn.setImageDrawable(StudioIcons.icon(activity, StudioIcons.FLIP, 22, p.textPrimary));
    flipBtn.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 24, p.borderHairline, 1f));
    flipBtn.setContentDescription("Switch front or rear camera");
    flipBtn.setOnClickListener(
        v -> {
          wakeFromFade();
          adapter.flipCamera(state);
        });
    shutterDock.addView(flipBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

    dockFloor.addView(shutterDock, new LinearLayout.LayoutParams(-1, dp(88)));
    bottomContainer.addView(dockFloor, new LinearLayout.LayoutParams(-1, -2));
    overlayRoot.addView(
        bottomContainer, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
  }

  private void layoutContextualOrder(LinearLayout lensPill) {
    contextualRow.removeAllViews();
    boolean leftHanded = StudioTokens.isLeftHanded(activity);
    View left = leftHanded ? toolsBtn : shortcutBtn;
    View right = leftHanded ? shortcutBtn : toolsBtn;
    contextualRow.addView(left, new LinearLayout.LayoutParams(-2, dp(48)));
    LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
    midLp.setMargins(dp(6), 0, dp(6), 0);
    FrameLayout midWrap = new FrameLayout(activity);
    midWrap.addView(lensPill, new FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER));
    contextualRow.addView(midWrap, midLp);
    contextualRow.addView(right, new LinearLayout.LayoutParams(-2, dp(48)));
  }

  private void buildTray() {
    tray = col();
    tray.setBackground(StudioTokens.rect(activity, p.bgTray, 18, p.borderHairline, 1f));
    tray.setPadding(dp(8), dp(2), dp(8), dp(6));
    tray.setClickable(true);
    tray.setVisibility(View.GONE);

    LinearLayout header = row();
    header.setMinimumHeight(dp(44));
    String[] titles = {"Film", "Grade", "Camera", "Optics"};
    for (int i = 0; i < 4; i++) {
      final int idx = i;
      LinearLayout tabWrap = col();
      tabWrap.setGravity(Gravity.CENTER);
      TextView t = label(titles[i], 13, p.textMuted);
      t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      View ul = new View(activity);
      ul.setBackgroundColor(p.accentFilm);
      tabWrap.addView(t);
      LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(24), dp(2));
      ulp.setMargins(0, dp(4), 0, 0);
      tabWrap.addView(ul, ulp);
      tabWrap.setOnClickListener(
          v -> {
            wakeFromFade();
            openTray(idx);
          });
      trayTabs[i] = t;
      trayLines[i] = ul;
      header.addView(tabWrap, new LinearLayout.LayoutParams(0, dp(44), 1f));
    }

    ImageView closeBtn = iconButton(StudioIcons.CLOSE, "Close adjustments", p.textSecondary);
    closeBtn.setOnClickListener(v -> hideTray());
    header.addView(closeBtn, new LinearLayout.LayoutParams(dp(48), dp(44)));
    tray.addView(header, new LinearLayout.LayoutParams(-1, dp(44)));

    View divider = new View(activity);
    divider.setBackgroundColor(0x18FFFFFF);
    tray.addView(divider, new LinearLayout.LayoutParams(-1, 1));

    trayContent = new FrameLayout(activity);
    tray.addView(trayContent, new LinearLayout.LayoutParams(-1, dp(164)));

    FrameLayout.LayoutParams tLp =
        new FrameLayout.LayoutParams(-1, dp(StudioTokens.TRAY_HEIGHT_DP), Gravity.BOTTOM);
    tLp.setMargins(dp(8), 0, dp(8), dp(96));
    overlayRoot.addView(tray, tLp);
  }

  private void buildInfoCard() {
    infoOverlay = col();
    infoOverlay.setBackground(StudioTokens.rect(activity, p.bgTray, 16, p.accentFilm, 1.2f));
    infoOverlay.setPadding(dp(14), dp(12), dp(14), dp(12));
    infoOverlay.setClickable(true);
    infoOverlay.setVisibility(View.GONE);

    LinearLayout head = row();
    infoTitle = label("", 15, p.textPrimary);
    infoTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    infoTitle.setGravity(Gravity.START);
    head.addView(infoTitle, new LinearLayout.LayoutParams(0, -2, 1f));
    ImageView close = iconButton(StudioIcons.CLOSE, "Close film info", p.textSecondary);
    close.setOnClickListener(
        v -> {
          infoCardOpen = false;
          infoOverlay.setVisibility(View.GONE);
        });
    head.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
    infoOverlay.addView(head);

    LinearLayout swRow = row();
    swRow.setPadding(0, dp(4), 0, dp(6));
    for (int i = 0; i < 6; i++) {
      View sv = new View(activity);
      infoSwatches[i] = sv;
      swRow.addView(sv, new LinearLayout.LayoutParams(0, dp(10), 1f));
    }
    infoOverlay.addView(swRow, new LinearLayout.LayoutParams(-1, dp(20)));

    infoMeta = label("", 11, p.accentFilm);
    infoMeta.setGravity(Gravity.START);
    infoOverlay.addView(infoMeta);

    infoDesc = label("", 12, p.textSecondary);
    infoDesc.setGravity(Gravity.START);
    infoDesc.setPadding(0, dp(6), 0, 0);
    infoOverlay.addView(infoDesc);

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
    lp.setMargins(dp(14), 0, dp(14), dp(320));
    overlayRoot.addView(infoOverlay, lp);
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
          if (topContainer != null) {
            topContainer.setPadding(dp(10), topInsetPx + dp(4), dp(10), dp(2));
          }
          if (bottomContainer != null) {
            bottomContainer.setPadding(0, 0, 0, bottomInsetPx);
          }
          if (tray != null) {
            FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) tray.getLayoutParams();
            tLp.bottomMargin = bottomInsetPx + dp(96);
            tray.setLayoutParams(tLp);
          }
          return v.onApplyWindowInsets(insets);
        });
    root.requestApplyInsets();
  }

  private void tick() {
    int dirty = state.updateFromEngine(adapter, SystemClock.uptimeMillis(), System.nanoTime());
    if ((dirty & CameraUiState.DIRTY_STOCK) != 0) {
      refreshStockViews();
    }
    if ((dirty & (CameraUiState.DIRTY_TELEMETRY | CameraUiState.DIRTY_STOCK | CameraUiState.DIRTY_CAPTURE)) != 0) {
      refreshTelemetry();
    }
    if ((dirty & CameraUiState.DIRTY_LENS) != 0) {
      refreshLensRail();
    }
    if ((dirty & CameraUiState.DIRTY_TOP_BAR) != 0) {
      refreshTopAndStatus();
    } else if ((dirty & (CameraUiState.DIRTY_STATUS | CameraUiState.DIRTY_THERMAL | CameraUiState.DIRTY_CAPTURE)) != 0) {
      refreshTopAndStatus();
    }
    if ((dirty & CameraUiState.DIRTY_CAPTURE) != 0) {
      refreshCaptureDock();
    }
    if ((dirty & CameraUiState.DIRTY_MODE) != 0) {
      refreshModeVisibility(state.cameraMode);
    }
    if ((dirty & CameraUiState.DIRTY_GRADE) != 0 && trayOpen && trayTab == 1) {
      rebuildTrayContent();
    }
    refreshThumbnailIfChanged();
  }

  private void refreshStockViews() {
    StudioCatalog.Stock s = catalog.findByIndex(state.activeLookIndex);
    String title = s != null ? s.title : state.activeLookName;
    if (!TextUtils.equals(filmPillTitle.getText(), title)) {
      filmPillTitle.setText(title);
    }
    for (int i = 0; i < 6; i++) {
      int col = s != null ? s.colors[i] : 0xFF60646B;
      filmPillSwatches[i].setBackgroundColor(col);
    }
  }

  private void refreshTelemetry() {
    String modeTag = state.manualShutterNs > 0 ? "M " : "A ";
    String spd = HyperionAdapter.formatShutterSpeed(state.shutterNs);
    String iso = state.sensorIso > 0 ? ("ISO " + state.sensorIso) : "ISO —";
    telSpeedIso.setText(modeTag + spd + "  ·  " + iso);

    StringBuilder mid = new StringBuilder();
    if (state.effectiveEi > 0) {
      mid.append("EI ").append(state.effectiveEi);
      if (state.pushStops != 0) {
        mid.append(state.pushStops > 0 ? " +" : " ").append(state.pushStops);
      }
    } else {
      mid.append(state.activeLookIndex < 0 ? "LINEAR" : "AUTO EI");
    }
    if (!state.opticsEnabled) {
      mid.append("  ·  OPTICS OFF");
    } else if (state.opticsLensIndex > 0) {
      mid.append("  ·  OPTICS");
    }
    telEiOptics.setText(mid.toString());

    String fmt = state.saveDng ? "JPEG + RAW" : "JPEG";
    String roll = String.format(Locale.US, "%02d/36", state.rollFrame);
    telFormatRoll.setText(fmt + "  ·  " + roll);
  }

  private void refreshLensRail() {
    int slot = state.activeConfirmedLensSlot();
    for (int i = 0; i < 5; i++) {
      boolean active = (i == slot);
      lensBtns[i].setBackground(
          active ? StudioTokens.rect(activity, 0x2952DCE2, 18, p.accentMeasure, 1.4f) : null);
      lensTexts[i].setTextColor(
          active ? p.accentMeasure : (LENS_IS_CROP[i] ? p.textMuted : p.textSecondary));
      Drawable d = lensCues[i].getBackground();
      if (d instanceof GradientDrawable) {
        ((GradientDrawable) d)
            .setColor(active ? p.accentMeasure : (LENS_IS_CROP[i] ? p.textMuted : p.textSecondary));
      }
    }
  }

  private void refreshTopAndStatus() {
    if (state.modelingFill) {
      flashBadge.setText("FILL");
      flashBadge.setVisibility(View.VISIBLE);
    } else if (state.flashMode == 1) {
      flashBadge.setText("A");
      flashBadge.setVisibility(View.VISIBLE);
    } else if (state.flashMode == 2) {
      flashBadge.setText("ON");
      flashBadge.setVisibility(View.VISIBLE);
    } else {
      flashBadge.setVisibility(View.GONE);
    }

    String[] tLabels = {"", "3s", "10s", "3×"};
    if (state.timerMode > 0 && state.timerMode < tLabels.length) {
      timerBadge.setText(tLabels[state.timerMode]);
      timerBadge.setVisibility(View.VISIBLE);
    } else {
      timerBadge.setVisibility(View.GONE);
    }

    boolean stats = StudioTokens.isStatsEnabled(activity);
    if (state.thermalStage >= 2 || stats) {
      String[] stages = {"NORM", "WARM", "HOT", "CRYO", "CRIT"};
      String st =
          state.thermalEco
              ? "ECO"
              : stages[Math.max(0, Math.min(stages.length - 1, state.thermalStage))];
      String txt =
          state.gpuMs > 0.05f
              ? String.format(Locale.US, "%.1fms · %.0f°C %s", state.gpuMs, state.thermalTempC, st)
              : String.format(Locale.US, "%.0f°C %s", state.thermalTempC, st);
      thermalChip.setText(txt);
      int tCol = state.thermalStage >= 3 ? p.danger : (state.thermalStage == 2 ? p.accentFilm : p.textSecondary);
      thermalChip.setTextColor(tCol);
      thermalChip.setBackground(StudioTokens.rect(activity, p.bgTray, 12, tCol, 1f));
      thermalChip.setVisibility(View.VISIBLE);
    } else {
      thermalChip.setVisibility(View.GONE);
    }

    lockChip.setVisibility(state.aeAfLocked ? View.VISIBLE : View.GONE);

    if (!TextUtils.isEmpty(state.warningText)) {
      warningChip.setText(state.warningText);
      warningChip.setVisibility(View.VISIBLE);
    } else {
      warningChip.setVisibility(View.GONE);
    }

    if (state.originalCompareActive) {
      statusChip.setText("ORIGINAL · Clean Bypass");
      statusChip.setTextColor(p.accentMeasure);
      statusChip.setBackground(StudioTokens.rect(activity, p.bgTray, 12, p.accentMeasure, 1.2f));
      statusChip.setVisibility(View.VISIBLE);
    } else if (state.rawStalled) {
      statusChip.setText("Reconnecting camera stream…");
      statusChip.setTextColor(p.danger);
      statusChip.setBackground(StudioTokens.rect(activity, 0xE8240E10, 12, p.danger, 1.2f));
      statusChip.setVisibility(View.VISIBLE);
    } else if (state.captureInFlight || state.inFlightSaves > 0) {
      String fmt = state.saveDng ? "RAW + JPEG" : "JPEG";
      int n = Math.max(1, state.inFlightSaves);
      statusChip.setText("Processing " + n + " · " + fmt);
      statusChip.setTextColor(p.textPrimary);
      statusChip.setBackground(StudioTokens.rect(activity, p.bgTray, 12, p.accentMeasure, 1.2f));
      statusChip.setVisibility(View.VISIBLE);
    } else if (!TextUtils.isEmpty(state.statusText)) {
      boolean err = state.statusText.toLowerCase(Locale.US).contains("fail")
          || state.statusText.toLowerCase(Locale.US).contains("error");
      statusChip.setText(state.statusText);
      statusChip.setTextColor(err ? p.danger : p.textPrimary);
      statusChip.setBackground(
          StudioTokens.rect(activity, p.bgTray, 12, err ? p.danger : p.borderHairline, 1f));
      statusChip.setVisibility(View.VISIBLE);
    } else {
      statusChip.setVisibility(View.GONE);
    }
  }

  private void refreshCaptureDock() {
    boolean pending = state.captureInFlight || state.inFlightSaves > 0;
    shutterBtn.setState(pending, state.isCaptureReady());
    thumbPendingRing.setVisibility(pending ? View.VISIBLE : View.GONE);
  }

  private void refreshThumbnailIfChanged() {
    Bitmap bmp = adapter.getGalleryThumbBitmap();
    if (bmp != null && bmp != lastBoundThumb) {
      lastBoundThumb = bmp;
      thumbView.setImageBitmap(bmp);
    }
  }

  private void refreshModeVisibility(int mode) {
    for (int i = 0; i < 6; i++) {
      boolean active = (i == mode);
      modeTabs[i].setTextColor(active ? p.textPrimary : p.textMuted);
      modeTabs[i].setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      modeLines[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
    }
    // In Photo (0), our Hybrid contextual lens rail is active.
    // In modes 1..5, allow Hyperion's contextual_mode_bar & Cinema record button to surface cleanly.
    boolean isPhoto = (mode == 0);
    contextualRow.setVisibility(isPhoto ? View.VISIBLE : View.GONE);
    View ctxBar = adapter.v("contextual_mode_bar");
    if (ctxBar != null) {
      ctxBar.setVisibility(isPhoto ? View.GONE : View.VISIBLE);
    }
  }

  private void applyHandednessAndCleanState() {
    boolean clean = StudioTokens.isCleanMode(activity);
    cleanIcon.setTintColor(clean ? p.accentMeasure : p.textPrimary);
    topBar.setVisibility(clean ? View.GONE : View.VISIBLE);
    telemetryBar.setVisibility(clean ? View.GONE : View.VISIBLE);
    contextualRow.setVisibility(clean || trayOpen || state.cameraMode != 0 ? View.GONE : View.VISIBLE);
    modeRow.setVisibility(clean || trayOpen ? View.GONE : View.VISIBLE);
    cleanExitPill.setVisibility(clean ? View.VISIBLE : View.GONE);
    View dockFloor = shutterDock.getParent() instanceof View ? (View) shutterDock.getParent() : bottomContainer;
    dockFloor.setBackgroundColor(clean ? Color.TRANSPARENT : 0xEB0F1114);

    if (!clean) {
      int pin = StudioTokens.getPin(activity);
      shortcutLabel.setText(TOOL_ACTIONS[Math.max(0, Math.min(TOOL_ACTIONS.length - 1, pin))][0]);
      View lensPill = ((ViewGroup) contextualRow.getChildAt(1)).getChildAt(0);
      ((ViewGroup) lensPill.getParent()).removeView(lensPill);
      layoutContextualOrder((LinearLayout) lensPill);
    }
    wakeFromFade();
  }

  private void openTray(int tabIndex) {
    trayOpen = true;
    trayTab = tabIndex;
    tray.setVisibility(View.VISIBLE);
    contextualRow.setVisibility(View.GONE);
    modeRow.setVisibility(View.GONE);
    for (int i = 0; i < 4; i++) {
      boolean sel = (i == tabIndex);
      trayTabs[i].setTextColor(sel ? p.accentFilm : p.textMuted);
      trayLines[i].setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
    }
    registerBackCallback();
    rebuildTrayContent();
  }

  private void hideTray() {
    if (!trayOpen && !infoCardOpen) return;
    trayOpen = false;
    infoCardOpen = false;
    tray.setVisibility(View.GONE);
    infoOverlay.setVisibility(View.GONE);
    if (!StudioTokens.isCleanMode(activity)) {
      if (state.cameraMode == 0) contextualRow.setVisibility(View.VISIBLE);
      modeRow.setVisibility(View.VISIBLE);
    }
    unregisterBackCallback();
  }

  private void rebuildTrayContent() {
    trayContent.removeAllViews();
    if (trayTab == 0) {
      buildFilmTray();
    } else if (trayTab == 1) {
      buildGradeTray();
    } else if (trayTab == 2) {
      buildCameraTray();
    } else {
      if (opticsWorkspace == null) {
        opticsWorkspace = new OpticsWorkspace(activity, adapter);
      }
      opticsWorkspace.refresh();
      trayContent.addView(opticsWorkspace, new FrameLayout.LayoutParams(-1, -1));
    }
  }

  private void buildFilmTray() {
    LinearLayout wrap = col();

    // Collection strip + Search button
    LinearLayout top = row();
    HorizontalScrollView colScroll = new HorizontalScrollView(activity);
    colScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout cats = row();
    for (int i = 0; i < StudioCatalog.COLLECTIONS.length; i++) {
      final int idx = i;
      boolean sel = idx == filmCollection && !searchVisible;
      TextView c = label(StudioCatalog.COLLECTIONS[i], 11, sel ? p.accentFilm : p.textMuted);
      c.setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
      c.setPadding(dp(9), dp(4), dp(9), dp(4));
      c.setOnClickListener(
          v -> {
            filmCollection = idx;
            searchVisible = false;
            searchQuery = "";
            rebuildTrayContent();
          });
      cats.addView(c, new LinearLayout.LayoutParams(-2, dp(30)));
    }
    colScroll.addView(cats);
    top.addView(colScroll, new LinearLayout.LayoutParams(0, dp(32), 1f));

    ImageView searchBtn = iconButton(StudioIcons.SEARCH, "Search films", searchVisible ? p.accentFilm : p.textSecondary);
    searchBtn.setOnClickListener(
        v -> {
          searchVisible = !searchVisible;
          if (!searchVisible) searchQuery = "";
          rebuildTrayContent();
        });
    top.addView(searchBtn, new LinearLayout.LayoutParams(dp(40), dp(32)));
    wrap.addView(top);

    if (searchVisible) {
      EditText et = new EditText(activity);
      et.setHint("Search 243 films, ISO, or family…");
      et.setHintTextColor(p.textMuted);
      et.setTextColor(p.textPrimary);
      et.setTextSize(12);
      et.setSingleLine(true);
      et.setPadding(dp(10), dp(4), dp(10), dp(4));
      et.setBackground(StudioTokens.rect(activity, p.bgElevated, 10, p.accentFilm, 1f));
      et.setText(searchQuery);
      et.setSelection(searchQuery.length());
      et.addTextChangedListener(
          new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
              searchQuery = s.toString();
              populateFilmCards(wrap);
            }
            @Override public void afterTextChanged(Editable s) {}
          });
      wrap.addView(et, new LinearLayout.LayoutParams(-1, dp(34)));
    }

    // Card rail placeholder replaced via populateFilmCards
    HorizontalScrollView rail = new HorizontalScrollView(activity);
    rail.setId(0x7F990011);
    rail.setHorizontalScrollBarEnabled(false);
    wrap.addView(rail, new LinearLayout.LayoutParams(-1, 0, 1f));
    populateFilmCards(wrap);

    // Footer: Hold Original | A/B | Info | All 243 ›
    LinearLayout foot = row();
    foot.setPadding(0, dp(2), 0, 0);

    TextView origBtn = label("Hold Original", 11, p.accentMeasure);
    origBtn.setGravity(Gravity.CENTER);
    origBtn.setOnTouchListener(
        (v, e) -> {
          int a = e.getActionMasked();
          if (a == MotionEvent.ACTION_DOWN) {
            state.originalCompareActive = true;
            adapter.beginOriginalCompare();
            refreshTopAndStatus();
            origBtn.setText("ORIGINAL ON");
            return true;
          } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            state.originalCompareActive = false;
            adapter.endOriginalCompare();
            refreshTopAndStatus();
            origBtn.setText("Hold Original");
            return true;
          }
          return false;
        });
    foot.addView(origBtn, new LinearLayout.LayoutParams(0, dp(36), 1.15f));

    TextView abBtn = label("A / B", 11, alternateLook >= 0 ? p.textPrimary : p.textMuted);
    abBtn.setGravity(Gravity.CENTER);
    abBtn.setEnabled(alternateLook >= 0);
    abBtn.setOnClickListener(
        v -> {
          if (alternateLook >= 0) selectStock(alternateLook);
        });
    foot.addView(abBtn, new LinearLayout.LayoutParams(0, dp(36), 0.75f));

    TextView infoBtn = label("Film Info", 11, p.textSecondary);
    infoBtn.setGravity(Gravity.CENTER);
    infoBtn.setOnClickListener(v -> showFilmInfo(state.activeLookIndex));
    foot.addView(infoBtn, new LinearLayout.LayoutParams(0, dp(36), 0.9f));

    TextView allBtn = label("All " + Math.max(243, catalog.getStocks().size()) + " ›", 11, p.accentFilm);
    allBtn.setGravity(Gravity.CENTER);
    allBtn.setOnClickListener(
        v -> {
          hideTray();
          adapter.clickView("btn_film");
        });
    foot.addView(allBtn, new LinearLayout.LayoutParams(0, dp(36), 1f));
    wrap.addView(foot);

    trayContent.addView(wrap, new FrameLayout.LayoutParams(-1, -1));
  }

  private void populateFilmCards(LinearLayout wrap) {
    HorizontalScrollView rail = wrap.findViewById(0x7F990011);
    if (rail == null) return;
    rail.removeAllViews();

    LinearLayout cards = row();
    List<StudioCatalog.Stock> list = catalog.filter(filmCollection, searchQuery, state.activeLookIndex);
    int current = state.activeLookIndex;

    for (StudioCatalog.Stock s : list) {
      boolean sel = s.index == current;
      boolean fav = catalog.isFavorite(s.index);

      LinearLayout card = col();
      card.setPadding(dp(8), dp(6), dp(8), dp(5));
      card.setBackground(
          StudioTokens.rippleRect(
              activity,
              sel ? p.bgSurface : p.bgElevated,
              11,
              sel ? p.accentFilm : p.borderHairline,
              sel ? 1.5f : 1f));

      // Calibrated 6-color swatch strip
      LinearLayout sw = row();
      for (int c : s.colors) {
        View cell = new View(activity);
        cell.setBackgroundColor(c);
        sw.addView(cell, new LinearLayout.LayoutParams(0, dp(10), 1f));
      }
      card.addView(sw, new LinearLayout.LayoutParams(-1, dp(10)));

      TextView title = label(s.title, 11, p.textPrimary);
      title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      title.setMaxLines(2);
      title.setEllipsize(TextUtils.TruncateAt.END);
      title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      card.addView(title, new LinearLayout.LayoutParams(-1, 0, 1f));

      LinearLayout meta = row();
      TextView iso = label(s.iso > 0 ? "ISO " + s.iso : "Auto ISO", 10, sel ? p.accentFilm : p.textMuted);
      StudioTokens.applyTabular(iso);
      iso.setGravity(Gravity.START);
      meta.addView(iso, new LinearLayout.LayoutParams(0, -2, 1f));

      // Accessible tap favorite star
      TextView star = label(fav ? "★" : "☆", 13, fav ? p.accentFilm : p.textMuted);
      star.setPadding(dp(6), 0, dp(2), 0);
      star.setContentDescription((fav ? "Remove favorite " : "Favorite ") + s.title);
      star.setOnClickListener(
          v -> {
            catalog.toggleFavorite(s.index);
            populateFilmCards(wrap);
          });
      meta.addView(star);
      card.addView(meta);

      card.setOnClickListener(v -> selectStock(s.index));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(138), dp(82));
      lp.setMargins(dp(3), dp(2), dp(3), dp(2));
      cards.addView(card, lp);
      if (sel) {
        rail.post(() -> rail.scrollTo(Math.max(0, card.getLeft() - dp(8)), 0));
      }
    }

    if (list.isEmpty()) {
      TextView empty =
          label(
              searchVisible
                  ? "No film stocks match \"" + searchQuery + "\""
                  : (filmCollection == 1 ? "Tap ☆ on any film card to save it here" : "Loading film catalog…"),
              12,
              p.textMuted);
      empty.setPadding(dp(12), dp(18), dp(12), dp(18));
      cards.addView(empty);
    }

    rail.addView(cards);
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
      if (trayOpen && trayTab == 0) rebuildTrayContent();
    }
  }

  private void showFilmInfo(int lookIndex) {
    StudioCatalog.Stock s = catalog.findByIndex(lookIndex);
    infoTitle.setText(s != null ? s.title : state.activeLookName);
    String fam =
        (s != null && s.group >= 0 && s.group < StudioCatalog.FAMILY_FULL.length)
            ? StudioCatalog.FAMILY_FULL[s.group]
            : "Reference Profile";
    String isoStr = (s != null && s.iso > 0) ? ("Rated ISO " + s.iso) : "Auto ISO";
    infoMeta.setText(fam + "  ·  " + isoStr + "  ·  Index #" + lookIndex);
    for (int i = 0; i < 6; i++) {
      infoSwatches[i].setBackgroundColor(s != null ? s.colors[i] : 0xFF60646B);
    }
    infoDesc.setText(StudioCatalog.describeConditions(s));
    infoCardOpen = true;
    infoOverlay.setVisibility(View.VISIBLE);
  }

  private void buildGradeTray() {
    LinearLayout wrap = col();
    LinearLayout tabs = row();
    String[] names = {"EV", "Grain", "Halation"};
    for (int i = 0; i < 3; i++) {
      final int idx = i;
      TextView t = label(names[i], 12, idx == gradeParam ? p.accentFilm : p.textMuted);
      t.setTypeface(Typeface.create("sans-serif-medium", idx == gradeParam ? Typeface.BOLD : Typeface.NORMAL));
      t.setOnClickListener(
          v -> {
            gradeParam = idx;
            rebuildTrayContent();
          });
      tabs.addView(t, new LinearLayout.LayoutParams(0, dp(34), 1f));
    }
    wrap.addView(tabs);

    int max = gradeParam == 0 ? 50 : 200; // EV supports full -2.5..+2.5 (50 steps of 0.1)
    int cur =
        gradeParam == 0
            ? Math.round((state.evStops + 2.5f) * 10f)
            : (gradeParam == 1 ? state.grainPct : state.halationPct);
    cur = Math.max(0, Math.min(max, cur));

    TextView valLabel = label("", 14, p.accentFilm);
    StudioTokens.applyTabular(valLabel);
    Runnable updateLabel =
        () -> {
          if (gradeParam == 0) {
            valLabel.setText(String.format(Locale.US, "%+.1f EV", state.evStops));
          } else if (gradeParam == 1) {
            valLabel.setText(state.grainPct + "% Grain");
          } else {
            valLabel.setText(state.halationPct + "% Halation");
          }
        };
    updateLabel.run();

    SeekBar sb = new SeekBar(activity);
    sb.setMax(max);
    sb.setProgress(cur);
    sb.setProgressTintList(ColorStateList.valueOf(p.accentFilm));
    sb.setThumbTintList(ColorStateList.valueOf(p.accentFilm));
    sb.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          private boolean pending = false;

          @Override
          public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
            if (!fromUser) return;
            if (gradeParam == 0) state.evStops = (progress - 25) / 10f;
            else if (gradeParam == 1) state.grainPct = progress;
            else state.halationPct = progress;
            updateLabel.run();
            if (!pending) {
              pending = true;
              s.postOnAnimation(
                  () -> {
                    pending = false;
                    commitGrade(s.getProgress(), true);
                  });
            }
          }

          @Override public void onStartTrackingTouch(SeekBar s) {}

          @Override
          public void onStopTrackingTouch(SeekBar s) {
            commitGrade(s.getProgress(), false);
          }
        });

    LinearLayout ctrl = row();
    int step = gradeParam == 0 ? 1 : 5;
    TextView minus = label("−", 18, p.textPrimary);
    minus.setBackground(StudioTokens.rippleRect(activity, p.bgElevated, 10, p.borderHairline, 1f));
    minus.setOnClickListener(
        v -> {
          int np = Math.max(0, sb.getProgress() - step);
          sb.setProgress(np);
          commitGrade(np, false);
          updateLabel.run();
        });
    TextView plus = label("+", 18, p.textPrimary);
    plus.setBackground(StudioTokens.rippleRect(activity, p.bgElevated, 10, p.borderHairline, 1f));
    plus.setOnClickListener(
        v -> {
          int np = Math.min(max, sb.getProgress() + step);
          sb.setProgress(np);
          commitGrade(np, false);
          updateLabel.run();
        });
    ctrl.addView(minus, new LinearLayout.LayoutParams(dp(48), dp(42)));
    ctrl.addView(sb, new LinearLayout.LayoutParams(0, dp(42), 1f));
    ctrl.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(42)));
    wrap.addView(ctrl);

    LinearLayout mid = row();
    mid.addView(valLabel, new LinearLayout.LayoutParams(0, dp(36), 1f));
    TextView rst = label("Reset " + names[gradeParam], 12, p.textSecondary);
    rst.setOnClickListener(
        v -> {
          int def = gradeParam == 0 ? 25 : 100;
          sb.setProgress(def);
          commitGrade(def, false);
          updateLabel.run();
        });
    mid.addView(rst, new LinearLayout.LayoutParams(0, dp(36), 1f));
    wrap.addView(mid);

    LinearLayout mem = row();
    boolean savedExists = StudioTokens.prefs(activity).contains("seek_ev");
    TextView saveBtn = label(savedExists ? "Update grade" : "Save grade", 12, p.accentFilm);
    saveBtn.setOnClickListener(
        v -> {
          StudioTokens.prefs(activity)
              .edit()
              .putInt("seek_ev", Math.max(0, Math.min(40, Math.round(state.evStops * 10f) + 20)))
              .putInt("seek_grain", state.grainPct)
              .putInt("seek_halation", state.halationPct)
              .apply();
          Toast.makeText(activity, "Grade saved", Toast.LENGTH_SHORT).show();
          rebuildTrayContent();
        });
    TextView recallBtn = label("Recall grade", 12, savedExists ? p.accentFilm : p.textMuted);
    recallBtn.setEnabled(savedExists);
    recallBtn.setOnClickListener(
        v -> {
          int evP = StudioTokens.prefs(activity).getInt("seek_ev", 20);
          int gP = StudioTokens.prefs(activity).getInt("seek_grain", 100);
          int hP = StudioTokens.prefs(activity).getInt("seek_halation", 100);
          adapter.setEvStops((evP - 20) / 10f, false);
          adapter.setGrainPct(gP);
          adapter.setHalationPct(hP);
          state.evStops = (evP - 20) / 10f;
          state.grainPct = gP;
          state.halationPct = hP;
          rebuildTrayContent();
        });
    mem.addView(saveBtn, new LinearLayout.LayoutParams(0, dp(38), 1f));
    mem.addView(recallBtn, new LinearLayout.LayoutParams(0, dp(38), 1f));
    wrap.addView(mem);

    trayContent.addView(wrap, new FrameLayout.LayoutParams(-1, -1));
  }

  private void commitGrade(int progress, boolean dragging) {
    if (gradeParam == 0) {
      float ev = (progress - 25) / 10f;
      state.evStops = ev;
      adapter.setEvStops(ev, dragging);
    } else if (gradeParam == 1) {
      state.grainPct = progress;
      adapter.setGrainPct(progress);
    } else {
      state.halationPct = progress;
      adapter.setHalationPct(progress);
    }
  }

  private void buildCameraTray() {
    LinearLayout wrap = col();
    String[] ids = {"btn_save_raw", "btn_wb", "btn_film_iso", "btn_auto_gain", "btn_gate", "btn_frame_border"};
    for (int r = 0; r < 2; r++) {
      LinearLayout line = row();
      for (int c = 0; c < 3; c++) {
        String id = ids[r * 3 + c];
        View src = adapter.v(id);
        String txt = src instanceof TextView ? ((TextView) src).getText().toString() : id;
        boolean on = src != null && src.isSelected();
        TextView btn = label(txt, 11, on ? p.accentOnDark : p.textPrimary);
        btn.setMaxLines(1);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setPadding(dp(6), 0, dp(6), 0);
        btn.setBackground(
            StudioTokens.rippleRect(
                activity,
                on ? p.accentFilm : p.bgElevated,
                10,
                on ? p.accentFilm : p.borderHairline,
                1f));
        btn.setOnClickListener(
            v -> {
              adapter.clickView(id);
              main.postDelayed(
                  () -> {
                    tick();
                    if (trayOpen && trayTab == 2) rebuildTrayContent();
                  },
                  60L);
            });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        line.addView(btn, lp);
      }
      wrap.addView(line);
    }

    LinearLayout foot = row();
    View gridSrc = adapter.v("btn_grid_level");
    String gridTxt = gridSrc instanceof TextView ? ("Grid " + ((TextView) gridSrc).getText()) : "Grid";
    TextView gridBtn = label(gridTxt, 11, p.accentFilm);
    gridBtn.setOnClickListener(
        v -> {
          adapter.clickView("btn_grid_level");
          main.postDelayed(() -> { if (trayOpen && trayTab == 2) rebuildTrayContent(); }, 60L);
        });
    TextView handBtn =
        label(
            StudioTokens.isLeftHanded(activity) ? "Hand: Left" : "Hand: Right",
            11,
            StudioTokens.isLeftHanded(activity) ? p.accentMeasure : p.textSecondary);
    handBtn.setOnClickListener(
        v -> {
          StudioTokens.setLeftHanded(activity, !StudioTokens.isLeftHanded(activity));
          applyHandednessAndCleanState();
          rebuildTrayContent();
        });
    TextView allBtn = label("All Settings ›", 11, p.accentFilm);
    allBtn.setOnClickListener(
        v -> {
          hideTray();
          adapter.clickView("btn_settings");
        });
    foot.addView(gridBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
    foot.addView(handBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
    foot.addView(allBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
    wrap.addView(foot);

    trayContent.addView(wrap, new FrameLayout.LayoutParams(-1, -1));
  }

  private void runPinnedShortcut(int n) {
    if (n == 0) {
      if (trayOpen) hideTray();
      else openTray(0);
    } else if (n == 5) {
      openTray(3); // Dedicated Hybrid Optics Workspace!
    } else {
      hideTray();
      adapter.clickView(TOOL_ACTIONS[n][1]);
    }
  }

  private void openToolsDialog() {
    hideTray();
    Dialog d = new Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
    ScrollView scroll = new ScrollView(activity);
    LinearLayout sheet = col();
    sheet.setPadding(dp(16), dp(14), dp(16), dp(22));
    sheet.setBackground(StudioTokens.rect(activity, p.bgTray, 22, p.borderHairline, 1f));
    scroll.addView(sheet);

    LinearLayout head = row();
    TextView title = label("Studio 8.0 Tools", 20, p.textPrimary);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView done = label("Done", 14, p.accentFilm);
    done.setOnClickListener(v -> d.dismiss());
    head.addView(done, new LinearLayout.LayoutParams(dp(64), dp(48)));
    sheet.addView(head);

    // Quick workspace shortcuts (Film, Grade, Camera, Optics)
    LinearLayout quick = row();
    String[] qNames = {"Film", "Grade", "Camera", "Optics"};
    for (int i = 0; i < 4; i++) {
      final int idx = i;
      TextView t = label(qNames[i], 13, p.accentFilm);
      t.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 12, p.borderHairline, 1f));
      t.setOnClickListener(
          v -> {
            d.dismiss();
            openTray(idx);
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
      lp.setMargins(dp(2), dp(6), dp(2), dp(8));
      quick.addView(t, lp);
    }
    sheet.addView(quick);

    // Grouped tools with explicit visible Pin button (tap alternative to long-press)
    String[] groups = {"FILM & FRAMING", "EXPOSURE & LIGHT", "CREATIVE"};
    int currentPin = StudioTokens.getPin(activity);
    for (int g = 0; g < 3; g++) {
      TextView sec = label(groups[g], 10, p.accentFilm);
      sec.setLetterSpacing(0.12f);
      sec.setGravity(Gravity.START);
      sec.setPadding(dp(4), dp(8), 0, dp(4));
      sheet.addView(sec);

      LinearLayout line = row();
      for (int j = 0; j < 3; j++) {
        final int n = g * 3 + j;
        boolean pinned = (n == currentPin);
        LinearLayout tile = col();
        tile.setPadding(dp(6), dp(6), dp(6), dp(4));
        tile.setBackground(
            StudioTokens.rippleRect(
                activity,
                pinned ? p.bgSurface : p.bgElevated,
                12,
                pinned ? p.accentFilm : p.borderHairline,
                pinned ? 1.3f : 1f));
        TextView lbl = label(TOOL_ACTIONS[n][0], 13, p.textPrimary);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tile.addView(lbl, new LinearLayout.LayoutParams(-1, dp(28)));

        TextView pinBtn = label(pinned ? "Pinned" : "Pin", 10, pinned ? p.accentFilm : p.textMuted);
        pinBtn.setOnClickListener(
            v -> {
              StudioTokens.setPin(activity, n);
              applyHandednessAndCleanState();
              d.dismiss();
              Toast.makeText(activity, TOOL_ACTIONS[n][0] + " pinned", Toast.LENGTH_SHORT).show();
            });
        tile.addView(pinBtn, new LinearLayout.LayoutParams(-1, dp(24)));

        tile.setOnClickListener(
            v -> {
              d.dismiss();
              runPinnedShortcut(n);
            });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(62), 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        line.addView(tile, lp);
      }
      sheet.addView(line);
    }

    // Ergonomics & HUD toggles
    LinearLayout toggles = row();
    boolean leftH = StudioTokens.isLeftHanded(activity);
    TextView handBtn = label(leftH ? "Left-Handed: On" : "Left-Handed: Off", 12, leftH ? p.accentOnDark : p.textPrimary);
    handBtn.setBackground(StudioTokens.rippleRect(activity, leftH ? p.accentMeasure : p.bgElevated, 12, p.borderHairline, 1f));
    handBtn.setOnClickListener(
        v -> {
          StudioTokens.setLeftHanded(activity, !StudioTokens.isLeftHanded(activity));
          applyHandednessAndCleanState();
          d.dismiss();
        });

    boolean stats = StudioTokens.isStatsEnabled(activity);
    TextView statsBtn = label(stats ? "Perf HUD: On" : "Perf HUD: Off", 12, stats ? p.accentOnDark : p.textPrimary);
    statsBtn.setBackground(StudioTokens.rippleRect(activity, stats ? p.accentFilm : p.bgElevated, 12, p.borderHairline, 1f));
    statsBtn.setOnClickListener(
        v -> {
          StudioTokens.setStatsEnabled(activity, !StudioTokens.isStatsEnabled(activity));
          refreshTopAndStatus();
          d.dismiss();
        });
    for (TextView b : new TextView[] {handBtn, statsBtn}) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
      lp.setMargins(dp(3), dp(12), dp(3), 0);
      toggles.addView(b, lp);
    }
    sheet.addView(toggles);

    // Reversible UI Mode switches (Magix Glass & Studio 7.8)
    TextView switchGlass = label("Enable Magix Glass UI", 13, GlassTokens.ACCENT_WARM);
    switchGlass.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 12, 0x55FFFFFF, 1f));
    switchGlass.setOnClickListener(
        v -> {
          d.dismiss();
          GlassTokens.setUiMode(activity, GlassTokens.UI_MODE_GLASS);
          activity.recreate();
        });
    LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(-1, dp(48));
    gLp.setMargins(dp(3), dp(10), dp(3), 0);
    sheet.addView(switchGlass, gLp);

    TextView rollback = label("Switch back to Studio 7.8 Finder", 13, p.accentFilm);
    rollback.setBackground(StudioTokens.rippleRect(activity, p.bgSurface, 12, p.accentFilm, 1f));
    rollback.setOnClickListener(
        v -> {
          d.dismiss();
          new AlertDialog.Builder(activity)
              .setTitle("Switch to Studio 7.8 Finder?")
              .setMessage("Your film favorites, grades, and camera preferences stay intact. You can return to Magix Glass or 8.0 Hybrid anytime from Tools.")
              .setNegativeButton("Cancel", null)
              .setPositiveButton(
                  "Use 7.8 Finder",
                  (dlg, w) -> {
                    GlassTokens.setUiMode(activity, GlassTokens.UI_MODE_CLASSIC_78);
                    activity.recreate();
                  })
              .show();
        });
    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, dp(48));
    rLp.setMargins(dp(3), dp(10), dp(3), 0);
    sheet.addView(rollback, rLp);

    TextView allSettings = label("All Camera Settings ›", 14, p.textPrimary);
    allSettings.setOnClickListener(
        v -> {
          d.dismiss();
          adapter.clickView("btn_settings");
        });
    sheet.addView(allSettings, new LinearLayout.LayoutParams(-1, dp(52)));

    d.setContentView(scroll);
    Window w = d.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setGravity(Gravity.BOTTOM);
      w.setDimAmount(0.55f);
      w.setLayout(-1, -2);
    }
    d.show();
  }

  private void registerBackCallback() {
    if (Build.VERSION.SDK_INT < 33 || backRegistered) return;
    if (backCallback == null) {
      backCallback =
          () -> {
            if (infoCardOpen) {
              infoCardOpen = false;
              infoOverlay.setVisibility(View.GONE);
            } else if (searchVisible) {
              searchVisible = false;
              searchQuery = "";
              rebuildTrayContent();
            } else if (trayOpen) {
              hideTray();
            }
          };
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

  private void wakeFromFade() {
    lastInteractionMs = SystemClock.uptimeMillis();
    if (faded) setComposingFade(false);
    scheduleAutoFade();
  }

  private void scheduleAutoFade() {
    main.removeCallbacks(autoFadeTask);
    main.postDelayed(autoFadeTask, AUTO_FADE_MS);
  }

  private void setComposingFade(boolean fade) {
    if (this.faded == fade) return;
    this.faded = fade;
    float a = fade ? 0.42f : 1.0f;
    telemetryBar.setAlpha(a);
    modeRow.setAlpha(fade ? 0.50f : 1.0f);
  }

  // --- Helpers ---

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

  private TextView label(String text, int sp, int color) {
    TextView t = new TextView(activity);
    t.setText(text);
    t.setTextSize(sp);
    t.setTextColor(color);
    t.setGravity(Gravity.CENTER);
    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return t;
  }

  private ImageView iconButton(int kind, String desc, int color) {
    ImageView iv = new ImageView(activity);
    iv.setScaleType(ImageView.ScaleType.CENTER);
    iv.setImageDrawable(StudioIcons.icon(activity, kind, 20, color));
    iv.setContentDescription(desc);
    iv.setBackground(StudioTokens.rippleRect(activity, Color.TRANSPARENT, 14, Color.TRANSPARENT, 0f));
    return iv;
  }

  private TextView microBadge(int color) {
    TextView t = label("", 9, color);
    t.setPadding(dp(3), 0, dp(3), 0);
    t.setBackground(StudioTokens.rect(activity, p.bgSurface, 4, p.borderHairline, 0.8f));
    t.setVisibility(View.GONE);
    return t;
  }

  private TextView statusPill(int bg, int fg, int border) {
    TextView t = label("", 11, fg);
    t.setPadding(dp(10), dp(4), dp(10), dp(4));
    t.setBackground(StudioTokens.rect(activity, bg, 12, border, 1f));
    StudioTokens.applyTabular(t);
    return t;
  }

  private LinearLayout.LayoutParams marginWrap(int sideDp) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
    lp.setMargins(dp(sideDp), 0, dp(sideDp), 0);
    return lp;
  }

  private int dp(int v) {
    return StudioTokens.dp(activity, v);
  }
}
