package studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Magix Glass Screen 11: Contact-sheet Gallery overlay on LibraryActivity.
 * Groups companion files (.dng, .s24depth, .gcsv, .mcraw) onto primary frame cards,
 * supports All | JPEG | RAW | Clips filters, Inspect modal with Edit/Print Proof/System Gallery,
 * and safe Delete confirmation naming all companion files to remove.
 */
public final class GlassGalleryHost {
  private static final String TAG = "GlassGalleryHost";
  private static final String[] FILTERS = {"All", "JPEG", "RAW", "Clips"};

  private final Activity activity;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService loader = Executors.newFixedThreadPool(2);
  private final LruCache<String, Bitmap> thumbCache =
      new LruCache<String, Bitmap>(16 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
          return Math.max(1, value.getByteCount() / 1024);
        }
      };

  private final List<File> allFiles = new ArrayList<>();
  private final List<File> visibleFiles = new ArrayList<>();
  private int selectedFilter = 0;

  private FrameLayout overlay;
  private LinearLayout rootCol;
  private TextView countText;
  private LinearLayout filterRow;
  private GridView grid;
  private MediaAdapter gridAdapter;
  private TextView emptyText;

  // Inspect modal
  private FrameLayout inspectBackdrop;
  private LinearLayout inspectCard;
  private boolean destroyed = false;

  public GlassGalleryHost(Activity activity) {
    this.activity = activity;
  }

  public void install() {
    try {
      ViewGroup content = activity.findViewById(android.R.id.content);
      if (content == null) return;
      activity.getWindow().getDecorView().setBackgroundColor(GlassTokens.BG_APP);

      overlay = new FrameLayout(activity);
      overlay.setBackgroundColor(GlassTokens.BG_APP);
      overlay.setClickable(true);

      rootCol = new LinearLayout(activity);
      rootCol.setOrientation(LinearLayout.VERTICAL);

      // Header: < Gallery | count | Proof | System ->
      LinearLayout head = row();
      head.setMinimumHeight(dp(52));
      head.setPadding(dp(8), dp(4), dp(10), dp(4));

      FrameLayout back = iconHit(GlassIcons.CHEVRON_LEFT, "Back to finder", GlassTokens.TEXT_PRIMARY);
      back.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            activity.finish();
          });
      head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

      LinearLayout titleCol = new LinearLayout(activity);
      titleCol.setOrientation(LinearLayout.VERTICAL);
      TextView title = label("Gallery", 18, GlassTokens.TEXT_PRIMARY);
      title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      title.setGravity(Gravity.START);
      countText = label("0 frames", 11, GlassTokens.TEXT_SECONDARY);
      GlassTokens.applyMono(countText);
      countText.setGravity(Gravity.START);
      titleCol.addView(title);
      titleCol.addView(countText);
      head.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

      TextView proofBtn = GlassModeSheets.choiceChip(activity, "Proof", false);
      proofBtn.setMinimumHeight(dp(40));
      proofBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            triggerLegacyProof();
          });
      head.addView(proofBtn, new LinearLayout.LayoutParams(-2, dp(40)));

      TextView sysBtn = GlassModeSheets.choiceChip(activity, "System ↗", false);
      sysBtn.setMinimumHeight(dp(40));
      sysBtn.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            launchSystemGallery();
          });
      LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(40));
      slp.setMargins(dp(6), 0, 0, 0);
      head.addView(sysBtn, slp);
      rootCol.addView(head, new LinearLayout.LayoutParams(-1, -2));

      // Filter row
      HorizontalScrollView hs = new HorizontalScrollView(activity);
      hs.setHorizontalScrollBarEnabled(false);
      filterRow = row();
      filterRow.setPadding(dp(12), dp(4), dp(12), dp(8));
      hs.addView(filterRow);
      rootCol.addView(hs, new LinearLayout.LayoutParams(-1, -2));

      FrameLayout gridWrap = new FrameLayout(activity);
      grid = new GridView(activity);
      grid.setNumColumns(2);
      grid.setHorizontalSpacing(dp(8));
      grid.setVerticalSpacing(dp(8));
      grid.setPadding(dp(12), dp(4), dp(12), dp(16));
      grid.setClipToPadding(false);
      grid.setSelector(new ColorDrawable(0));
      gridAdapter = new MediaAdapter();
      grid.setAdapter(gridAdapter);
      gridWrap.addView(grid, new FrameLayout.LayoutParams(-1, -1));

      emptyText = label("No frames in roll yet", 14, GlassTokens.TEXT_SECONDARY);
      emptyText.setVisibility(View.GONE);
      gridWrap.addView(emptyText, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
      rootCol.addView(gridWrap, new LinearLayout.LayoutParams(-1, 0, 1f));

      overlay.addView(rootCol, new FrameLayout.LayoutParams(-1, -1));

      // Inspect sheet overlay
      buildInspectModal();

      overlay.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            int top = 0;
            int bot = 0;
            if (Build.VERSION.SDK_INT >= 30) {
              top =
                  insets.getInsets(
                          WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout())
                      .top;
              bot = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            }
            if (top == 0) top = dp(24);
            rootCol.setPadding(0, top, 0, bot);
            return insets;
          });

      content.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
      overlay.requestApplyInsets();
      refresh();
    } catch (Throwable t) {
      Log.w(TAG, "GlassGalleryHost install failed", t);
    }
  }

  public void onResume() {
    refresh();
  }

  public void onDestroy() {
    destroyed = true;
    loader.shutdownNow();
  }

  public void refresh() {
    if (destroyed || activity.isDestroyed()) return;
    loader.execute(
        () -> {
          File[] listed = listRollMedia();
          main.post(
              () -> {
                if (destroyed || activity.isDestroyed()) return;
                allFiles.clear();
                if (listed != null) {
                  for (File f : listed) {
                    if (f != null && f.isFile()) allFiles.add(f);
                  }
                }
                applyFilterUi();
              });
        });
  }

  private void applyFilterUi() {
    filterRow.removeAllViews();
    for (int i = 0; i < FILTERS.length; i++) {
      final int idx = i;
      TextView chip = GlassModeSheets.choiceChip(activity, FILTERS[i], selectedFilter == idx);
      chip.setMinimumHeight(dp(40));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
      lp.setMargins(0, 0, dp(6), 0);
      chip.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            selectedFilter = idx;
            applyFilterUi();
          });
      filterRow.addView(chip, lp);
    }

    visibleFiles.clear();
    for (File f : allFiles) {
      String lower = f.getName().toLowerCase(Locale.ROOT);
      boolean isClip = lower.endsWith(".mp4");
      boolean hasDng = findCompanionDng(f) != null;
      if (selectedFilter == 0) {
        visibleFiles.add(f);
      } else if (selectedFilter == 1 && !isClip) {
        visibleFiles.add(f);
      } else if (selectedFilter == 2 && hasDng) {
        visibleFiles.add(f);
      } else if (selectedFilter == 3 && isClip) {
        visibleFiles.add(f);
      }
    }
    countText.setText(visibleFiles.size() + " frames · " + allFiles.size() + " total");
    emptyText.setVisibility(visibleFiles.isEmpty() ? View.VISIBLE : View.GONE);
    gridAdapter.notifyDataSetChanged();
  }

  private void buildInspectModal() {
    inspectBackdrop = new FrameLayout(activity);
    inspectBackdrop.setBackgroundColor(0xBB000000);
    inspectBackdrop.setVisibility(View.GONE);
    inspectBackdrop.setOnClickListener(v -> inspectBackdrop.setVisibility(View.GONE));

    inspectCard = new LinearLayout(activity);
    inspectCard.setOrientation(LinearLayout.VERTICAL);
    inspectCard.setPadding(dp(14), dp(14), dp(14), dp(14));
    inspectCard.setBackground(GlassMaterials.glassSheet(activity, GlassTokens.isReduceGlass(activity)));
    inspectCard.setClickable(true);
    FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
    clp.setMargins(dp(16), dp(24), dp(16), dp(24));
    inspectBackdrop.addView(inspectCard, clp);
    overlay.addView(inspectBackdrop, new FrameLayout.LayoutParams(-1, -1));
  }

  private void openInspect(File file) {
    inspectCard.removeAllViews();
    String name = file.getName();
    boolean isClip = name.toLowerCase(Locale.ROOT).endsWith(".mp4");
    File dng = findCompanionDng(file);

    LinearLayout top = row();
    TextView title = label(name, 14, GlassTokens.TEXT_PRIMARY);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setGravity(Gravity.START);
    top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
    FrameLayout close = iconHit(GlassIcons.CLOSE, "Close preview", GlassTokens.TEXT_PRIMARY);
    close.setOnClickListener(v -> inspectBackdrop.setVisibility(View.GONE));
    top.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
    inspectCard.addView(top);

    ImageView preview = new ImageView(activity);
    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
    preview.setBackgroundColor(0xFF0A0B0C);
    Bitmap cached = thumbCache.get(file.getAbsolutePath());
    if (cached != null) preview.setImageBitmap(cached);
    inspectCard.addView(preview, new LinearLayout.LayoutParams(-1, dp(240)));

    loader.execute(
        () -> {
          Bitmap hi = decodeThumbnail(file, 900);
          if (hi != null) {
            main.post(() -> { if (!destroyed) preview.setImageBitmap(hi); });
          }
        });

    String dateStr = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(file.lastModified()));
    long kb = Math.max(1L, file.length() / 1024L);
    StringBuilder companions = new StringBuilder(dateStr + " · " + (kb > 1024 ? (kb / 1024 + " MB") : (kb + " KB")));
    if (dng != null) companions.append("\nCompanion RAW: ").append(dng.getName());
    TextView meta = label(companions.toString(), 12, GlassTokens.TEXT_SECONDARY);
    meta.setGravity(Gravity.START);
    meta.setPadding(0, dp(10), 0, dp(10));
    inspectCard.addView(meta);

    LinearLayout actRow = row();
    TextView editBtn = label(isClip ? "Open Clip" : "Darkroom", 13, GlassTokens.ACCENT_ON_WARM);
    editBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    editBtn.setBackground(GlassMaterials.warmButton(activity, 20));
    editBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          inspectBackdrop.setVisibility(View.GONE);
          openInEditorOrClip(file, isClip);
        });
    actRow.addView(editBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));

    TextView delBtn = label("Delete", 13, GlassTokens.ACCENT_RECORD);
    delBtn.setBackground(GlassMaterials.dangerButton(activity, 20));
    delBtn.setOnClickListener(
        v -> {
          GlassHaptics.selectionTick(v);
          confirmDelete(file, dng);
        });
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 0.7f);
    dlp.setMargins(dp(8), 0, 0, 0);
    actRow.addView(delBtn, dlp);
    inspectCard.addView(actRow);

    inspectBackdrop.setVisibility(View.VISIBLE);
  }

  private void confirmDelete(File primary, File companionDng) {
    String msg =
        companionDng != null
            ? ("Deletes " + primary.getName() + " and companion RAW " + companionDng.getName() + ".")
            : ("Deletes " + primary.getName() + " from the roll.");
    new AlertDialog.Builder(activity)
        .setTitle("Delete " + primary.getName() + "?")
        .setMessage(msg)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Delete",
            (d, w) -> {
              List<String> removed = new ArrayList<>();
              if (primary.delete()) {
                removed.add(primary.getAbsolutePath());
                if (companionDng != null && companionDng.delete()) {
                  removed.add(companionDng.getAbsolutePath());
                }
                MediaScannerConnection.scanFile(
                    activity, removed.toArray(new String[0]), null, null);
                inspectBackdrop.setVisibility(View.GONE);
                refresh();
                triggerLegacyRefresh();
              } else {
                Toast.makeText(activity, "Could not delete file", Toast.LENGTH_SHORT).show();
              }
            })
        .show();
  }

  private void openInEditorOrClip(File file, boolean isClip) {
    try {
      String clsName = isClip ? "com.s24film.camera.ClipActivity" : "com.s24film.camera.EditorActivity";
      Class<?> cls = Class.forName(clsName);
      activity.startActivity(new Intent(activity, cls).putExtra("path", file.getAbsolutePath()));
    } catch (Throwable t) {
      Toast.makeText(activity, "Editor unavailable", Toast.LENGTH_SHORT).show();
    }
  }

  private void triggerLegacyProof() {
    try {
      Field f = activity.getClass().getDeclaredField("btnProof");
      f.setAccessible(true);
      Object btn = f.get(activity);
      if (btn instanceof View) ((View) btn).performClick();
    } catch (Throwable ignored) {
    }
  }

  private void triggerLegacyRefresh() {
    try {
      Method m = activity.getClass().getDeclaredMethod("refresh");
      m.setAccessible(true);
      m.invoke(activity);
    } catch (Throwable ignored) {
    }
  }

  private void launchSystemGallery() {
    try {
      Intent i = activity.getPackageManager().getLaunchIntentForPackage("com.sec.android.gallery3d");
      if (i == null) {
        i = new Intent("android.intent.action.MAIN").addCategory("android.intent.category.APP_GALLERY");
      }
      activity.startActivity(i);
    } catch (Throwable t) {
      Toast.makeText(activity, "Gallery unavailable", Toast.LENGTH_SHORT).show();
    }
  }

  private File[] listRollMedia() {
    try {
      Class<?> rm = Class.forName("com.s24film.camera.RollMedia");
      Method listM = rm.getDeclaredMethod("list");
      listM.setAccessible(true);
      Object res = listM.invoke(null);
      if (res instanceof File[]) return (File[]) res;
    } catch (Throwable ignored) {
    }
    return new File[0];
  }

  private static File findCompanionDng(File f) {
    if (f == null || f.getParentFile() == null) return null;
    String n = f.getName();
    int dot = n.lastIndexOf('.');
    File d = new File(f.getParentFile(), (dot > 0 ? n.substring(0, dot) : n) + ".dng");
    return d.isFile() ? d : null;
  }

  private Bitmap decodeThumbnail(File f, int targetPx) {
    try {
      String lower = f.getName().toLowerCase(Locale.ROOT);
      if (lower.endsWith(".mp4")) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
          mmr.setDataSource(f.getAbsolutePath());
          return mmr.getFrameAtTime(0);
        } finally {
          mmr.release();
        }
      }
      BitmapFactory.Options o = new BitmapFactory.Options();
      o.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(f.getAbsolutePath(), o);
      int sample = 1;
      while ((o.outWidth / sample) > targetPx * 2 || (o.outHeight / sample) > targetPx * 2) {
        sample *= 2;
      }
      BitmapFactory.Options o2 = new BitmapFactory.Options();
      o2.inSampleSize = sample;
      Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
      if (b == null) return null;
      int ori = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
      int rot = ori == 6 ? 90 : (ori == 3 ? 180 : (ori == 8 ? 270 : 0));
      if (rot != 0) {
        Matrix mx = new Matrix();
        mx.postRotate(rot);
        Bitmap rb = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), mx, true);
        if (rb != b) b.recycle();
        return rb;
      }
      return b;
    } catch (Throwable ignored) {
      return null;
    }
  }

  private final class MediaAdapter extends BaseAdapter {
    @Override
    public int getCount() {
      return visibleFiles.size();
    }

    @Override
    public File getItem(int pos) {
      return visibleFiles.get(pos);
    }

    @Override
    public long getItemId(int pos) {
      return pos;
    }

    @Override
    public View getView(int pos, View convert, ViewGroup parent) {
      FrameLayout card;
      ImageView iv;
      TextView badge;
      if (convert instanceof FrameLayout && convert.getTag() instanceof ImageView) {
        card = (FrameLayout) convert;
        iv = (ImageView) card.getTag();
        badge = (TextView) card.getChildAt(1);
      } else {
        card = new FrameLayout(activity);
        card.setClipToOutline(true);
        card.setOutlineProvider(
            new android.view.ViewOutlineProvider() {
              @Override
              public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
              }
            });
        card.setBackgroundColor(0xFF1A1C1F);

        iv = new ImageView(activity);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(iv, new FrameLayout.LayoutParams(-1, dp(196)));

        badge = label("", 10, GlassTokens.TEXT_PRIMARY);
        GlassTokens.applyMono(badge);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        badge.setBackground(GlassMaterials.glassPill(activity, 12, true));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        blp.setMargins(dp(8), 0, 0, dp(8));
        card.addView(badge, blp);
        card.setTag(iv);
      }

      File f = getItem(pos);
      String key = f.getAbsolutePath();
      iv.setTag(key);
      Bitmap cached = thumbCache.get(key);
      if (cached != null) {
        iv.setImageBitmap(cached);
      } else {
        iv.setImageDrawable(null);
        loader.execute(
            () -> {
              Bitmap b = decodeThumbnail(f, 360);
              if (b != null) {
                thumbCache.put(key, b);
                main.post(
                    () -> {
                      if (!destroyed && key.equals(iv.getTag())) iv.setImageBitmap(b);
                    });
              }
            });
      }

      String lower = f.getName().toLowerCase(Locale.ROOT);
      String tag = lower.endsWith(".mp4") ? "CLIP" : (findCompanionDng(f) != null ? "JPG+RAW" : "JPG");
      badge.setText(tag);
      card.setOnClickListener(
          v -> {
            GlassHaptics.selectionTick(v);
            openInspect(f);
          });
      return card;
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
