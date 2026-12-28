package io.github.p5rrecomp;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saves upright RGBA8888 game screenshots as PNG into Pictures/Persona 5 Royal/
 * via MediaStore (with direct file + MediaScanner fallback), ensuring immediate
 * visibility in Android Gallery apps with zero .nomedia files.
 */
public final class ScreenshotHelper {
    private static final String TAG = "P5R-SHOT";
    private static final String SUBFOLDER = "Persona 5 Royal";

    private static volatile File sPortrait;
    private static volatile long sPortraitUntil;
    private static volatile boolean sTookPortrait;

    private ScreenshotHelper() {}

    /** The next capture, if it comes soon, is cut down to a portrait and saved to this file instead. */
    static void requestPortrait(File file) {
        sPortraitUntil = android.os.SystemClock.uptimeMillis() + 4000;
        sPortrait = file;
    }

    /** Native asks this after a capture, so it can skip the "screenshot saved" message. */
    public static boolean tookPortrait() {
        return sTookPortrait;
    }

    /** The right-hand part of the game picture, where a Confidant's detail screen shows their portrait. */
    private static boolean savePortrait(Bitmap frame, File file) throws java.io.IOException {
        int w = frame.getWidth(), h = frame.getHeight();
        Bitmap cut = Bitmap.createBitmap(frame, Math.round(w * 0.595f), Math.round(h * 0.10f),
                Math.round(w * 0.312f), Math.round(h * 0.60f));
        File dir = file.getParentFile();
        if (dir != null && !dir.exists()) dir.mkdirs();
        // Keep the gallery out of this folder.
        if (dir != null) new File(dir, ".nomedia").createNewFile();
        // Written beside it first, so the pop-up never reads half a picture.
        File part = new File(file.getPath() + ".part");
        boolean written;
        try (FileOutputStream out = new FileOutputStream(part)) {
            written = cut.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            cut.recycle();
        }
        return written && part.renameTo(file);
    }

    public static boolean savePng(Context ctx, byte[] rgba, int width, int height) {
        if (ctx == null || rgba == null || width <= 0 || height <= 0) return false;
        if (rgba.length < width * height * 4) return false;

        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba));
            File portrait = sPortrait;
            sPortrait = null;
            sTookPortrait = portrait != null && android.os.SystemClock.uptimeMillis() < sPortraitUntil;
            if (sTookPortrait) return savePortrait(bmp, portrait);
            String fileName = "P5R_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".png";

            if (Build.VERSION.SDK_INT >= 29) {
                if (saveViaMediaStore(ctx, bmp, fileName)) {
                    return true;
                }
            }
            return saveDirectFallback(ctx, bmp, fileName);
        } catch (Throwable t) {
            Log.e(TAG, "savePng failed", t);
            return false;
        } finally {
            if (bmp != null) {
                try {
                    bmp.recycle();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean saveViaMediaStore(Context ctx, Bitmap bmp, String fileName) {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + SUBFOLDER);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = null;
        try {
            uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return false;
            OutputStream os = cr.openOutputStream(uri);
            if (os == null) {
                cr.delete(uri, null, null);
                return false;
            }
            try {
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, os)) {
                    cr.delete(uri, null, null);
                    return false;
                }
                os.flush();
            } finally {
                try {
                    os.close();
                } catch (Throwable ignored) {
                }
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "MediaStore screenshot save failed, falling back", t);
            if (uri != null) {
                try {
                    cr.delete(uri, null, null);
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
    }

    private static boolean saveDirectFallback(Context ctx, Bitmap bmp, String fileName) {
        FileOutputStream fos = null;
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), SUBFOLDER);
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, fileName);
            fos = new FileOutputStream(out);
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) return false;
            fos.flush();
            fos.close();
            fos = null;
            MediaScannerConnection.scanFile(ctx, new String[] {out.getAbsolutePath()}, new String[] {"image/png"}, null);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Direct screenshot fallback failed", t);
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
