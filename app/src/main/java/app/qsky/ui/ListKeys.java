package app.qsky.ui;

import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;

/**
 * Keyboard navigation shared by post lists: T top, B bottom, Space /
 * Shift+Space page down / up, J / K next / previous post.
 */
final class ListKeys {

    private ListKeys() {
    }

    /** Handles a navigation key. Returns false if it isn't one. */
    static boolean handle(ListView list, int count, KeyEvent event) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_T:
                list.setSelection(0);
                return true;
            case KeyEvent.KEYCODE_B:
                list.setSelection(Math.max(0, count - 1));
                return true;
            case KeyEvent.KEYCODE_SPACE:
                int distance = (int) (list.getHeight() * 0.85f);
                list.smoothScrollBy(event.isShiftPressed() ? -distance : distance, 200);
                return true;
            case KeyEvent.KEYCODE_J:
                list.setSelection(Math.min(count - 1, current(list) + 1));
                return true;
            case KeyEvent.KEYCODE_K:
                list.setSelection(Math.max(0, current(list) - 1));
                return true;
            default:
                return false;
        }
    }

    /** Enter (or the trackpad/D-pad centre) opens the current post. */
    static boolean isOpenKey(KeyEvent event) {
        int k = event.getKeyCode();
        return k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    /**
     * The post the keyboard acts on: the selected row when not in touch mode,
     * otherwise the top row, unless only a sliver of it is still on screen.
     */
    static int current(ListView list) {
        int selected = list.getSelectedItemPosition();
        if (!list.isInTouchMode() && selected != ListView.INVALID_POSITION) {
            return selected;
        }
        int first = list.getFirstVisiblePosition();
        View top = list.getChildAt(0);
        if (top != null && list.getChildCount() > 1 && top.getTop() < 0
                && top.getBottom() < list.getHeight() / 5) {
            first++;
        }
        return first;
    }
}
