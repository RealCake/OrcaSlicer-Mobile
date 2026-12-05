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
 * The orca that circles a pinhole camera cutout and takes bites out of it.
 *
 * It orbits the hole like a predator, snapping its jaws several times per lap at random moments,
 * with a little jitter on each bite. The palette stays minimal - grey water, black body, fully
 * white belly - and the whole thing only moves once the user has sliced a model
 * ({@link OrcaNotchState}); before that the animal sits still beside the hole.
 */
public class OrcaNotchView extends View {
    private static final long LAP_MS = 26_000L;

    private static WeakReference<OrcaNotchView> active;
    private static boolean unlocked = false;

    private final Rect cutout;
    private final int stripHeight;
    private final Random random = new Random();

    private final Paint waterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bellyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eyePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path body = new Path();
    private final Path belly = new Path();
    private final Path jawUpper = new Path();
    private final Path jawLower = new Path();

    private ValueAnimator animator;
    private float phase;
    /** Normalized moments of the lap at which the jaws snap. */
    private float[] biteTimes = new float[0];
    private int lastCycle = -1;

    public OrcaNotchView(Context context, Rect cutout, int stripHeight) {
        super(context);
        this.cutout = new Rect(cutout);
        this.stripHeight = stripHeight;

        waterPaint.setColor(Color.argb(34, 128, 128, 128));
        bodyPaint.setColor(Color.BLACK);
        bellyPaint.setColor(Color.WHITE);
        outlinePaint.setColor(Color.WHITE);
        outlinePaint.setStyle(Paint.Style.STROKE);
        mouthPaint.setColor(Color.argb(255, 40, 40, 40));
        eyePaint.setColor(Color.WHITE);
        bubblePaint.setColor(Color.argb(120, 200, 200, 200));
        bubblePaint.setStyle(Paint.Style.STROKE);

        unlocked = OrcaNotchState.isSliced();
        active = new WeakReference<>(this);

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Called by {@link OrcaNotchState#markSliced()} when a slice finishes. */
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
            animator = null;   // a decorative animation must never take the app down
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
        float scale = Math.max(1f, stripHeight / 30f);
        float bodyLen = 22f * scale;

        canvas.drawRect(0, 0, w, stripHeight, waterPaint);

        if (!unlocked) {
            // Stale until the first slice: the animal waits beside the hole, jaws closed.
            drawOrca(canvas, holeCx - holeR - bodyLen * 0.75f, holeCy, 0f, 0f, scale, false);
            return;
        }

        // One lap per LAP_MS; the lap itself is slow and the bites are quick.
        int cycle = (int) (phase * 1_000f);
        if (cycle / 1000 != lastCycle) {
            lastCycle = cycle / 1000;
            // 3-5 violent bites at random moments of the lap.
            int count = 3 + random.nextInt(3);
            biteTimes = new float[count];
            for (int i = 0; i < count; i++) biteTimes[i] = random.nextFloat();
        }

        float jaw = 0f;
        for (float bite : biteTimes) {
            float dt = phase - bite;
            if (dt >= 0f && dt < 0.035f) {
                // Three fast snaps inside one bite window.
                jaw = Math.max(jaw, Math.abs((float) Math.sin(dt / 0.035f * Math.PI * 3f)));
            }
        }

        // Orbit: slightly elliptical because the strip is short, with random radius wobble.
        float wobble = (float) Math.sin(phase * Math.PI * 6f) * 0.12f;
        float orbitR = holeR + bodyLen * (0.55f + wobble);
        double theta = phase * Math.PI * 2.0;
        float x = holeCx + (float) Math.cos(theta) * orbitR;
        float y = holeCy + (float) Math.sin(theta) * orbitR * 0.45f;

        // Nose points along the tangent, i.e. perpendicular to the radius.
        float tangent = (float) Math.toDegrees(Math.atan2(Math.cos(theta) * 0.45f, -Math.sin(theta)));
        float jitter = jaw > 0.2f ? (random.nextFloat() - 0.5f) * 3f * jaw : 0f;

        // Rings around the hole, expanding as the animal circles.
        for (int i = 0; i < 3; i++) {
            float rp = (phase * 3f + i / 3f) % 1f;
            bubblePaint.setAlpha((int) (60 * (1f - rp)));
            canvas.drawCircle(holeCx, holeCy, holeR + rp * orbitR * 0.9f, bubblePaint);
        }

        drawOrca(canvas, x + jitter, y, tangent, jaw, scale, true);
    }

    /** Draws the animal with its nose along +X, rotated by {@code rotation} degrees. */
    private void drawOrca(Canvas canvas, float x, float y, float rotation, float jaw, float scale, boolean moving) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(rotation);
        canvas.scale(scale, scale);

        body.reset();
        body.moveTo(11f, 0f);
        body.cubicTo(9f, -3.4f, 4f, -4f, 0f, -3.6f);
        body.cubicTo(-4f, -3.2f, -7f, -1.9f, -9f, 0f);
        body.cubicTo(-7f, 1.9f, -4f, 3.2f, 0f, 3.6f);
        body.cubicTo(4f, 4f, 9f, 3.4f, 11f, 0f);
        body.close();
        canvas.drawPath(body, bodyPaint);
        outlinePaint.setStrokeWidth(0.45f);
        canvas.drawPath(body, outlinePaint);

        Path tail = new Path();
        tail.moveTo(-9f, 0f);
        tail.lineTo(-12.6f, -2.8f);
        tail.lineTo(-11.3f, 0f);
        tail.lineTo(-12.6f, 2.8f);
        tail.close();
        canvas.drawPath(tail, bodyPaint);
        canvas.drawPath(tail, outlinePaint);

        Path fin = new Path();
        fin.moveTo(1.6f, -3.4f);
        fin.quadTo(-0.4f, -7f, -3f, -3.6f);
        fin.close();
        canvas.drawPath(fin, bodyPaint);
        canvas.drawPath(fin, outlinePaint);

        // Belly: the whole underside is white, from the chin to the tail root.
        belly.reset();
        belly.moveTo(10.2f, 0.1f);
        belly.cubicTo(7.2f, 3.6f, 1.0f, 4.1f, -5.5f, 2.4f);
        belly.cubicTo(-7.2f, 1.9f, -8.4f, 1.0f, -9.0f, 0.1f);
        belly.cubicTo(-6.5f, 1.2f, -1.0f, 1.9f, 10.2f, 0.1f);
        belly.close();
        canvas.drawPath(belly, bellyPaint);

        // Eye patch.
        canvas.save();
        canvas.translate(7.4f, -1.1f);
        eyePaint.setColor(Color.WHITE);
        canvas.drawOval(-1.5f, -0.95f, 1.5f, 0.95f, eyePaint);
        canvas.drawCircle(0.3f, 0f, 0.45f, bodyPaint);
        canvas.restore();

        // Jaws: two wedges hinged at the mouth; they snap shut during a bite.
        float open = 4f + jaw * 20f;
        canvas.save();
        canvas.translate(10.7f, 0f);
        canvas.rotate(-open);
        jawUpper.reset();
        jawUpper.moveTo(0f, 0f);
        jawUpper.lineTo(3.6f, -1f);
        jawUpper.lineTo(2.8f, 0.15f);
        jawUpper.close();
        canvas.drawPath(jawUpper, mouthPaint);
        canvas.restore();

        canvas.save();
        canvas.translate(10.7f, 0f);
        canvas.rotate(open);
        jawLower.reset();
        jawLower.moveTo(0f, 0f);
        jawLower.lineTo(3.4f, 1f);
        jawLower.lineTo(2.6f, -0.15f);
        jawLower.close();
        canvas.drawPath(jawLower, mouthPaint);
        canvas.restore();

        canvas.restore();

        if (moving && jaw > 0.55f) {
            // Bubbles escaping the mouth during a bite.
            bubblePaint.setAlpha((int) (140 * jaw));
            float bx = x + (float) Math.cos(Math.toRadians(rotation)) * 12f * scale;
            float by = y + (float) Math.sin(Math.toRadians(rotation)) * 12f * scale;
            for (int i = 0; i < 3; i++) {
                canvas.drawCircle(bx + i * 1.6f * scale, by + (i - 1) * 1.4f * scale,
                        (0.9f + i * 0.5f) * scale, bubblePaint);
            }
        }
    }
}
