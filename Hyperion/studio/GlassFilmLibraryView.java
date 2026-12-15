package studio;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Magix Glass Screen 07: Full-screen Film library with live search, category pills,
 * 2-column calibrated swatch cards across all 243 packaged profiles, Favorites,
 * Recent stocks, recommended shooting conditions, and Return to finder CTA.
 */
public final class GlassFilmLibraryView extends FrameLayout {
  private final Activity activity;
  private final HyperionAdapter adapter;
  private final StudioCatalog catalog;
  private final CameraUiState state;
  private final IntConsumer onSelectStock;
  private final Runnable onClose;

  private final List<StudioCatalog.Stock> visible = new ArrayList<>();
  private int selectedCategory = -1; // -1 = All, 0..N = StudioCatalog.COLLECTIONS
  private String searchQuery = "";

  private LinearLayout rootCol;
  private LinearLayout chipRow;
  private TextView countBadge;
  private GridView grid;
  private StockAdapter gridAdapter;
  private TextView conditionInfo;
  private EditText searchBox;
  private TextView returnBtn;

  public GlassFilmLibraryView(
      Activity activity,
      HyperionAdapter adapter,
      StudioCatalog catalog,
      CameraUiState state,
      IntConsumer onSelectStock,
      Runnable onClose) {
    super(activity);
    this.activity = activity;
    this.adapter = adapter;
    this.catalog = catalog;
    this.state = state;
    this.onSelectStock = onSelectStock;
    this.onClose = onClose;

    setBackgroundColor(GlassTokens.BG_APP);
    buildUi();
    applyInsets();
    catalog.loadAsync(
        stocks -> {
          if (!activity.isDestroyed()) refresh();
        });
    refresh();
  }

