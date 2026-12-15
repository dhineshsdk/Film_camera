package studio;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;

final class LiveDesk {
  private final Studio.Finder f;
  private final Activity a;
  private final LinearLayout desk, body;
  private final TextView[] tabs = new TextView[3];
  private final SharedPreferences stocks;
  private final List<Stock> looks = new ArrayList<>();
  private int page, filter, parameter;
  private int alternate = -1;
  private final String[] categories = {
    "Selected",
    "★ Saved",
    "Recent",
    "C-41",
    "Cinema",
    "Slide",
    "B&W",
    "Paper",
    "Digital",
    "Fuji",
    "Creative"
  };
  private final String[] names = {"EV", "Grain", "Halation"};
  private final String[] ids = {"seek_ev", "seek_grain", "seek_halation"};
  private final int[] defaults = {20, 100, 100};
  private final int[] featured = {24, 19, 87, 40, 52, 76, 62, 110, 97};

  private static class Stock {
    int index, group, iso;
    String title;
    int[] colors = new int[6];
  }

  LiveDesk(Studio.Finder finder) {
    f = finder;
    a = f.a;
    stocks = a.getSharedPreferences("stocks", 0);
    desk = column();
    body = column();
    desk.setBackground(f.surface(0xfb111215, 18, 0xff303237));
    desk.setPadding(dp(6), dp(2), dp(6), dp(5));
    LinearLayout bar = line();
    desk.addView(bar);
    String[] labels = {"Film", "Grade", "Camera"};
    for (int i = 0; i < 3; i++) {
      final int k = i;
      tabs[i] = key(labels[i], x -> show(k));
      bar.addView(tabs[i], weight(42));
    }
    TextView close = key("×", x -> hide());
    close.setTextSize(23);
    close.setContentDescription("Close quick controls");
    bar.addView(close, dp(46), dp(42));
    desk.addView(body, -1, dp(166));
    LinearLayout parent = (LinearLayout) f.v("bottom_bar");
    parent.addView(desk, parent.getChildCount() - 2, new LinearLayout.LayoutParams(-1, -2));
    desk.setVisibility(View.GONE);
  }

  int dp(int x) {
    return f.dp(x);
  }

