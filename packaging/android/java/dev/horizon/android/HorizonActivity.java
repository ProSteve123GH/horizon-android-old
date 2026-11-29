package dev.horizon.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

/**
 * The game's activity. Chooses and loads the game library for this process
 * (stock, or a modded build if the player installed one) before `NativeActivity`
 * starts, so the trampoline and Java's JNI bindings resolve against the same library.
 * The in-game document flow is a SAF result callback.
 *
 * <p>A themed splash covers the native surface until the engine writes
 * `files/native/first-frame`, hiding the black gap while the library loads and
 * shaders compile; it draws the launcher's intro (mark, progress bar, starting
 * label) in the launcher's theme colours, and a 30s fallback makes sure it can
 * never stick permanently.
 */
public final class HorizonActivity extends android.app.NativeActivity {
    private native void nativeDocumentResult(int request, int result, String uri);

    private Handler handler;
    private Runnable poll;
    private View splash;

    @Override protected void onCreate(final Bundle savedInstanceState) {
        NativeMods.prepareAndLoad(this);
        super.onCreate(savedInstanceState);
        installSplash();
    }

    /** Adds the themed splash above the native surface and starts watching for the first frame. */
    private void installSplash() {
        SplashView overlay = new SplashView(this);
        addContentView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splash = overlay;

        final java.io.File marker = new java.io.File(new java.io.File(getFilesDir(), "native"), "first-frame");
        handler = new Handler(Looper.getMainLooper());
        poll = new Runnable() {
            @Override public void run() {
                if (marker.isFile()) {
                    hideSplash();
                } else {
                    handler.postDelayed(this, 100);
                }
            }
        };
        handler.postDelayed(poll, 100);
        handler.postDelayed(new Runnable() {
            @Override public void run() { hideSplash(); }
        }, 30000);
    }

    /** Fades and removes the overlay once, whether the marker or the timeout won. */
    private void hideSplash() {
        final View view = splash;
        if (view == null) return;
        splash = null;
        if (handler != null && poll != null) handler.removeCallbacks(poll);
        view.animate().alpha(0f).setDuration(250).withEndAction(new Runnable() {
            @Override public void run() {
                ViewParent parent = view.getParent();
                if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(view);
            }
        }).start();
    }

    @Override protected void onDestroy() {
        if (handler != null && poll != null) handler.removeCallbacks(poll);
        splash = null;
        super.onDestroy();
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 4101) return;
        nativeDocumentResult(request, result,
                data == null || data.getData() == null ? null : data.getData().toString());
    }

    /**
     * The first-frame splash: the launcher's intro as the game starts — the mark, a themed
     * progress bar that keeps moving while the game loads, and the starting label — drawn in the
     * launcher's dark theme colours (its `HorizonDark` colour scheme) through the theme's color
     * resources, and animated until the engine wrote the first-frame marker.
     */
    private static final class SplashView extends View {
        /** The launcher's intro units: its screen is about 450 of them tall in landscape. */
        private static final float INTRO_HEIGHT = 450f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final long start = SystemClock.uptimeMillis();
        private final int background;
        private final int accent;
        private final int muted;
        private final int track;

        SplashView(Context context) {
            super(context);
            background = context.getColor(R.color.horizon_background);
            accent = context.getColor(R.color.horizon_splash_accent);
            muted = context.getColor(R.color.horizon_splash_muted);
            track = context.getColor(R.color.horizon_splash_track);
        }

        private static int alpha(int color, float a) {
            return (Math.round((color >>> 24) * a) << 24) | (color & 0x00FFFFFF);
        }

        private void rounded(Canvas canvas, float x, float y, float w, float h, float r, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            rect.set(x, y, x + w, y + h);
            canvas.drawRoundRect(rect, r, r, paint);
        }

        private void text(Canvas canvas, String s, float cx, float top, float size, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(size);
            paint.setColor(color);
            canvas.drawText(s, cx, top - paint.ascent(), paint);
        }

        /** The bar's fill while the start goes on: a moving segment in the theme's accent. */
        private float bar_phase() {
            float t = (SystemClock.uptimeMillis() - start) / 1000f;
            return 0.5f - 0.5f * (float) Math.cos(t * Math.PI);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            // The launcher's units: its screen is about 450 of them tall in landscape.
            float u = Math.max(height / INTRO_HEIGHT, 1f);
            float w = width / u;
            float h = height / u;
            canvas.drawColor(background);

            float cx = w * 0.5f;
            float cy = Math.max(110f, Math.min(h * 0.37f, h - 150f));
            float size = Math.max(64f, Math.min(h * 0.19f, 88f));
            // The mark: the shield the launcher shows, the same drawable the old splash used.
            float markPx = Math.max(48f, Math.min(size * u, height * 0.4f));
            int mark = (int) markPx;
            int left = (int) (cx * u - mark / 2f);
            int top = (int) (cy * u - mark / 2f);
            Drawable shield = androidx.core.content.ContextCompat.getDrawable(
                    getContext(), R.drawable.horizon_splash);
            shield.setBounds(left, top, left + mark, top + mark);
            shield.draw(canvas);

            // The progress bar: the theme's track, with the accent fill moving while loading.
            float bw = Math.max(180f, Math.min(w * 0.34f, 260f)), bh = 6f;
            float bx = cx - bw / 2, by = h - 96f;
            rounded(canvas, bx * u, by * u, bw * u, bh * u, 3f * u, track);
            float segment = bw * 0.30f;
            float phase = bar_phase();
            rounded(canvas, (bx + (bw - segment) * phase) * u, by * u, segment * u,
                    bh * u, 3f * u, accent);

            text(canvas, getContext().getString(R.string.splash_starting), cx * u,
                    (by + 12f) * u, 11f * u, alpha(muted, 0.88f));
            // The bar moves until the engine wrote its first frame; the next draw follows it.
            postInvalidateOnAnimation();
        }
    }
}