  private void buildUi() {
    rootCol = new LinearLayout(activity);
    rootCol.setOrientation(LinearLayout.VERTICAL);

    // Header: < Film library | 243 FILMS | Classic ›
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

    TextView title = label("Film library", 18, GlassTokens.TEXT_PRIMARY);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

    countBadge = label("243 FILMS", 11, GlassTokens.TEXT_SECONDARY);
    GlassTokens.applyMono(countBadge);
    countBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
    head.addView(countBadge, new LinearLayout.LayoutParams(-2, -2));

    TextView classicBtn = label("Classic ›", 12, GlassTokens.ACCENT_WARM);
    classicBtn.setMinimumHeight(dp(48));
    classicBtn.setPadding(dp(10), 0, dp(6), 0);
    classicBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
          adapter.clickQuiet("btn_film");
        });
    head.addView(classicBtn, new LinearLayout.LayoutParams(-2, dp(48)));
    rootCol.addView(head, new LinearLayout.LayoutParams(-1, -2));

    // Glass search bar
    LinearLayout searchWrap = row();
    searchWrap.setPadding(dp(12), 0, dp(12), 0);
    searchWrap.setMinimumHeight(dp(48));
    searchWrap.setBackground(GlassMaterials.glassPill(activity, 24, isSolid()));
    ImageView sIcon = new ImageView(activity);
    sIcon.setImageDrawable(GlassIcons.icon(activity, GlassIcons.SEARCH, 16, GlassTokens.TEXT_SECONDARY));
    searchWrap.addView(sIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));

    searchBox = new EditText(activity);
    searchBox.setHint("Search 243 film stocks, EI, family…");
    searchBox.setHintTextColor(GlassTokens.TEXT_MUTED);
    searchBox.setTextColor(GlassTokens.TEXT_PRIMARY);
    searchBox.setTextSize(14);
    searchBox.setSingleLine(true);
    searchBox.setBackground(null);
    searchBox.setPadding(dp(10), dp(8), dp(8), dp(8));
    searchBox.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
          public void onTextChanged(CharSequence s, int start, int before, int count) {
            searchQuery = s != null ? s.toString() : "";
            refresh();
          }
          public void afterTextChanged(Editable s) {}
        });
    searchWrap.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1f));

    LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-1, dp(48));
    swLp.setMargins(dp(12), dp(4), dp(12), dp(8));
    rootCol.addView(searchWrap, swLp);

    // Category filter pills
    HorizontalScrollView hs = new HorizontalScrollView(activity);
    hs.setHorizontalScrollBarEnabled(false);
    chipRow = row();
    chipRow.setPadding(dp(12), 0, dp(12), dp(6));
    hs.addView(chipRow);
    rootCol.addView(hs, new LinearLayout.LayoutParams(-1, -2));

    // 2-column virtualized contact-sheet GridView
    grid = new GridView(activity);
    grid.setNumColumns(2);
    grid.setHorizontalSpacing(dp(8));
    grid.setVerticalSpacing(dp(8));
    grid.setPadding(dp(12), dp(4), dp(12), dp(8));
    grid.setClipToPadding(false);
    grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
    gridAdapter = new StockAdapter();
    grid.setAdapter(gridAdapter);
    rootCol.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));

    // Bottom info + Return CTA
    LinearLayout footer = new LinearLayout(activity);
    footer.setOrientation(LinearLayout.VERTICAL);
    footer.setPadding(dp(12), dp(8), dp(12), dp(12));
    footer.setBackground(GlassMaterials.glassSheet(activity, isSolid()));

    conditionInfo = label("", 12, GlassTokens.TEXT_SECONDARY);
    conditionInfo.setGravity(Gravity.START);
    conditionInfo.setMaxLines(2);
    conditionInfo.setPadding(dp(4), 0, dp(4), dp(8));
    footer.addView(conditionInfo, new LinearLayout.LayoutParams(-1, -2));

    returnBtn = label("Return to finder", 14, GlassTokens.ACCENT_ON_WARM);
    returnBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    returnBtn.setMinimumHeight(dp(48));
    returnBtn.setBackground(GlassMaterials.warmButton(activity, 24));
    returnBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          onClose.run();
        });
    footer.addView(returnBtn, new LinearLayout.LayoutParams(-1, dp(48)));
    rootCol.addView(footer, new LinearLayout.LayoutParams(-1, -2));

    addView(rootCol, new FrameLayout.LayoutParams(-1, -1));
  }

  private void rebuildCategoryPills() {
    chipRow.removeAllViews();
    addCategoryPill(-1, "All (" + Math.max(243, catalog.getStocks().size()) + ")");
    for (int i = 0; i < StudioCatalog.COLLECTIONS.length; i++) {
      addCategoryPill(i, StudioCatalog.COLLECTIONS[i]);
    }
  }

  private void addCategoryPill(int catIdx, String name) {
    boolean sel = (selectedCategory == catIdx);
    TextView chip =
        label(name, 12, sel ? GlassTokens.ACCENT_ON_WARM : GlassTokens.TEXT_PRIMARY);
    chip.setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
    chip.setMinimumHeight(dp(40));
    chip.setPadding(dp(14), 0, dp(14), 0);
    if (sel) {
      chip.setBackground(GlassMaterials.warmButton(activity, 20));
    } else {
      chip.setBackground(GlassMaterials.glassPill(activity, 20, isSolid()));
    }
    chip.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          selectedCategory = catIdx;
          refresh();
        });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
    lp.setMargins(0, 0, dp(6), 0);
    chipRow.addView(chip, lp);
  }

  public void refresh() {
    rebuildCategoryPills();
    visible.clear();
    List<StudioCatalog.Stock> all = catalog.getStocks();
    if (!searchQuery.trim().isEmpty()) {
      visible.addAll(catalog.filter(0, searchQuery, state.activeLookIndex));
    } else if (selectedCategory < 0) {
      visible.addAll(all);
    } else {
      visible.addAll(catalog.filter(selectedCategory, "", state.activeLookIndex));
    }

    int total = Math.max(all.size(), visible.size());
    countBadge.setText(String.format(Locale.US, "%d / %d", visible.size(), total > 0 ? total : 243));
    StudioCatalog.Stock activeStock = catalog.findByIndex(state.activeLookIndex);
    conditionInfo.setText(
        (activeStock != null ? activeStock.title + " — " : "")
            + StudioCatalog.describeConditions(activeStock));
    gridAdapter.notifyDataSetChanged();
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

  private final class StockAdapter extends BaseAdapter {
    @Override
    public int getCount() {
      return visible.size();
    }

    @Override
    public StudioCatalog.Stock getItem(int pos) {
      return visible.get(pos);
    }

    @Override
    public long getItemId(int pos) {
      return visible.get(pos).index;
    }

    @Override
    public View getView(int pos, View convert, ViewGroup parent) {
      CardHolder h;
      LinearLayout card;
      if (convert instanceof LinearLayout && convert.getTag() instanceof CardHolder) {
        card = (LinearLayout) convert;
        h = (CardHolder) card.getTag();
      } else {
        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.setMinimumHeight(dp(110));

        LinearLayout swRow = row();
        View[] sws = new View[6];
        for (int i = 0; i < 6; i++) {
          View sw = new View(activity);
          sws[i] = sw;
          LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(22), 1f);
          slp.setMargins(i == 0 ? 0 : dp(2), 0, 0, 0);
          swRow.addView(sw, slp);
        }
        card.addView(swRow, new LinearLayout.LayoutParams(-1, dp(22)));

        TextView name = label("", 13, GlassTokens.TEXT_PRIMARY);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        name.setGravity(Gravity.START);
        name.setMaxLines(2);
        name.setPadding(0, dp(8), 0, dp(2));
        card.addView(name, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout metaRow = row();
        TextView fam = label("", 11, GlassTokens.TEXT_SECONDARY);
        fam.setGravity(Gravity.START);
        fam.setSingleLine(true);
        metaRow.addView(fam, new LinearLayout.LayoutParams(0, -2, 1f));

        FrameLayout favBtn = new FrameLayout(activity);
        favBtn.setMinimumWidth(dp(40));
        favBtn.setMinimumHeight(dp(40));
        ImageView favIv = new ImageView(activity);
        favBtn.addView(favIv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        metaRow.addView(favBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        card.addView(metaRow, new LinearLayout.LayoutParams(-1, -2));

        h = new CardHolder(sws, name, fam, favBtn, favIv);
        card.setTag(h);
      }

      StudioCatalog.Stock s = getItem(pos);
      boolean active = (s.index == state.activeLookIndex);
      boolean fav = catalog.isFavorite(s.index);
      card.setBackground(
          active
              ? GlassMaterials.glassCardSelected(activity, isSolid())
              : GlassMaterials.glassCard(activity, isSolid()));
      for (int i = 0; i < 6; i++) {
        GradientDrawable sd = new GradientDrawable();
        sd.setColor(s.colors[i]);
        sd.setCornerRadius(dp(4));
        h.swatches[i].setBackground(sd);
      }
      h.name.setTextColor(active ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_PRIMARY);
      h.name.setText(s.title);
      String famShort =
          (s.group >= 0 && s.group < StudioCatalog.COLLECTIONS.length - 3)
              ? StudioCatalog.COLLECTIONS[s.group + 3]
              : "Film";
      h.meta.setText(famShort + " · EI " + (s.iso > 0 ? s.iso : "Auto"));
      GlassTokens.applyMono(h.meta);
      h.favIv.setImageDrawable(
          GlassIcons.icon(
              activity,
              fav ? GlassIcons.HEART_FILLED : GlassIcons.HEART,
              16,
              fav ? GlassTokens.ACCENT_WARM : GlassTokens.TEXT_MUTED));

      h.favBtn.setContentDescription((fav ? "Remove bookmark for " : "Bookmark ") + s.title);
      h.favBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            catalog.toggleFavorite(s.index);
            refresh();
          });
      card.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            onSelectStock.accept(s.index);
            refresh();
          });
      return card;
    }
  }

  private static final class CardHolder {
    final View[] swatches;
    final TextView name;
    final TextView meta;
    final FrameLayout favBtn;
    final ImageView favIv;

    CardHolder(View[] swatches, TextView name, TextView meta, FrameLayout favBtn, ImageView favIv) {
      this.swatches = swatches;
      this.name = name;
      this.meta = meta;
      this.favBtn = favBtn;
      this.favIv = favIv;
    }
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