  LinearLayout line() {
    LinearLayout l = new LinearLayout(a);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  LinearLayout column() {
    LinearLayout l = line();
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout.LayoutParams weight(int h) {
    return new LinearLayout.LayoutParams(0, dp(h), 1);
  }

  TextView key(String title, View.OnClickListener l) {
    TextView t = f.text(title, 13, f.paper);
    t.setOnClickListener(l);
    t.setBackgroundResource(android.R.drawable.list_selector_background);
    return t;
  }

  boolean open() {
    return desk.getVisibility() == View.VISIBLE;
  }

  void hide() {
    desk.setVisibility(View.GONE);
    f.refresh();
  }

  void show(int n) {
    page = n;
    body.removeAllViews();
    f.v("strip_stocks").setVisibility(View.GONE);
    for (int i = 0; i < 3; i++) {
      tabs[i].setTextColor(n == i ? f.amber : 0xffa9acb6);
      tabs[i].setSelected(n == i);
    }
    if (n == 0) film();
    else if (n == 1) grade();
    else camera();
    desk.setVisibility(View.VISIBLE);
    f.refresh();
  }

  void toggle() {
    if (open()) hide();
    else show(page);
  }

  private void load() throws IOException {
    if (!looks.isEmpty()) return;
    try (BufferedReader in =
            new BufferedReader(
                new InputStreamReader(a.getAssets().open("looks_index.tsv"), "UTF-8"));
        DataInputStream rgb = new DataInputStream(a.getAssets().open("look_swatches.bin"))) {
      byte[] header = new byte[10];
      rgb.readFully(header);
      if (header[8] != 6) throw new IOException("Unknown swatch format");
      String line;
      while ((line = in.readLine()) != null) {
        String[] p = line.split("\t");
        Stock s = new Stock();
        s.index = Integer.parseInt(p[0]);
        s.group = Integer.parseInt(p[1]);
        s.title = p[3];
        s.iso = Integer.parseInt(p[4]);
        for (int i = 0; i < 6; i++)
          s.colors[i] =
              Color.rgb(rgb.readUnsignedByte(), rgb.readUnsignedByte(), rgb.readUnsignedByte());
        rgb.readUnsignedShort();
        looks.add(s);
      }
    }
  }

  private int active() {
    try {
      Method m = a.getClass().getDeclaredMethod("activeLookIndex");
      m.setAccessible(true);
      return (Integer) m.invoke(a);
    } catch (ReflectiveOperationException e) {
      return -1;
    }
  }

  // The pinned APK's own picker callback updates renderer, exposure metadata and labels together.
  private void pick(int id) {
    if (id < 0 || id >= looks.size()) return;
    int previous = active();
    try {
      Class<?> listener = Class.forName("com.s24film.camera.MainActivity$LookPicked");
      Constructor<?> ctor = listener.getDeclaredConstructor(a.getClass());
      ctor.setAccessible(true);
      Method m = listener.getDeclaredMethod("onLookPicked", int.class);
      m.setAccessible(true);
      m.invoke(ctor.newInstance(a), id);
    } catch (ReflectiveOperationException e) {
      android.util.Log.e("Studio", "Open original film picker", e);
      f.v("btn_film").performClick();
      return;
    }
    if (previous != id) alternate = previous;
    LinkedHashSet<String> history = new LinkedHashSet<>();
    history.add("" + id);
    for (String x : stocks.getString("recent", "").split(","))
      if (!x.isEmpty() && history.size() < 12) history.add(x);
    stocks.edit().putInt("last", id).putString("recent", String.join(",", history)).apply();
    show(0);
  }

  private boolean isFeatured(int id) {
    for (int x : featured) if (x == id) return true;
    return false;
  }

  private void film() {
    try {
      load();
    } catch (IOException | NumberFormatException e) {
      looks.clear();
      body.addView(key("Open film browser", x -> f.v("btn_film").performClick()), -1, dp(56));
      return;
    }
    final int current = active();
    Set<String> saved = new HashSet<>(stocks.getStringSet("fav", Collections.emptySet()));
    LinearLayout filters = line();
    HorizontalScrollView scroll = new HorizontalScrollView(a);
    scroll.setHorizontalScrollBarEnabled(false);
    scroll.addView(filters);
    for (int i = 0; i < categories.length; i++) {
      final int n = i;
      TextView t =
          key(
              categories[i],
              x -> {
                filter = n;
                show(0);
              });
      t.setTextColor(i == filter ? f.amber : 0xffbdc0c6);
      t.setPadding(dp(10), 0, dp(10), 0);
      filters.addView(t, -2, dp(38));
      if (i == filter) scroll.post(() -> scroll.scrollTo(t.getLeft() - dp(35), 0));
    }
    body.addView(scroll, -1, -2);
    LinkedHashSet<Integer> list = new LinkedHashSet<>();
    if (filter == 0) {
      if (current >= 0 && !isFeatured(current)) list.add(current);
      for (int i : featured) list.add(i);
    } else if (filter == 2) {
      for (String x : stocks.getString("recent", "").split(",")) {
        try {
          list.add(Integer.parseInt(x));
        } catch (NumberFormatException ignored) {
        }
      }
    } else
      for (Stock s : looks)
        if (filter == 1 ? saved.contains("" + s.index) : s.group == filter - 3) list.add(s.index);
    HorizontalScrollView rail = new HorizontalScrollView(a);
    rail.setHorizontalScrollBarEnabled(false);
    LinearLayout cards = line();
    rail.addView(cards);
    for (int id : list) {
      if (id < 0 || id >= looks.size()) continue;
      Stock s = looks.get(id);
      LinearLayout card = column();
      card.setPadding(dp(9), dp(6), dp(9), dp(6));
      card.setBackground(f.surface(0xff202227, 12, id == current ? f.amber : 0xff313238));
      LinearLayout palette = line();
      for (int c : s.colors) {
        View sample = new View(a);
        sample.setBackgroundColor(c);
        palette.addView(sample, weight(12));
      }
      card.addView(palette, -1, dp(12));
      TextView label = f.text(s.title, 12, f.paper);
      label.setMaxLines(2);
      label.setEllipsize(android.text.TextUtils.TruncateAt.END);
      label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      card.addView(label, -1, dp(37));
      TextView iso =
          f.text(
              (saved.contains("" + id) ? "★   " : "") + (s.iso > 0 ? "ISO " + s.iso : "Auto ISO"),
              11,
              id == current ? f.amber : 0xffb2b6bf);
      iso.setGravity(Gravity.START);
      card.addView(iso);
      card.setOnClickListener(x -> pick(id));
      card.setOnLongClickListener(
          x -> {
            favorite(id);
            return true;
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(134), dp(82));
      lp.setMargins(dp(3), 0, dp(3), 0);
      cards.addView(card, lp);
      if (id == current) rail.post(() -> rail.scrollTo(card.getLeft() - dp(8), 0));
    }
    if (cards.getChildCount() == 0)
      cards.addView(
          f.text(
              filter == 1 ? "Hold a film to save it here" : "Pick a film to start your history",
              14,
              0xffb9bbc0),
          dp(330),
          dp(82));
    body.addView(rail, -1, dp(82));
    LinearLayout foot = line();
    TextView star =
        key(saved.contains("" + current) ? "★ Saved" : "☆ Save", x -> favorite(current));
    star.setEnabled(current >= 0);
    star.setAlpha(current < 0 ? .4f : 1f);
    foot.addView(star, weight(44));
    TextView compare = key("A / B", x -> pick(alternate));
    compare.setEnabled(alternate >= 0);
    compare.setAlpha(alternate < 0 ? .4f : 1f);
    compare.setContentDescription("Switch to previous film");
    foot.addView(compare, weight(44));
    foot.addView(
        key(
            "All " + looks.size() + "  ›",
            x -> {
              hide();
              f.v("btn_film").performClick();
            }),
        weight(44));
    body.addView(foot);
  }

  private void favorite(int id) {
    Set<String> saved = new HashSet<>(stocks.getStringSet("fav", Collections.emptySet()));
    if (!saved.add("" + id)) saved.remove("" + id);
    stocks.edit().putStringSet("fav", saved).apply();
    show(0);
  }

  private void apply(int index, int p) {
    SeekBar real = (SeekBar) f.v(ids[index]);
    real.setProgress(p);
    if (index == 0) ((SeekBar.OnSeekBarChangeListener) a).onProgressChanged(real, p, true);
  }

  private void saveGrade() {
    SharedPreferences.Editor e = f.prefs.edit();
    for (int i = 0; i < 3; i++) e.putInt(ids[i], ((SeekBar) f.v(ids[i])).getProgress());
    e.apply();
    Toast.makeText(a, "Saved EV, grain and halation", Toast.LENGTH_SHORT).show();
    show(1);
  }

  private void grade() {
    LinearLayout bar = line();
    for (int i = 0; i < 3; i++) {
      final int n = i;
      TextView t =
          key(
              names[i],
              x -> {
                parameter = n;
                show(1);
              });
      if (n == parameter) t.setTextColor(f.amber);
      bar.addView(t, weight(38));
    }
    body.addView(bar);
    SeekBar real = (SeekBar) f.v(ids[parameter]);
    SeekBar slider = new SeekBar(a);
    slider.setMax(real.getMax());
    slider.setProgress(real.getProgress());
    slider.setProgressTintList(ColorStateList.valueOf(f.amber));
    slider.setThumbTintList(ColorStateList.valueOf(f.amber));
    slider.setContentDescription(names[parameter]);
    TextView value = f.text("", 15, f.amber);
    Runnable update =
        () ->
            value.setText(
                parameter == 0
                    ? String.format(Locale.US, "%+.1f EV", (real.getProgress() - 20) / 10f)
                    : real.getProgress() + "%");
    update.run();
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar b) {}

          public void onStopTrackingTouch(SeekBar b) {}

          public void onProgressChanged(SeekBar b, int p, boolean user) {
            apply(parameter, p);
            update.run();
          }
        });
    LinearLayout controls = line();
    int step = parameter == 0 ? 1 : 5;
    controls.addView(key("−", x -> slider.incrementProgressBy(-step)), dp(48), dp(48));
    controls.addView(slider, weight(48));
    controls.addView(key("+", x -> slider.incrementProgressBy(step)), dp(48), dp(48));
    body.addView(controls);
    LinearLayout foot = line();
    foot.addView(value, weight(44));
    foot.addView(
        key("Reset " + names[parameter], x -> slider.setProgress(defaults[parameter])), weight(44));
    body.addView(foot);
    LinearLayout memory = line();
    boolean exists = f.prefs.contains(ids[0]);
    TextView save =
        key(
            exists ? "Update grade" : "Save grade",
            x -> {
              if (!exists) saveGrade();
              else
                new android.app.AlertDialog.Builder(a)
                    .setTitle("Replace saved grade?")
                    .setMessage("Store the current exposure, grain and halation.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Replace", (d, b) -> saveGrade())
                    .show();
            });
    TextView recall =
        key(
            "Recall grade",
            x -> {
              for (int i = 0; i < 3; i++) apply(i, f.prefs.getInt(ids[i], defaults[i]));
              show(1);
            });
    recall.setEnabled(exists);
    recall.setAlpha(exists ? 1f : .4f);
    save.setTextColor(f.amber);
    recall.setTextColor(f.amber);
    memory.addView(save, weight(36));
    memory.addView(recall, weight(36));
    body.addView(memory);
  }

