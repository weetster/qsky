package app.qsky.ui;

import android.content.Context;
import android.content.SharedPreferences;

/** User settings (not the session, which is in SessionStore). */
final class Prefs {

    private static final String FILE = "settings";
    private static final String SHOW_IMAGES = "show_images";

    private Prefs() {
    }

    static boolean showImages(Context context) {
        return prefs(context).getBoolean(SHOW_IMAGES, true);
    }

    static void setShowImages(Context context, boolean show) {
        prefs(context).edit().putBoolean(SHOW_IMAGES, show).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
