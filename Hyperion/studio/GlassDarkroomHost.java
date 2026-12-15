package studio;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Magix Glass Screen 10: Skins EditorActivity cleanly inside a neutral #101112 grading surround
 * with smoked-glass header (< Darkroom | EDITING COPY | Undo | Export ->) and compact Glass dock
 * (Exposure, Contrast, Warmth, Fade, Grain, Halation) + All Tools fallback preserving every
 * DarkroomCurve, Color Wheel, Mask, OKLCH, Refocus, Relight, Split-Grade B&W, and Scopes feature.
 */
public final class GlassDarkroomHost {
  private static final String TAG = "GlassDarkroomHost";
  private static final String[] PARAM_NAMES = {
    "Exposure", "Contrast", "Warmth", "Fade", "Grain", "Halation"
  };

  private final Activity activity;
  private final ArrayDeque<String> undoStack = new ArrayDeque<>();

  private View canvasView;
  private View legacyDock;
  private Object stockBrowser;
  private Method scheduleGradeMethod;
  private Method onTopActionMethod;
  private Method refreshStockMethod;
  private Field recipeField;
  private Method toCompactMethod;
  private Method fromCompactMethod;
  private Method undoHealMethod;

  private LinearLayout glassDock;
  private LinearLayout paramRow;
  private GlassRulerSeekBar ruler;
  private TextView valueLabel;
  private TextView undoBtn;
  private TextView subtitleView;
  private int selectedParam = 0;
  private boolean showingLegacyDock = false;

  public GlassDarkroomHost(Activity activity) {
    this.activity = activity;
  }

