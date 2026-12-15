package studio;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.WeakHashMap;

public final class Studio extends Application implements Application.ActivityLifecycleCallbacks {
  private final WeakHashMap<Activity, FinderMatch> matches = new WeakHashMap<>();
  private final WeakHashMap<Activity, HybridFinder> v8Finders = new WeakHashMap<>();
  private final WeakHashMap<Activity, GlassFinder> glassFinders = new WeakHashMap<>();
  private final WeakHashMap<Activity, GlassDarkroomHost> darkroomHosts = new WeakHashMap<>();
  private final WeakHashMap<Activity, GlassGalleryHost> galleryHosts = new WeakHashMap<>();

  public void onCreate() {
    super.onCreate();
    com.s24film.camera.FilmResponse.init(getAssets());
    registerActivityLifecycleCallbacks(this);
  }

  public void onActivityCreated(Activity a, Bundle b) {}

  public void onActivityPostCreated(Activity a, Bundle b) {
    String cls = a.getClass().getName();
    int uiMode = GlassTokens.getUiMode(a);
    if ("com.s24film.camera.MainActivity".equals(cls)) {
      matches.put(a,StillWorker.attach(a));
      if (uiMode == GlassTokens.UI_MODE_GLASS) {
        GlassFinder gf = new GlassFinder(a);
        glassFinders.put(a, gf);
        gf.install();
      } else if (uiMode == GlassTokens.UI_MODE_HYBRID_80) {
        HybridFinder finder = new HybridFinder(a);
        v8Finders.put(a, finder);
        finder.install();
      } else {
        new Finder(a).install();
      }
    } else if ("com.s24film.camera.EditorActivity".equals(cls) && uiMode == GlassTokens.UI_MODE_GLASS) {
      GlassDarkroomHost dh = new GlassDarkroomHost(a);
      darkroomHosts.put(a, dh);
      dh.install();
    } else if ("com.s24film.camera.LibraryActivity".equals(cls) && uiMode == GlassTokens.UI_MODE_GLASS) {
      GlassGalleryHost gh = new GlassGalleryHost(a);
      galleryHosts.put(a, gh);
      gh.install();
    }
  }

  public void onActivityStarted(Activity a) {}

  public void onActivityResumed(Activity a) {
    FinderMatch match=matches.get(a);
    if(match!=null)match.resume();
    GlassFinder gf = glassFinders.get(a);
    if (gf != null) gf.onResume();
    HybridFinder finder = v8Finders.get(a);
    if (finder != null) finder.onResume();
    GlassGalleryHost gh = galleryHosts.get(a);
    if (gh != null) gh.onResume();
  }

  public void onActivityPaused(Activity a) {
    FinderMatch match=matches.get(a);
    if(match!=null)match.pause();
    GlassFinder gf = glassFinders.get(a);
    if (gf != null) gf.onPause();
    HybridFinder finder = v8Finders.get(a);
    if (finder != null) finder.onPause();
  }

  public void onActivityStopped(Activity a) {}

  public void onActivitySaveInstanceState(Activity a, Bundle b) {}

  public void onActivityDestroyed(Activity a) {
    matches.remove(a);
    GlassFinder gf = glassFinders.remove(a);
    if (gf != null) gf.onDestroy();
    HybridFinder finder = v8Finders.remove(a);
    if (finder != null) finder.onDestroy();
    darkroomHosts.remove(a);
    GlassGalleryHost gh = galleryHosts.remove(a);
    if (gh != null) gh.onDestroy();
  }

  static final class Finder {
    final Activity a;
    final SharedPreferences prefs;
    final int amber = 0xffffc55c, ink = 0xff151619, paper = 0xfff5f1e9;
    TextView shortcut;
    LiveDesk desk;
    final String[][] actions = {
      {"Adjust", "strip_stocks"}, {"Recipes", "btn_quick_recipes"}, {"Frame", "btn_quick_frame"},
      {"Scopes", "btn_quick_scopes"}, {"Lighting", "btn_quick_light"},
      {"Optics", "btn_quick_optics"},
      {"Director", "btn_quick_deck"}, {"Split", "btn_quick_split"}, {"Lab", "btn_quick_lab"}
    };

    Finder(Activity activity) {
      a = activity;
      prefs = a.getSharedPreferences("studio_ui", 0);
    }

    View v(String id) {
      return a.findViewById(a.getResources().getIdentifier(id, "id", "com.s24film.camera"));
    }

    int dp(int n) {
      return Math.round(n * a.getResources().getDisplayMetrics().density);
    }

