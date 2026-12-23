package port.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** The overlay menu's handle on the screen's edge: a thin bar in a strip a finger can find. A swipe away from the edge
 *  opens the menu; pressed and held, it follows the finger along the edge or to the other one, since another app's edge
 *  panel may have the same spot. */
final class MenuHandle extends View {
    interface Listener {
        void swiped();
        /** The finger moves the handle: raw screen position; done when it lifts. */
        void dragged(float rawX, float rawY, boolean done);
    }

    static final int WIDTH_DP = 22, HEIGHT_DP = 72;
    private static final int SWIPE_DP = 24, SLOP_DP = 8;
    private static final long HOLD_MS = 400;

    private final Listener listener;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean right = true, quiet, previewed, moving, tracking;
    private int opacity = 55;
    private float downX, downY;
    private final Runnable hold = () -> {
        moving = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    };

    MenuHandle(Context context, String description, Listener listener) {
        super(context);
        this.listener = listener;
        density = getResources().getDisplayMetrics().density;
        setContentDescription(description);
        setFocusable(false);
    }

    void side(boolean right) { this.right = right; invalidate(); }
    /** Fainter, while a controller is in use. */
    void quiet(boolean on) { if (quiet != on) { quiet = on; invalidate(); } }

    /** The bar's opacity in percent, while no finger is on it. */
    void opacity(int percent) { opacity = percent; invalidate(); }
    /** Shown for a setting of its own: as it looks without a controller. */
    void preview(boolean on) { previewed = on; invalidate(); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = event.getRawX(), y = event.getRawY();
        switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
            downX = x; downY = y; tracking = true; moving = false;
            handler.postDelayed(hold, HOLD_MS);
            break;
        case MotionEvent.ACTION_MOVE:
            if (moving) { listener.dragged(x, y, false); break; }
            if (!tracking) break;
            if (Math.hypot(x - downX, y - downY) > SLOP_DP * density) handler.removeCallbacks(hold);
            float inwards = right ? downX - x : x - downX;
            if (inwards > SWIPE_DP * density && inwards > Math.abs(y - downY)) { tracking = false; listener.swiped(); }
            break;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
            handler.removeCallbacks(hold);
            if (moving) listener.dragged(x, y, true);
            moving = tracking = false;
            break;
        default: break;
        }
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = (moving ? 8 : 4) * density, gap = 4 * density, half = 24 * density, middle = getHeight() / 2f;
        float left = right ? getWidth() - gap - width : gap;
        float strength = moving || tracking ? 0.94f : opacity / 100f * (quiet && !previewed ? 0.4f : 1);
        paint.setColor(Math.round(255 * strength) << 24 | 0xFFFFFF);
        canvas.drawRoundRect(left, middle - half, left + width, middle + half, width / 2, width / 2, paint);
        paint.setColor(Math.round(140 * strength) << 24);   // an outline, for bright pictures
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(density);
        canvas.drawRoundRect(left, middle - half, left + width, middle + half, width / 2, width / 2, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
