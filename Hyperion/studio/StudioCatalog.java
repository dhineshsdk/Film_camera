package studio;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Off-UI-thread loader for all 243 packaged film profiles and calibrated swatches,
 * preserving existing "stocks" SharedPreferences (fav, recent, last).
 */
public final class StudioCatalog {
  public static final String[] COLLECTIONS = {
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

  public static final String[] FAMILY_FULL = {
    "C-41 Colour Negative",
    "ECN-2 Motion Picture",
    "E-6 / K-14 Slide Reversal",
    "Black & White Negative",
    "RA-4 / Silver Print Paper",
    "Digital Cinema Log",
    "Fujifilm Film Simulation",
    "Experimental / Instant / Expired"
  };

  public static final int[] FEATURED_IDS = {
    24, 19, 87, 40, 52, 76, 62, 110, 97
  };

  public static final class Stock {
    public int index;
    public int group;
    public String id;
    public String title;
    public int iso;
    public final int[] colors = new int[6];
    public String searchLower;
  }

  public interface Listener {
    void onLoaded(List<Stock> stocks);
  }

  private final Context appCtx;
  private final SharedPreferences prefs;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile List<Stock> cached = Collections.emptyList();
  private volatile boolean loading = false;

  public StudioCatalog(Context ctx) {
    this.appCtx = ctx.getApplicationContext();
    this.prefs = appCtx.getSharedPreferences("stocks", 0);
  }

  public List<Stock> getStocks() {
    return cached;
  }

  public boolean isLoaded() {
    return !cached.isEmpty();
  }

  public void loadAsync(final Listener cb) {
    if (!cached.isEmpty()) {
      if (cb != null) cb.onLoaded(cached);
      return;
    }
    if (loading) return;
    loading = true;
    io.execute(
        () -> {
          List<Stock> loaded = readFromAssets();
          cached = loaded;
          loading = false;
          if (cb != null) {
            main.post(() -> cb.onLoaded(loaded));
          }
        });
  }

  private List<Stock> readFromAssets() {
    List<Stock> list = new ArrayList<>(250);
    try (BufferedReader in =
            new BufferedReader(
                new InputStreamReader(appCtx.getAssets().open("looks_index.tsv"), "UTF-8"));
        DataInputStream rgb =
            new DataInputStream(appCtx.getAssets().open("look_swatches.bin"))) {
      byte[] header = new byte[10];
      rgb.readFully(header);
      if (header[8] != 6) throw new IOException("Unexpected swatch count: " + header[8]);
      String line;
      while ((line = in.readLine()) != null) {
        String[] p = line.split("\t");
        if (p.length < 5) continue;
        Stock s = new Stock();
        s.index = Integer.parseInt(p[0]);
        s.group = Integer.parseInt(p[1]);
        s.id = p[2];
        s.title = p[3];
        s.iso = Integer.parseInt(p[4]);
        for (int i = 0; i < 6; i++) {
          s.colors[i] =
              Color.rgb(
                  rgb.readUnsignedByte(), rgb.readUnsignedByte(), rgb.readUnsignedByte());
        }
        rgb.readUnsignedShort();
        String fam = s.group >= 0 && s.group < COLLECTIONS.length - 3 ? COLLECTIONS[s.group + 3] : "";
        s.searchLower =
            (s.title + " " + s.id.replace('_', ' ') + " iso " + s.iso + " " + fam)
                .toLowerCase(Locale.US);
        list.add(s);
      }
    } catch (Throwable t) {
      android.util.Log.e("StudioCatalog", "Failed reading look assets", t);
    }
    return Collections.unmodifiableList(list);
  }

  public Stock findByIndex(int index) {
    List<Stock> list = cached;
    if (index >= 0 && index < list.size()) {
      Stock s = list.get(index);
      if (s.index == index) return s;
    }
    for (Stock s : list) {
      if (s.index == index) return s;
    }
    return null;
  }

  public Set<String> getFavorites() {
    return new HashSet<>(prefs.getStringSet("fav", Collections.emptySet()));
  }

  public boolean isFavorite(int lookIndex) {
    return lookIndex >= 0 && prefs.getStringSet("fav", Collections.emptySet()).contains(String.valueOf(lookIndex));
  }

  public boolean toggleFavorite(int lookIndex) {
    if (lookIndex < 0) return false;
    Set<String> set = getFavorites();
    String key = String.valueOf(lookIndex);
    boolean nowFav;
    if (set.contains(key)) {
      set.remove(key);
      nowFav = false;
    } else {
      set.add(key);
      nowFav = true;
    }
    prefs.edit().putStringSet("fav", set).apply();
    return nowFav;
  }

  public void recordRecent(int lookIndex) {
    if (lookIndex < 0) return;
    LinkedHashSet<String> history = new LinkedHashSet<>();
    history.add(String.valueOf(lookIndex));
    for (String x : prefs.getString("recent", "").split(",")) {
      if (!x.isEmpty() && history.size() < 12) {
        history.add(x);
      }
    }
    prefs.edit().putInt("last", lookIndex).putString("recent", String.join(",", history)).apply();
  }

  public List<Integer> getRecentIndices() {
    List<Integer> out = new ArrayList<>();
    for (String x : prefs.getString("recent", "").split(",")) {
      if (!x.isEmpty()) {
        try {
          out.add(Integer.parseInt(x));
        } catch (NumberFormatException ignored) {
        }
      }
    }
    return out;
  }

  public boolean isFeatured(int id) {
    for (int f : FEATURED_IDS) {
      if (f == id) return true;
    }
    return false;
  }

  public List<Stock> filter(int collectionIdx, String query, int activeIndex) {
    List<Stock> all = cached;
    if (all.isEmpty()) return Collections.emptyList();
    String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
    if (!q.isEmpty()) {
      List<Stock> matches = new ArrayList<>();
      for (Stock s : all) {
        if (s.searchLower.contains(q)) matches.add(s);
      }
      return matches;
    }

    List<Stock> out = new ArrayList<>();
    if (collectionIdx == 0) {
      Stock cur = findByIndex(activeIndex);
      if (cur != null && !isFeatured(activeIndex)) out.add(cur);
      for (int id : FEATURED_IDS) {
        Stock s = findByIndex(id);
        if (s != null) out.add(s);
      }
      return out;
    }
    if (collectionIdx == 1) {
      Set<String> favs = getFavorites();
      for (Stock s : all) {
        if (favs.contains(String.valueOf(s.index))) out.add(s);
      }
      return out;
    }
    if (collectionIdx == 2) {
      for (int id : getRecentIndices()) {
        Stock s = findByIndex(id);
        if (s != null) out.add(s);
      }
      return out;
    }
    int group = collectionIdx - 3;
    for (Stock s : all) {
      if (s.group == group) out.add(s);
    }
    return out;
  }

  public static String describeConditions(Stock s) {
    if (s == null) return "Linear reference scene without film curve emulation.";
    String lower = s.title.toLowerCase(Locale.US);
    if (lower.contains("500t") || lower.contains("800t") || lower.contains("tungsten") || lower.contains("100t")) {
      return "Tungsten-balanced stock (~3200K). Excels under practical indoor bulbs, neon, and dusk city light; use Auto/Warm WB or +0.3 EV for rich shadow density.";
    }
    if (lower.contains("push")) {
      return "Pushed emulsion with elevated midtone contrast and pronounced grain. Ideal for dim interiors, street nights, and fast shutter speeds.";
    }
    if (lower.contains("pull")) {
      return "Pulled emulsion with softer shadow contrast and delicate highlight roll-off. Best in harsh noon sun or bright portrait lighting.";
    }
    if (lower.contains("expired")) {
      return "Aged base fog and subtle color crossover. Shoot +0.3 to +0.7 EV over meter in diffused daylight or nostalgic overcast scenes.";
    }
    if (s.group == 2) {
      return "Reversal slide stock with tight highlight latitude and crisp saturation. Meter carefully for highlights (-0.3 EV in bright sun) for rich chromes.";
    }
    if (s.group == 3) {
      return "Panchromatic monochrome emulsion. Responds expressively to directional side light, window contrast, and +0.3 EV for dense shadow separation.";
    }
    if (s.group == 1) {
      return "Cinema motion-picture negative with wide highlight latitude and soft roll-off. Suited to mixed lighting, skin tones, and cinematic contrast.";
    }
    if (s.group == 5) {
      return "Digital cinema colour pipeline tuned for wide dynamic range and neutral skin rendering across daylight and tungsten setups.";
    }
    if (s.group == 6) {
      return "Balanced negative-inspired colour rendering with sculpted midtones for everyday street, travel, and environmental portraiture.";
    }
    if (s.iso > 0 && s.iso <= 160) {
      return "Fine-grain daylight stock (ISO " + s.iso + "). Optimal in bright outdoor sun, studio strobes, or tripod landscapes with clean highlight roll-off.";
    }
    if (s.iso >= 800) {
      return "High-sensitivity stock (ISO " + s.iso + "). Built for dusk, indoor ambient light, and handheld telephoto work without tripod support.";
    }
    return "All-round daylight negative (ISO " + (s.iso > 0 ? s.iso : 400) + "). Generous highlight latitude for natural skin, overcast portraits, and sunlit architecture.";
  }
}
