package app.qsky.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Runs network work on one background thread and delivers the result on
 * the UI thread, unless the activity has finished by then. One thread keeps
 * requests in order and memory use low.
 */
public final class Background {

    public interface Job<T> {
        T run() throws Exception;
    }

    public interface Callback<T> {
        void done(T result, Exception error);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "qsky-net");
            t.setDaemon(true);
            return t;
        }
    });

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Background() {
    }

    public static <T> void run(final Activity owner, final Job<T> job, final Callback<T> callback) {
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                T result = null;
                Exception error = null;
                try {
                    result = job.run();
                } catch (Exception e) {
                    error = e;
                }
                final T r = result;
                final Exception err = error;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (owner == null || !owner.isFinishing()) {
                            callback.done(r, err);
                        }
                    }
                });
            }
        });
    }
}