  public void install() {
    try {
      ViewGroup content = activity.findViewById(android.R.id.content);
      if (content == null || content.getChildCount() == 0) return;
      View first = content.getChildAt(0);
      if (!(first instanceof LinearLayout)) return;
      LinearLayout col = (LinearLayout) first;
      if (col.getChildCount() < 4) return;

      resolveEditorReflection();
      activity.getWindow().getDecorView().setBackgroundColor(GlassTokens.BG_APP);
      col.setBackgroundColor(GlassTokens.BG_APP);

      // Hide the two legacy button toolbars cleanly without disrupting view indices
      col.getChildAt(0).setVisibility(View.GONE);
      col.getChildAt(1).setVisibility(View.GONE);
      legacyDock = col.getChildAt(3);
      legacyDock.setVisibility(View.GONE);

      boolean solid = GlassTokens.isReduceGlass(activity);

      // Build Magix Glass Darkroom Header at top
      LinearLayout header = new LinearLayout(activity);
      header.setOrientation(LinearLayout.HORIZONTAL);
      header.setGravity(Gravity.CENTER_VERTICAL);
      header.setPadding(dp(8), dp(8), dp(12), dp(6));

      FrameLayout backBtn = iconHit(GlassIcons.CHEVRON_LEFT, "Back to gallery", GlassTokens.TEXT_PRIMARY);
      backBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            activity.finish();
          });
      header.addView(backBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

      LinearLayout titleCol = new LinearLayout(activity);
      titleCol.setOrientation(LinearLayout.VERTICAL);
      titleCol.setGravity(Gravity.CENTER_HORIZONTAL);
      TextView t = label("Darkroom", 17, GlassTokens.TEXT_PRIMARY);
      t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      subtitleView = label("EDITING COPY · HOLD IMAGE FOR ORIGINAL", 10, GlassTokens.TEXT_SECONDARY);
      GlassTokens.applyMono(subtitleView);
      titleCol.addView(t);
      titleCol.addView(subtitleView);
      header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

      undoBtn = label("Undo", 12, GlassTokens.TEXT_MUTED);
      undoBtn.setMinimumHeight(dp(48));
      undoBtn.setPadding(dp(10), 0, dp(10), 0);
      undoBtn.setOnClickListener(
          v -> {
            if (!undoStack.isEmpty()) {
              GlassHaptics.selectionTick(v);
              performUndo();
            }
          });
      header.addView(undoBtn, new LinearLayout.LayoutParams(-2, dp(48)));

      TextView exportBtn = label("Export ↗", 13, GlassTokens.ACCENT_ON_WARM);
      exportBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      exportBtn.setPadding(dp(14), 0, dp(14), 0);
      exportBtn.setBackground(GlassMaterials.warmButton(activity, 20));
      exportBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            invokeTopAction(1);
          });
      LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, dp(40));
      elp.setMargins(dp(4), 0, 0, 0);
      header.addView(exportBtn, elp);

      header.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            int top = 0;
            if (Build.VERSION.SDK_INT >= 30) {
              top =
                  insets.getInsets(
                          WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout())
                      .top;
            }
            if (top == 0) top = dp(20);
            v.setPadding(dp(8), top + dp(4), dp(12), dp(6));
            return insets;
          });
      col.addView(header, 0, new LinearLayout.LayoutParams(-1, -2));

      // Build compact Glass Grading Dock
      glassDock = new LinearLayout(activity);
      glassDock.setOrientation(LinearLayout.VERTICAL);
      glassDock.setPadding(dp(12), dp(10), dp(12), dp(14));
      glassDock.setBackground(GlassMaterials.glassSheet(activity, solid));

      HorizontalScrollView ps = new HorizontalScrollView(activity);
      ps.setHorizontalScrollBarEnabled(false);
      paramRow = new LinearLayout(activity);
      paramRow.setOrientation(LinearLayout.HORIZONTAL);
      ps.addView(paramRow);
      glassDock.addView(ps, new LinearLayout.LayoutParams(-1, -2));

      LinearLayout sliderHead = new LinearLayout(activity);
      sliderHead.setOrientation(LinearLayout.HORIZONTAL);
      sliderHead.setPadding(dp(4), dp(8), dp(4), 0);
      valueLabel = label("0.0 EV", 12, GlassTokens.ACCENT_WARM);
      GlassTokens.applyMono(valueLabel);
      valueLabel.setGravity(Gravity.START);
      sliderHead.addView(valueLabel, new LinearLayout.LayoutParams(0, -2, 1f));

      TextView resetBtn = label("Reset", 12, GlassTokens.TEXT_SECONDARY);
      resetBtn.setMinimumHeight(dp(40));
      resetBtn.setPadding(dp(10), 0, dp(10), 0);
      resetBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            pushUndoSnapshot();
            invokeTopAction(5);
            refreshRuler();
          });
      sliderHead.addView(resetBtn);
      glassDock.addView(sliderHead);

      ruler = new GlassRulerSeekBar(activity);
      glassDock.addView(ruler, new LinearLayout.LayoutParams(-1, dp(48)));

      // Action row: Stock | Rotate | Crop | All Tools >
      LinearLayout actRow = new LinearLayout(activity);
      actRow.setOrientation(LinearLayout.HORIZONTAL);
      actRow.setPadding(0, dp(4), 0, 0);
      addDockBtn(actRow, "Stock", () -> showStockPicker());
      addDockBtn(actRow, "Rotate", () -> { pushUndoSnapshot(); invokeTopAction(2); });
      addDockBtn(actRow, "Crop", () -> { pushUndoSnapshot(); invokeTopAction(3); });
      addDockBtn(actRow, "All Tools ›", () -> toggleFullLegacyDock());
      glassDock.addView(actRow, new LinearLayout.LayoutParams(-1, -2));

      glassDock.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            int bot = 0;
            if (Build.VERSION.SDK_INT >= 30) {
              bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            }
            v.setPadding(dp(12), dp(10), dp(12), bot + dp(12));
            return insets;
          });
      col.addView(glassDock, new LinearLayout.LayoutParams(-1, -2));

      rebuildParams();
      refreshRuler();
      updateUndoUi();
    } catch (Throwable t) {
      Log.w(TAG, "GlassDarkroomHost install fallback", t);
    }
  }

  private void resolveEditorReflection() {
    Class<?> cls = activity.getClass();
    try {
      Field fc = cls.getDeclaredField("canvas");
      fc.setAccessible(true);
      canvasView = (View) fc.get(activity);
      if (canvasView != null) {
        undoHealMethod = canvasView.getClass().getMethod("undoHeal");
      }
    } catch (Throwable ignored) {
    }
    try {
      Field fs = cls.getDeclaredField("stockBrowser");
      fs.setAccessible(true);
      stockBrowser = fs.get(activity);
    } catch (Throwable ignored) {
    }
    try {
      recipeField = cls.getDeclaredField("recipe");
      recipeField.setAccessible(true);
      Object r = recipeField.get(activity);
      if (r != null) {
        toCompactMethod = r.getClass().getDeclaredMethod("toCompactString");
        toCompactMethod.setAccessible(true);
        fromCompactMethod = r.getClass().getDeclaredMethod("fromCompactString", String.class);
        fromCompactMethod.setAccessible(true);
      }
    } catch (Throwable ignored) {
    }
    try {
      scheduleGradeMethod = cls.getDeclaredMethod("scheduleGrade", boolean.class);
      scheduleGradeMethod.setAccessible(true);
    } catch (Throwable ignored) {
    }
    try {
      onTopActionMethod = cls.getDeclaredMethod("onTopAction", int.class);
      onTopActionMethod.setAccessible(true);
    } catch (Throwable ignored) {
    }
    try {
      refreshStockMethod = cls.getDeclaredMethod("refreshStockLabel");
      refreshStockMethod.setAccessible(true);
    } catch (Throwable ignored) {
    }
  }

  private void rebuildParams() {
    paramRow.removeAllViews();
    for (int i = 0; i < PARAM_NAMES.length; i++) {
      final int idx = i;
      TextView chip = GlassModeSheets.choiceChip(activity, PARAM_NAMES[i], idx == selectedParam);
      chip.setMinimumHeight(dp(40));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
      lp.setMargins(0, 0, dp(6), 0);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            selectedParam = idx;
            rebuildParams();
            refreshRuler();
          });
      paramRow.addView(chip, lp);
    }
  }

  private void refreshRuler() {
    Object recipe = getRecipe();
    if (recipe == null) return;
    String field;
    float min;
    float max;
    float step;
    float defVal;
    if (selectedParam == 0) {
      field = "ev"; min = -2.5f; max = 2.5f; step = 0.05f; defVal = 0f;
    } else if (selectedParam == 1) {
      field = "contrast"; min = -1f; max = 1f; step = 0.02f; defVal = 0f;
    } else if (selectedParam == 2) {
      field = "warmth"; min = -1f; max = 1f; step = 0.02f; defVal = 0f;
    } else if (selectedParam == 3) {
      field = "fade"; min = 0f; max = 1f; step = 0.02f; defVal = 0f;
    } else if (selectedParam == 4) {
      field = "grain"; min = 0f; max = 2f; step = 0.05f; defVal = 1f;
    } else {
      field = "halation"; min = 0f; max = 2f; step = 0.05f; defVal = 1f;
    }
    float cur = HyperionAdapter.getObjFloat(recipe, field, defVal);
    updateValueLabel(selectedParam, cur);

    final boolean[] pushed = {false};
    ruler.configure(min, max, step, defVal, cur);
    ruler.setOnValueChangeListener(
        (v, dragging) -> {
          if (dragging && !pushed[0]) {
            pushed[0] = true;
            pushUndoSnapshot();
          } else if (!dragging) {
            pushed[0] = false;
          }
          Object rec = getRecipe();
          if (rec != null) {
            HyperionAdapter.setObjFloat(rec, field, v);
            updateValueLabel(selectedParam, v);
            scheduleGrade(false);
          }
        });
  }

  private void updateValueLabel(int param, float v) {
    if (param == 0) {
      valueLabel.setText(String.format(Locale.US, "EXPOSURE  %+.2f EV", v));
    } else if (param == 4 || param == 5) {
      valueLabel.setText(
          String.format(Locale.US, "%s  %d%%", PARAM_NAMES[param].toUpperCase(Locale.US), Math.round(v * 100f)));
    } else {
      valueLabel.setText(
          String.format(Locale.US, "%s  %+.0f%%", PARAM_NAMES[param].toUpperCase(Locale.US), v * 100f));
    }
  }

  private void toggleFullLegacyDock() {
    showingLegacyDock = !showingLegacyDock;
    if (legacyDock != null) {
      legacyDock.setVisibility(showingLegacyDock ? View.VISIBLE : View.GONE);
    }
    if (glassDock != null) {
      glassDock.setVisibility(showingLegacyDock ? View.GONE : View.VISIBLE);
    }
    // Re-show rotate/crop bar too when legacy dock is shown so Paste Roll & back-switch stay easy
    ViewGroup content = activity.findViewById(android.R.id.content);
    if (content != null && content.getChildAt(0) instanceof LinearLayout) {
      LinearLayout col = (LinearLayout) content.getChildAt(0);
      if (col.getChildCount() >= 3) {
        col.getChildAt(2).setVisibility(showingLegacyDock ? View.VISIBLE : View.GONE);
      }
    }
  }

  private void showStockPicker() {
    if (stockBrowser == null) return;
    pushUndoSnapshot();
    int curLook = HyperionAdapter.getObjInt(getRecipe(), "lookIndex", 24);
    try {
      Method show = stockBrowser.getClass().getDeclaredMethod("show", int.class);
      show.setAccessible(true);
      show.invoke(stockBrowser, curLook);
    } catch (Throwable ignored) {
    }
  }

  private void pushUndoSnapshot() {
    Object r = getRecipe();
    if (r == null || toCompactMethod == null) return;
    try {
      String compact = (String) toCompactMethod.invoke(r);
      if (compact != null && (undoStack.isEmpty() || !compact.equals(undoStack.peek()))) {
        if (undoStack.size() >= 24) undoStack.removeLast();
        undoStack.push(compact);
        updateUndoUi();
      }
    } catch (Throwable ignored) {
    }
  }

  private void performUndo() {
    if (undoStack.isEmpty() || fromCompactMethod == null || recipeField == null) return;
    try {
      String prev = undoStack.pop();
      Object restored = fromCompactMethod.invoke(null, prev);
      if (restored != null) {
        recipeField.set(activity, restored);
        if (refreshStockMethod != null) refreshStockMethod.invoke(activity);
        if (legacyDock != null) {
          try {
            legacyDock.getClass().getMethod("setRecipe", restored.getClass()).invoke(legacyDock, restored);
          } catch (Throwable ignored) {
          }
        }
        refreshRuler();
        scheduleGrade(false);
      }
      updateUndoUi();
    } catch (Throwable t) {
      Log.w(TAG, "Undo failed", t);
    }
  }

  private void updateUndoUi() {
    if (undoBtn == null) return;
    boolean has = !undoStack.isEmpty();
    undoBtn.setTextColor(has ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_MUTED);
    undoBtn.setAlpha(has ? 1f : 0.45f);
  }

  private Object getRecipe() {
    if (recipeField == null) return null;
    try {
      return recipeField.get(activity);
    } catch (Throwable ignored) {
      return null;
    }
  }

  private void scheduleGrade(boolean forceUpload) {
    if (scheduleGradeMethod == null) return;
    try {
      scheduleGradeMethod.invoke(activity, forceUpload);
    } catch (Throwable ignored) {
    }
  }

  private void invokeTopAction(int id) {
    if (onTopActionMethod == null) return;
    try {
      onTopActionMethod.invoke(activity, id);
    } catch (Throwable ignored) {
    }
  }

  private void addDockBtn(LinearLayout row, String txt, Runnable action) {
    TextView btn = GlassModeSheets.choiceChip(activity, txt, false);
    btn.setMinimumHeight(dp(44));
    btn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          action.run();
        });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
    lp.setMargins(dp(3), dp(4), dp(3), 0);
    row.addView(btn, lp);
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
