package app.qsky.util;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Turns a picture from the camera or gallery into a JPEG Bluesky will
 * accept: under its 1 MB blob limit, at most {@link #MAX_SIDE} pixels on the
 * long side, turned upright from the camera's EXIF orientation.
 *
 * Re-encoding drops all EXIF data, including any GPS location.
 *
 * Blocking and memory-hungry (a few MB of bitmaps): call off the UI
 * thread, one at a time.
 */
public final class ImagePrep {

    /** Long side of the uploaded picture, in pixels. */
    public static final int MAX_SIDE = 1600;
    /** Bluesky rejects image blobs over 1,000,000 bytes; leave a margin. */
    public static final int MAX_BYTES = 950 * 1000;
    /** Refuse to copy source files bigger than this. */
    private static final long MAX_SOURCE = 40L * 1024 * 1024;

    private static final int[] QUALITIES = {88, 80, 72, 64, 56, 48};

    /** A prepared picture: the JPEG file and its size in pixels. */
    public static final class Result {
        public final File file;
        public final int width;
        public final int height;

        Result(File file, int width, int height) {
            this.file = file;
            this.width = width;
            this.height = height;
        }
    }

    private ImagePrep() {
    }

    /** Prepares the picture at {@code source} (file:// or content://) into {@code out}. */
    public static Result prepare(Context context, Uri source, File out) throws IOException {
        // Copy first: EXIF can only be read from a file, and some content
        // providers can't be opened twice.
        File tmp = new File(out.getPath() + ".src");
        try {
            copy(context.getContentResolver(), source, tmp);
            return prepareFile(tmp, out);
        } finally {
            tmp.delete();
        }
    }

    /** Prepares an in-memory bitmap (the camera's small fallback picture) into {@code out}. */
    public static Result prepare(Bitmap bitmap, File out) throws IOException {
        Bitmap scaled = transform(bitmap, 0);
        try {
            return write(scaled, out);
        } finally {
            if (scaled != bitmap) {
                scaled.recycle();
            }
        }
    }

    /** A small preview of a prepared JPEG, at least {@code size} pixels on its short side. */
    public static Bitmap thumbnail(File file, int size) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= size) {
            sample *= 2;
        }
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        try {
            return BitmapFactory.decodeFile(file.getPath(), d);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static Result prepareFile(File src, File out) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(src.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("That file isn't a picture QSky can read.");
        }
        int sample = 1;
        int longSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (longSide / (sample * 2) >= MAX_SIDE) {
            sample *= 2;
        }
        Bitmap decoded = null;
        for (int tries = 0; tries < 3; tries++) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try {
                decoded = BitmapFactory.decodeFile(src.getPath(), o);
            } catch (OutOfMemoryError e) {
                sample *= 2; // Smaller still; posting matters more than pixels.
                continue;
            }
            if (decoded == null) {
                throw new IOException("Couldn't decode that picture.");
            }
            break;
        }
        if (decoded == null) {
            throw new IOException("Not enough memory to open that picture.");
        }
        Bitmap upright;
        try {
            upright = transform(decoded, rotation(src));
        } catch (OutOfMemoryError e) {
            decoded.recycle();
            throw new IOException("Not enough memory to resize that picture.");
        }
        if (upright != decoded) {
            decoded.recycle();
        }
        try {
            return write(upright, out);
        } finally {
            upright.recycle();
        }
    }

    /** Degrees the picture must turn clockwise to stand upright. */
    private static int rotation(File file) {
        try {
            int o = new ExifInterface(file.getPath()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (o) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Scales {@code src} to fit {@link #MAX_SIDE}, turns it by
     * {@code degrees}, and flattens transparency onto white (JPEG has no
     * alpha). Returns {@code src} itself if nothing needed doing.
     */
    private static Bitmap transform(Bitmap src, int degrees) {
        int w = src.getWidth();
        int h = src.getHeight();
        float scale = Math.min(1f, (float) MAX_SIDE / Math.max(w, h));
        Bitmap b = src;
        if (scale < 1f || degrees != 0) {
            Matrix m = new Matrix();
            m.postScale(scale, scale);
            m.postRotate(degrees);
            b = Bitmap.createBitmap(src, 0, 0, w, h, m, true);
        }
        if (b.hasAlpha()) {
            Bitmap flat = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(flat);
            c.drawColor(Color.WHITE);
            c.drawBitmap(b, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
            if (b != src) {
                b.recycle();
            }
            b = flat;
        }
        return b;
    }

    /** Writes {@code b} as a JPEG under {@link #MAX_BYTES}, shrinking it if need be. */
    private static Result write(Bitmap b, File out) throws IOException {
        Bitmap current = b;
        try {
            for (int round = 0; round < 4; round++) {
                for (int q : QUALITIES) {
                    ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
                    current.compress(Bitmap.CompressFormat.JPEG, q, buf);
                    if (buf.size() <= MAX_BYTES) {
                        OutputStream os = new FileOutputStream(out);
                        try {
                            buf.writeTo(os);
                        } finally {
                            os.close();
                        }
                        return new Result(out, current.getWidth(), current.getHeight());
                    }
                }
                // Still too big at low quality (a very busy picture): shrink.
                int w = Math.max(1, current.getWidth() * 3 / 4);
                int h = Math.max(1, current.getHeight() * 3 / 4);
                Bitmap smaller = Bitmap.createScaledBitmap(current, w, h, true);
                if (current != b) {
                    current.recycle();
                }
                current = smaller;
            }
        } finally {
            if (current != b) {
                current.recycle();
            }
        }
        throw new IOException("Couldn't make that picture small enough for Bluesky.");
    }

    private static void copy(ContentResolver resolver, Uri source, File dest) throws IOException {
        InputStream in = resolver.openInputStream(source);
        if (in == null) {
            throw new IOException("Couldn't open that picture.");
        }
        OutputStream os = new FileOutputStream(dest);
        try {
            byte[] buf = new byte[16 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_SOURCE) {
                    throw new IOException("That picture is too large to open.");
                }
                os.write(buf, 0, n);
            }
        } finally {
            try {
                in.close();
            } finally {
                os.close();
            }
        }
    }
}