    GradientDrawable surface(int bg, int radius, int border) {
      GradientDrawable d = new GradientDrawable();
      d.setColor(bg);
      d.setCornerRadius(dp(radius));
      d.setStroke(dp(1), border);
      return d;
    }

    TextView text(String label, int size, int color) {
      TextView t = new TextView(a);
      t.setText(label);
      t.setTextSize(size);
      t.setTextColor(color);
      t.setTypeface(Typeface.create("sans-serif-medium", 0));
      t.setGravity(Gravity.CENTER);
      return t;
    }

    void style(TextView t, boolean active) {
      t.setTextColor(active ? ink : paper);
      t.setBackground(
          new RippleDrawable(
              android.content.res.ColorStateList.valueOf(0x33ffffff),
              surface(active ? amber : 0xf3222429, 14, active ? amber : 0xff373a40),
              null));
    }

    void install() {
      if (v("strip_stocks") == null) return;
      LinearLayout row = (LinearLayout) v("btn_tools").getParent();
      for (String id : new String[] {"btn_tools", "btn_quick_recipes", "btn_quick_scopes"})
        v(id).setVisibility(View.GONE);
      row.setPadding(dp(6), dp(3), dp(6), dp(3));
      shortcut = text("", 12, paper);
      shortcut.setOnClickListener(x -> run(prefs.getInt("pin", 0)));
      shortcut.setOnLongClickListener(
          x -> {
            panel();
            return true;
          });
      row.addView(shortcut, 0, new LinearLayout.LayoutParams(dp(65), dp(44)));
      TextView tools = text("Tools", 12, paper);
      style(tools, false);
      tools.setOnClickListener(x -> panel());
      row.addView(tools, new LinearLayout.LayoutParams(dp(65), dp(44)));
      LinearLayout lens = (LinearLayout) v("btn_1x").getParent();
      for (int i = 0; i < lens.getChildCount(); i++) {
        TextView t = (TextView) lens.getChildAt(i);
        t.setPadding(0, 0, 0, 0);
        t.setTextSize(12);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(41), dp(41)));
      }
      lens.setBackground(surface(0xe8111215, 24, 0xff35363b));
      LinearLayout modes = (LinearLayout) v("mode_strip");
      modes.getLayoutParams().height = dp(48);
      ((View) modes.getParent()).getLayoutParams().height = dp(48);
      modes.setPadding(dp(6), 0, dp(6), 0);
      for (int i = 0; i < modes.getChildCount(); i++) {
        TextView t = (TextView) modes.getChildAt(i);
        t.setPadding(dp(7), 0, dp(7), 0);
        t.setLetterSpacing(.065f);
        t.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(48), 1));
      }
      v("strip_stocks").setVisibility(View.GONE);
      desk = new LiveDesk(this);

      TextView cryo = (TextView) v("tv_cryo_badge");
      cryo.addTextChangedListener(
          new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            public void afterTextChanged(android.text.Editable s) {}

            public void onTextChanged(CharSequence s, int start, int before, int count) {
              thermal();
            }
          });
      thermal();
      refresh();
    }

    void thermal() {
      TextView badge = (TextView) v("tv_cryo_badge");
      String state = badge.getText().toString();
      boolean warn = state.endsWith("WARM") || state.endsWith("CRYO");
      badge.setVisibility(warn || prefs.getBoolean("stats", false) ? View.VISIBLE : View.GONE);
    }

    void refresh() {
      int pin = prefs.getInt("pin", 0);
      shortcut.setText(actions[pin][0]);
      style(shortcut, pin == 0 && desk.open());
      shortcut.setContentDescription(actions[pin][0] + ". Hold to customize.");
    }

    void run(int n) {
      View control = v(actions[n][1]);
      if (n == 0) {
        desk.toggle();
      } else {
        desk.hide();
        control.performClick();
      }
    }

    void panel() {
      desk.hide();
      Dialog d = new Dialog(a, android.R.style.Theme_Material_Dialog_NoActionBar);
      ScrollView scroll = new ScrollView(a);
      LinearLayout sheet = new LinearLayout(a);
      sheet.setOrientation(LinearLayout.VERTICAL);
      sheet.setPadding(dp(18), dp(12), dp(18), dp(28));
      sheet.setBackground(surface(0xff131418, 26, 0xff33353a));
      scroll.addView(sheet);
      LinearLayout head = new LinearLayout(a);
      head.setGravity(Gravity.CENTER_VERTICAL);
      TextView title = text("Studio tools", 23, paper);
      title.setGravity(Gravity.START);
      head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
      TextView done = text("Done", 15, amber);
      done.setOnClickListener(x -> d.dismiss());
      head.addView(done, dp(60), dp(48));
      sheet.addView(head);
      TextView hint = text("Hold a tool below to pin it beside the lenses.", 13, 0xffb2b4bc);
      hint.setGravity(Gravity.START);
      sheet.addView(hint);
      LinearLayout quick = new LinearLayout(a);
      String[] labels = {"Film", "Grade", "Camera"};
      for (int i = 0; i < 3; i++) {
        int index = i;
        TextView t = text(labels[i], 15, amber);
        t.setOnClickListener(
            x -> {
              d.dismiss();
              desk.show(index);
            });
        quick.addView(t, new LinearLayout.LayoutParams(0, dp(50), 1));
      }
      sheet.addView(quick);
      String[] groups = {"FILM & FRAMING", "EXPOSURE & LIGHT", "CREATIVE"};
      for (int g = 0; g < 3; g++) {
        TextView section = text(groups[g], 11, amber);
        section.setLetterSpacing(.14f);
        section.setGravity(Gravity.START | Gravity.BOTTOM);
        section.setPadding(dp(4), 0, 0, dp(8));
        sheet.addView(section, -1, dp(48));
        LinearLayout line = new LinearLayout(a);
        sheet.addView(line);
        for (int j = 0; j < 3; j++) {
          final int n = g * 3 + j;
          TextView key = text(actions[n][0], 14, paper);
          boolean pinned = n == prefs.getInt("pin", 0);
          style(key, pinned);
          key.setStateDescription(pinned ? "Pinned" : "Hold to pin");
          key.setOnClickListener(
              x -> {
                d.dismiss();
                run(n);
              });
          key.setOnLongClickListener(
              x -> {
                prefs.edit().putInt("pin", n).apply();
                refresh();
                d.dismiss();
                Toast.makeText(a, actions[n][0] + " pinned", Toast.LENGTH_SHORT).show();
                return true;
              });
          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1);
          lp.setMargins(dp(3), 0, dp(3), 0);
          line.addView(key, lp);
        }
      }
      LinearLayout options = new LinearLayout(a);
      TextView stats = text("Performance HUD", 13, paper);
      style(stats, prefs.getBoolean("stats", false));
      stats.setOnClickListener(
          x -> {
            boolean on = !prefs.getBoolean("stats", false);
            prefs.edit().putBoolean("stats", on).apply();
            thermal();
            style(stats, on);
          });
      TextView classic = text("Classic film strip", 13, paper);
      View strip = v("strip_stocks");
      style(classic, strip.getVisibility() == View.VISIBLE);
      classic.setOnClickListener(
          x -> {
            desk.hide();
            strip.setVisibility(strip.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            d.dismiss();
          });
      for (TextView option : new TextView[] {stats, classic}) {
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, dp(46), 1);
        gap.setMargins(dp(3), dp(18), dp(3), 0);
        options.addView(option, gap);
      }
      sheet.addView(options);

      TextView tryGlass = text("Enable Magix Glass UI", 14, 0xFFFFCD81);
      tryGlass.setBackground(surface(0xff1b1d21, 14, 0x55ffffff));
      tryGlass.setOnClickListener(
          x -> {
            d.dismiss();
            GlassTokens.setUiMode(a, GlassTokens.UI_MODE_GLASS);
            a.recreate();
          });
      LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(-1, dp(48));
      gLp.setMargins(dp(3), dp(12), dp(3), 0);
      sheet.addView(tryGlass, gLp);

      TextView tryV8 = text("Enable Studio 8.0 Hybrid UI", 14, amber);
      tryV8.setBackground(surface(0xff1b2229, 14, 0xff52dce2));
      tryV8.setOnClickListener(
          x -> {
            d.dismiss();
            GlassTokens.setUiMode(a, GlassTokens.UI_MODE_HYBRID_80);
            a.recreate();
          });
      LinearLayout.LayoutParams v8Lp = new LinearLayout.LayoutParams(-1, dp(48));
      v8Lp.setMargins(dp(3), dp(8), dp(3), 0);
      sheet.addView(tryV8, v8Lp);

      TextView settings = text("All camera settings  ›", 15, paper);
      settings.setOnClickListener(
          x -> {
            d.dismiss();
            v("btn_settings").performClick();
          });
      sheet.addView(settings, -1, dp(62));
      d.setContentView(scroll);
      Window w = d.getWindow();
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setGravity(Gravity.BOTTOM);
      w.setDimAmount(.48f);
      d.show();
      w.setLayout(-1, -2);
    }
  }
}