  private void camera() {
    String[] buttons = {
      "btn_save_raw", "btn_wb", "btn_film_iso", "btn_auto_gain", "btn_gate", "btn_frame_border"
    };
    LinearLayout row = null;
    for (int i = 0; i < buttons.length; i++) {
      if (i % 3 == 0) {
        row = line();
        body.addView(row);
      }
      TextView src = (TextView) f.v(buttons[i]);
      TextView t =
          key(
              src.getText().toString(),
              x -> {
                src.performClick();
                show(2);
              });
      t.setTextSize(12);
      f.style(t, src.isSelected());
      LinearLayout.LayoutParams lp = weight(50);
      lp.setMargins(dp(3), dp(4), dp(3), dp(4));
      row.addView(t, lp);
    }
    LinearLayout quick = line();
    String[] targets = {"btn_grid_level", "btn_top_timer", "btn_settings"};
    String timer = ((TextView) f.v("btn_top_timer")).getText().toString();
    String[] titles = {
      "Grid  " + ((TextView) f.v("btn_grid_level")).getText(),
      "Timer  " + (timer.isEmpty() ? "Off" : timer),
      "Settings  ›"
    };
    for (int i = 0; i < 3; i++) {
      final int n = i;
      TextView t =
          key(
              titles[n],
              x -> {
                if (n == 2) hide();
                f.v(targets[n]).performClick();
                if (n != 2) show(2);
              });
      t.setTextColor(f.amber);
      quick.addView(t, weight(48));
    }
    body.addView(quick);
  }
}
