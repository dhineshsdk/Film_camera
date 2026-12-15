package studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Non-destructive JPEG-only aspect-ratio cropper for Photo ratios 1:1, 4:5, and 2:3.
 * Preserves full uncropped RAW (.dng) files untouched, preserves EXIF metadata,
 * and stays gated behind GlassTokens.isCustomJpegCropVerified(ctx) (default false)
 * so guide-only labels remain active until verified on hardware.
 */
public final class GlassAspectCropper {
  private static final String TAG = "GlassAspectCropper";
  private static final ExecutorService IO = Executors.newSingleThreadExecutor();

  private static final String[] EXIF_COPY_TAGS = {
    ExifInterface.TAG_DATETIME,
    ExifInterface.TAG_DATETIME_ORIGINAL,
    ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_MAKE,
    ExifInterface.TAG_MODEL,
    ExifInterface.TAG_SOFTWARE,
    ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_F_NUMBER,
    ExifInterface.TAG_ISO_SPEED_RATINGS,
    "PhotographicSensitivity",
    ExifInterface.TAG_FOCAL_LENGTH,
    ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
    ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_FLASH,
    ExifInterface.TAG_ORIENTATION,
    ExifInterface.TAG_GPS_LATITUDE,
    ExifInterface.TAG_GPS_LATITUDE_REF,
    ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_LONGITUDE_REF,
    ExifInterface.TAG_GPS_ALTITUDE,
    ExifInterface.TAG_GPS_ALTITUDE_REF,
    ExifInterface.TAG_GPS_TIMESTAMP,
    ExifInterface.TAG_GPS_DATESTAMP,
    ExifInterface.TAG_IMAGE_DESCRIPTION,
    ExifInterface.TAG_USER_COMMENT
  };

  public static final class CropRect {
    public final int left;
    public final int top;
    public final int width;
    public final int height;

    public CropRect(int left, int top, int width, int height) {
      this.left = left;
      this.top = top;
      this.width = width;
      this.height = height;
    }
  }

  private GlassAspectCropper() {}

