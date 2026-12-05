package ru.ytkab0bp.slicebeam.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.lang.ref.WeakReference;
import java.util.Random;

/**
 * A top-down orca that circles a pinhole camera cutout like a predator.
 *
 * The sprite is seen from above: nose at the origin, body trailing backwards, so rotating the canvas
 * pivots the animal around its <em>mouth</em> - the mouth stays on the orbit while the body swings
 * behind it. Orbit radius and speed wander (random targets, smoothly followed), giving an irregular
 * hunting path instead of a perfect circle; the jaws snap several times per lap.
 *
 * Idle until the user slices a model ({@link OrcaNotchState}). Minimal palette: grey water, black
 * body, white flanks, eye patches and mouth.
 */
public class OrcaNotchView extends View {
    private static final long LAP_MS = 30_000L;

    private static WeakReference<OrcaNotchView> active;
    private static boolean unlocked = false;

    private final Rect cutout;
    private final int stripHeight;
    private final Random random = new Random();

    private final Paint water = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint black = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouth = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ValueAnimator animator;
    private float phase;
    private float radiusTarget = 0.55f;
    private float radiusCurrent = 0.55f;
    private float[] biteTimes = new float[0];
    private int lastLap = -1;

    public OrcaNotchView(Context context, Rect cutout, int stripHeight) {
        super(context);
        this.cutout = new Rect(cutout);
        this.stripHeight = stripHeight;

        water.setColor(Color.argb(32, 128, 128, 128));
        black.setColor(Color.BLACK);
        white.setColor(Color.WHITE);
        outline.setColor(Color.WHITE);
        outline.setStyle(Paint.Style.STROKE);
        mouth.setColor(Color.argb(255, 25, 25, 25));
        ring.setColor(Color.argb(90, 200, 200, 200));
        ring.setStyle(Paint.Style.STROKE);

        unlocked = OrcaNotchState.isSliced();
        active = new WeakReference<>(this);

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public static void onSliceCompleted() {
        android.os.Looper looper = android.os.Looper.myLooper();
        if (looper == null || looper != android.os.Looper.getMainLooper()) {
            ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(OrcaNotchView::onSliceCompleted);
            return;
        }
        unlocked = true;
        OrcaNotchView v = active == null ? null : active.get();
        if (v != null) {
            v.start();
            v.invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        active = new WeakReference<>(this);
        if (unlocked) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    public void start() {
        if (animator != null || !unlocked) return;
        android.os.Looper looper = android.os.Looper.myLooper();
        if (looper == null || looper != android.os.Looper.getMainLooper()) {
            ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(this::start);
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(LAP_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        try {
            animator.start();
        } catch (Throwable t) {
            animator = null;
        }
    }

    public void stop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        if (w <= 0 || cutout.isEmpty()) return;

        float holeCx = cutout.centerX();
        float holeCy = cutout.centerY();
        float holeR = Math.max(cutout.width(), cutout.height()) * 0.5f;
        float scale = Math.max(0.9f, stripHeight / 40f);
        float bodyLen = 26f * scale;

        canvas.drawRect(0, 0, w, stripHeight, water);

        float minR = holeR + bodyLen * 0.20f;
        float maxR = Math.min(holeCx, w - holeCx) - bodyLen * 0.55f;
        maxR = Math.max(minR + bodyLen * 0.30f, maxR);
        maxR = Math.min(maxR, stripHeight * 0.45f + holeR);

        if (!unlocked) {
            drawOrca(canvas, holeCx - holeR - bodyLen * 0.55f, holeCy, 0f, 0f, scale);
            return;
        }

        // Radius wanders: a new random target a few times per lap, followed smoothly.
        int lap = (int) (phase * 4f);
        if (lap != lastLap) {
            lastLap = lap;
            radiusTarget = random.nextFloat();
            int count = 2 + random.nextInt(3);
            biteTimes = new float[count];
            for (int i = 0; i < count; i++) biteTimes[i] = random.nextFloat();
        }
        radiusCurrent += (radiusTarget - radiusCurrent) * 0.05f;

        float jaw = 0f;
        for (float bite : biteTimes) {
            float dt = phase - bite;
            if (dt >= 0f && dt < 0.05f) {
                jaw = Math.max(jaw, Math.abs((float) Math.sin(dt / 0.05f * Math.PI * 3f)));
            }
        }

        float radius = minR + (maxR - minR) * radiusCurrent;
        radius -= bodyLen * 0.12f * jaw;                     // lunge while biting

        double theta = phase * Math.PI * 2.0;
        float cx = holeCx + (float) Math.cos(theta) * radius;
        float cy = holeCy + (float) Math.sin(theta) * radius * 0.42f;

        // Mouth points along the tangent; the body pivots behind it.
        float heading = (float) Math.toDegrees(Math.atan2(
                Math.cos(theta) * radius * 0.42f, -Math.sin(theta) * radius));

        for (int i = 0; i < 3; i++) {
            float rp = (phase * 3f + i / 3f) % 1f;
            ring.setAlpha((int) (55 * (1f - rp)));
            canvas.drawCircle(holeCx, holeCy, holeR + rp * (maxR - holeR), ring);
        }

        drawOrca(canvas, cx, cy, heading, jaw, scale);

        if (jaw > 0.5f) {
            ring.setAlpha((int) (140 * jaw));
            float dir = (float) Math.toRadians(heading);
            for (int i = 0; i < 3; i++) {
                canvas.drawCircle(cx + (float) Math.cos(dir) * (i + 1) * 2.4f * scale,
                        cy + (float) Math.sin(dir) * (i + 1) * 2.4f * scale,
                        (0.8f + i * 0.4f) * scale, ring);
            }
        }
    }

    /**
     * Top-down orca: the mouth is at {@code (x, y)} and the body extends along -X before rotation, so
     * the canvas rotation pivots the animal around its mouth.
     */
    private void drawOrca(Canvas canvas, float x, float y, float heading, float jaw, float scale) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(heading);
        canvas.scale(scale, scale);

        Path body = new Path();
        body.moveTo(0f, 0f);
        body.cubicTo(-3.5f, -4.6f, -10f, -5.2f, -15.5f, -3.0f);
        body.cubicTo(-18.5f, -1.7f, -20.5f, -0.9f, -21f, 0f);
        body.cubicTo(-20.5f, 0.9f, -18.5f, 1.7f, -15.5f, 3.0f);
        body.cubicTo(-10f, 5.2f, -3.5f, 4.6f, 0f, 0f);
        body.close();
        canvas.drawPath(body, black);
        outline.setStrokeWidth(0.4f);
        canvas.drawPath(body, outline);

        Path flukes = new Path();
        flukes.moveTo(-20.6f, 0f);
        flukes.lineTo(-25.5f, -3.4f);
        flukes.quadTo(-23.2f, 0f, -25.5f, 3.4f);
        flukes.close();
        canvas.drawPath(flukes, black);
        canvas.drawPath(flukes, outline);

        Path fin = new Path();
        fin.moveTo(-9.5f, 0f);
        fin.cubicTo(-12f, -1.5f, -14.5f, -1.6f, -16.5f, -0.4f);
        fin.cubicTo(-15f, 0.9f, -12.5f, 1.2f, -9.5f, 0f);
        fin.close();
        canvas.drawPath(fin, black);
        canvas.drawPath(fin, outline);

        Path pec = new Path();
        pec.moveTo(-5.6f, -4.0f);
        pec.cubicTo(-8.6f, -7.4f, -11.6f, -8.2f, -12.8f, -7.2f);
        pec.cubicTo(-11.1f, -5.6f, -8.6f, -3.6f, -7.0f, -2.4f);
        pec.close();
        canvas.drawPath(pec, black);
        canvas.drawPath(pec, outline);
        canvas.save();
        canvas.scale(1f, -1f);
        canvas.drawPath(pec, black);
        canvas.drawPath(pec, outline);
        canvas.restore();

        // White flanks: belly showing along the sides, chin to tail root.
        Path flank = new Path();
        flank.moveTo(-1.6f, -3.4f);
        flank.cubicTo(-7f, -5.0f, -14f, -3.4f, -19.6f, -0.9f);
        flank.cubicTo(-14f, -1.4f, -7f, -2.1f, -1.6f, -3.4f);
        flank.close();
        canvas.drawPath(flank, white);
        canvas.save();
        canvas.scale(1f, -1f);
        canvas.drawPath(flank, white);
        canvas.restore();

        // Eye patches.
        canvas.drawOval(-5.6f, -4.4f, -1.8f, -2.2f, white);
        canvas.save();
        canvas.scale(1f, -1f);
        canvas.drawOval(-5.6f, -4.4f, -1.8f, -2.2f, white);
        canvas.restore();

        canvas.drawCircle(-3.4f, -3.2f, 0.42f, black);
        canvas.save();
        canvas.scale(1f, -1f);
        canvas.drawCircle(-3.4f, -3.2f, 0.42f, black);
        canvas.restore();

        // Jaws: snout halves hinged at the mouth.
        float open = 3f + jaw * 17f;
        Path jawUp = new Path();
        jawUp.moveTo(0f, 0f);
        jawUp.cubicTo(-1.6f, -2.6f, -2.4f, -3.6f, -3.4f, -3.9f);
        jawUp.lineTo(-2.2f, -0.4f);
        jawUp.close();
        Path jawDown = new Path();
        jawDown.moveTo(0f, 0f);
        jawDown.cubicTo(-1.6f, 2.6f, -2.4f, 3.6f, -3.4f, 3.9f);
        jawDown.lineTo(-2.2f, 0.4f);
        jawDown.close();

        canvas.save();
        canvas.rotate(-open);
        canvas.drawPath(jawUp, mouth);
        canvas.restore();
        canvas.save();
        canvas.rotate(open);
        canvas.drawPath(jawDown, mouth);
        canvas.restore();

        canvas.restore();
    }
}
