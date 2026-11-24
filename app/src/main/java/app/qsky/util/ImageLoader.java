package app.qsky.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import app.qsky.net.HttpClients;

/**
 * Loads images into ImageViews, downloading through the app's one OkHttp
 * client ({@link HttpClients#shared}) and decoding at the size they're
 * shown, never larger.
 *
 * Memory: decoded bitmaps are RGB_565 (2 bytes a pixel) and kept in a small
 * LRU cache measured in bytes. There's no disk cache.
 *
 * List rows are recycled, so each ImageView remembers which image it wants
 * (its tag). A finished download only goes to views that still want it, and
 * a queued download nobody wants any more is skipped. The newest request
 * runs first, so the rows on screen load before ones scrolled past.
 *
 * Call everything except the constructor on the UI thread.
 */
public final class ImageLoader {

    /** Told on the UI thread when a view's image has been set, or has failed. */
    public interface Listener {
        void loaded(boolean ok);
    }

    /** Give up on images bigger than this (bytes, before decoding). */
    private static final int MAX_DOWNLOAD = 8 * 1024 * 1024;
    private static final int THREADS = 3;

    private static ImageLoader instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache;
    private final Map<String, Job> pending = new HashMap<String, Job>();
    private final ThreadPoolExecutor executor;

    /** One download + decode, shared by every view that wants it. */
    private static final class Job {
        final String key;
        final String url;
        final int width;
        final int height;
        final boolean cover;
        final List<ImageView> views = new ArrayList<ImageView>();
        final List<Listener> listeners = new ArrayList<Listener>();
        volatile boolean cancelled;

        Job(String key, String url, int width, int height, boolean cover) {
            this.key = key;
            this.url = url;
            this.width = width;
            this.height = height;
            this.cover = cover;
        }
    }

    public static synchronized ImageLoader get(Context context) {
        if (instance == null) {
            instance = new ImageLoader(context.getApplicationContext());
        }
        return instance;
    }

    private ImageLoader(Context app) {
        this.app = app;
        // About an eighth of the heap, at most 12 MB: room for a few screens
        // of thumbnails without crowding the rest of the app.
        int size = (int) Math.min(Runtime.getRuntime().maxMemory() / 8, 12L * 1024 * 1024);
        cache = new LruCache<String, Bitmap>(size) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getRowBytes() * value.getHeight();
            }
        };
        executor = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS,
                new LifoQueue(), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "qsky-img");
                        t.setDaemon(true);
                        t.setPriority(Thread.MIN_PRIORITY + 1);
                        return t;
                    }
                });
        executor.allowCoreThreadTimeOut(true);
    }

    /**
     * Shows {@code url} in {@code view}, scaled to fit a width x height box
     * in pixels: to fill it if {@code cover} (for centre-crop), otherwise to
     * fit inside it. The view is cleared while the image loads.
     */
    public void load(ImageView view, String url, int width, int height, boolean cover,
            Listener listener) {
        String key = url + "|" + width + "x" + height + (cover ? "c" : "f");
        Bitmap b = cache.get(key);
        if (b != null) {
            if (!key.equals(view.getTag())) {
                cancel(view);
                view.setTag(key);
            }
            view.setImageBitmap(b);
            if (listener != null) {
                listener.loaded(true);
            }
            return;
        }
        Job job = pending.get(key);
        if (job != null && job.views.contains(view)) {
            // Already on its way to this view (the row was bound again).
            if (listener != null && !job.listeners.contains(listener)) {
                job.listeners.add(listener);
            }
            return;
        }
        cancel(view);
        view.setTag(key);
        if (job == null) {
            job = new Job(key, url, Math.max(1, width), Math.max(1, height), cover);
            pending.put(key, job);
            final Job j = job;
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    runJob(j);
                }
            });
        }
        job.views.add(view);
        if (listener != null) {
            job.listeners.add(listener);
        }
    }

    /** Clears {@code view} and stops loading into it. */
    public void cancel(ImageView view) {
        Object old = view.getTag();
        view.setTag(null);
        view.setImageDrawable(null);
        if (!(old instanceof String)) {
            return;
        }
        Job job = pending.get(old);
        if (job != null) {
            job.views.remove(view);
            if (job.views.isEmpty()) {
                job.cancelled = true;
                pending.remove(old);
            }
        }
    }

    /** Empties the memory cache (low memory, or images turned off). */
    public void clearCache() {
        cache.evictAll();
    }

    /** Frees part of the cache when the system is short of memory. */
    public void trim(boolean all) {
        if (all) {
            cache.evictAll();
        } else {
            cache.trimToSize(cache.size() / 2);
        }
    }

    // ---- Worker threads ----

    private void runJob(final Job job) {
        Bitmap bitmap = null;
        if (!job.cancelled) {
            try {
                bitmap = fetch(job);
            } catch (Exception e) {
                bitmap = null;
            } catch (OutOfMemoryError e) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cache.evictAll();
                    }
                });
                bitmap = null;
            }
        }
        final Bitmap result = bitmap;
        main.post(new Runnable() {
            @Override
            public void run() {
                finish(job, result);
            }
        });
    }

    private Bitmap fetch(Job job) throws Exception {
        OkHttpClient client = HttpClients.shared(app);
        Request request = new Request.Builder().url(job.url).build();
        byte[] data;
        Response response = client.newCall(request).execute();
        try {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                return null;
            }
            long length = body.contentLength();
            if (length > MAX_DOWNLOAD) {
                return null;
            }
            data = body.bytes();
        } finally {
            response.close();
        }
        if (job.cancelled || data.length > MAX_DOWNLOAD) {
            return null;
        }
        return decode(data, job.width, job.height, job.cover);
    }

    /** Decodes at the smallest size that still fills (or fits) the box. */
    static Bitmap decode(byte[] data, int boxW, int boxH, boolean cover) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        if (w <= 0 || h <= 0) {
            return null;
        }
        float sx = (float) boxW / w;
        float sy = (float) boxH / h;
        float scale = Math.min(1f, cover ? Math.max(sx, sy) : Math.min(sx, sy));

        int sample = 1;
        while (w / (sample * 2) >= w * scale && h / (sample * 2) >= h * scale) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        opts.inDither = true;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        if (b == null) {
            return null;
        }
        // inSampleSize only halves; scale the rest of the way if it's
        // still much bigger than needed.
        int tw = Math.max(1, Math.round(w * scale));
        int th = Math.max(1, Math.round(h * scale));
        if (b.getWidth() > tw * 5 / 4 && b.getHeight() > th * 5 / 4) {
            Bitmap scaled = Bitmap.createScaledBitmap(b, tw, th, true);
            if (scaled != b) {
                b.recycle();
                b = scaled;
            }
        }
        return b;
    }

    // ---- UI thread ----

    private void finish(Job job, Bitmap bitmap) {
        if (pending.get(job.key) == job) {
            pending.remove(job.key);
        }
        if (bitmap != null) {
            cache.put(job.key, bitmap);
        }
        for (ImageView v : job.views) {
            if (job.key.equals(v.getTag())) {
                v.setImageBitmap(bitmap);
            }
        }
        if (!job.cancelled) {
            for (Listener l : job.listeners) {
                l.loaded(bitmap != null);
            }
        }
    }

    /** Hands the newest task to the next free thread. */
    private static final class LifoQueue extends LinkedBlockingDeque<Runnable> {
        @Override
        public boolean offer(Runnable r) {
            return offerFirst(r);
        }
    }
}