  /** Returns true only for JPEG paths; explicitly rejects RAW (.dng) and all other files. */
  public static boolean isEligibleJpegPath(String path) {
    if (path == null) return false;
    String lower = path.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".dng")) return false;
    return lower.endsWith(".jpg") || lower.endsWith(".jpeg");
  }

  /** Returns true for custom Photo aspect ratios requiring post-save JPEG cropping (1:1, 4:5, 2:3). */
  public static boolean isCustomCropRatio(int guideRatioIdx) {
    return guideRatioIdx == 1 || guideRatioIdx == 2 || guideRatioIdx == 3;
  }

  /**
   * Pure deterministic centered crop rect computation in pixel-buffer coordinates.
   * Respects EXIF 90/270-degree orientations (5, 6, 7, 8) so 4:5 and 2:3 match the user's
   * portrait or landscape framing. Returns null for native gates (3:4, 9:16, 2.39:1).
   */
  public static CropRect computeCenteredCropRect(
      int pixelW, int pixelH, int exifOrientation, int guideRatioIdx) {
    if (pixelW < 4 || pixelH < 4 || !isCustomCropRatio(guideRatioIdx)) {
      return null;
    }

    final double shortOverLong;
    if (guideRatioIdx == 1) {
      shortOverLong = 1.0; // 1:1
    } else if (guideRatioIdx == 2) {
      shortOverLong = 4.0 / 5.0; // 4:5
    } else {
      shortOverLong = 2.0 / 3.0; // 2:3
    }

    boolean rotated90 =
        exifOrientation == ExifInterface.ORIENTATION_ROTATE_90
            || exifOrientation == ExifInterface.ORIENTATION_ROTATE_270
            || exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE
            || exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE;

    int dispW = rotated90 ? pixelH : pixelW;
    int dispH = rotated90 ? pixelW : pixelH;
    boolean dispLandscape = dispW > dispH;

    double targetDispRatio = dispLandscape ? (1.0 / shortOverLong) : shortOverLong;
    double targetPixelRatio = rotated90 ? (1.0 / targetDispRatio) : targetDispRatio;

    double currentPixelRatio = (double) pixelW / (double) pixelH;
    int cropW;
    int cropH;
    if (currentPixelRatio > targetPixelRatio) {
      cropH = pixelH;
      cropW = (int) Math.round(pixelH * targetPixelRatio);
    } else {
      cropW = pixelW;
      cropH = (int) Math.round(pixelW / targetPixelRatio);
    }

    cropW = Math.max(2, Math.min(pixelW, cropW & ~1));
    cropH = Math.max(2, Math.min(pixelH, cropH & ~1));
    int left = Math.max(0, (pixelW - cropW) / 2);
    int top = Math.max(0, (pixelH - cropH) / 2);
    if (left + cropW > pixelW) cropW = pixelW - left;
    if (top + cropH > pixelH) cropH = pixelH - top;

    return new CropRect(left, top, cropW, cropH);
  }

  /**
   * Atomically crops a JPEG file in-place to the requested 1:1 / 4:5 / 2:3 ratio while preserving
   * EXIF metadata. Never touches .dng files. Leaves original intact on any failure.
   */
  public static boolean cropJpegInPlaceAtomic(File jpgFile, int guideRatioIdx) {
    if (jpgFile == null || !jpgFile.isFile() || !isEligibleJpegPath(jpgFile.getName())) {
      return false;
    }
    if (!isCustomCropRatio(guideRatioIdx)) return false;

    File tmp = new File(jpgFile.getParentFile(), "." + jpgFile.getName() + ".crop.tmp");
    Bitmap src = null;
    Bitmap cropped = null;
    try {
      ExifInterface srcExif = new ExifInterface(jpgFile.getAbsolutePath());
      int orientation =
          srcExif.getAttributeInt(
              ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
      String[] savedTags = new String[EXIF_COPY_TAGS.length];
      for (int i = 0; i < EXIF_COPY_TAGS.length; i++) {
        savedTags[i] = srcExif.getAttribute(EXIF_COPY_TAGS[i]);
      }

      src = BitmapFactory.decodeFile(jpgFile.getAbsolutePath());
      if (src == null) return false;

      CropRect rect =
          computeCenteredCropRect(src.getWidth(), src.getHeight(), orientation, guideRatioIdx);
      if (rect == null) return false;
      if (rect.left == 0
          && rect.top == 0
          && rect.width == src.getWidth()
          && rect.height == src.getHeight()) {
        return true;
      }

      cropped = Bitmap.createBitmap(src, rect.left, rect.top, rect.width, rect.height);
      src.recycle();
      src = null;

      try (FileOutputStream out = new FileOutputStream(tmp)) {
        if (!cropped.compress(Bitmap.CompressFormat.JPEG, 96, out)) {
          return false;
        }
        out.flush();
        out.getFD().sync();
      }
      int outW = cropped.getWidth();
      int outH = cropped.getHeight();
      cropped.recycle();
      cropped = null;

      ExifInterface dstExif = new ExifInterface(tmp.getAbsolutePath());
      for (int i = 0; i < EXIF_COPY_TAGS.length; i++) {
        if (savedTags[i] != null) {
          dstExif.setAttribute(EXIF_COPY_TAGS[i], savedTags[i]);
        }
      }
      dstExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, Integer.toString(outW));
      dstExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, Integer.toString(outH));
      dstExif.saveAttributes();

      if (!tmp.renameTo(jpgFile)) {
        File backup = new File(jpgFile.getParentFile(), "." + jpgFile.getName() + ".bak");
        if (jpgFile.renameTo(backup)) {
          if (tmp.renameTo(jpgFile)) {
            backup.delete();
          } else {
            backup.renameTo(jpgFile);
            return false;
          }
        } else {
          return false;
        }
      }
      return true;
    } catch (Throwable t) {
      Log.w(TAG, "cropJpegInPlaceAtomic failed for " + jpgFile.getName(), t);
      return false;
    } finally {
      if (src != null && !src.isRecycled()) src.recycle();
      if (cropped != null && !cropped.isRecycled()) cropped.recycle();
      if (tmp.exists()) tmp.delete();
    }
  }

  /**
   * Schedules background JPEG-only aspect cropping after a Photo capture ONLY when the
   * hardware-verification flag is explicitly enabled. Leaves guide-only behavior untouched offline.
   */
  public static void scheduleCropIfVerified(
      final Context ctx, final int guideRatioIdx, final long captureStartedMs) {
    if (ctx == null
        || !GlassTokens.isCustomJpegCropVerified(ctx)
        || !isCustomCropRatio(guideRatioIdx)) {
      return;
    }
    final Context appCtx = ctx.getApplicationContext();
    IO.execute(
        () -> {
          try {
            File dir =
                new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                    "Magix");
            if (!dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) return;

            File newest = null;
            long bestMod = captureStartedMs - 1500L;
            for (File f : files) {
              if (f == null || !f.isFile() || f.length() <= 4096L) continue;
              String name = f.getName();
              if (!isEligibleJpegPath(name)) continue;
              if (name.startsWith(".") || name.startsWith("Triptych_") || name.startsWith("Proof_")) {
                continue;
              }
              long mod = f.lastModified();
              if (mod >= bestMod) {
                bestMod = mod;
                newest = f;
              }
            }
            if (newest != null && cropJpegInPlaceAtomic(newest, guideRatioIdx)) {
              MediaScannerConnection.scanFile(
                  appCtx, new String[] {newest.getAbsolutePath()}, new String[] {"image/jpeg"}, null);
            }
          } catch (Throwable t) {
            Log.w(TAG, "scheduleCropIfVerified failed", t);
          }
        });
  }
}
