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

/**
 * The orca that lives next to a pinhole camera cutout.
 *
 * Only attached when the display actually has a small cutout in the status bar (see
 * MainActivity). It swims along the status bar, opens its jaws as it reaches the camera hole,
 * bites, recoils and swims on; the loop then restarts from the other side.
 *
 * Minimal palette on purpose: grey water, black body, white belly and eye. The outline is a thin
 * white stroke so the animal stays readable on a dark status bar as well as on a light one.
 */
public class OrcaNotchView extends View {
    private static final long CYCLE_MS = 7000L;

    /** Cutout rect in window coordinates, and the strip the animation is allowed to use. */
    private final Rect cutout;
    private final int stripHeight;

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

    private float phase;
    private ValueAnimator animator;

    public OrcaNotchView(Context context, Rect cutout, int stripHeight) {
        super(context);
        this.cutout = new Rect(cutout);
        this.stripHeight = stripHeight;

        waterPaint.setColor(Color.argb(38, 128, 128, 128));
        bodyPaint.setColor(Color.BLACK);
        bellyPaint.setColor(Color.WHITE);
        outlinePaint.setColor(Color.WHITE);
        outlinePaint.setStyle(Paint.Style.STROKE);
        mouthPaint.setColor(Color.argb(255, 30, 30, 30));
        eyePaint.setColor(Color.WHITE);
        bubblePaint.setColor(Color.argb(110, 200, 200, 200));
        bubblePaint.setStyle(Paint.Style.STROKE);

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    public void start() {
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(CYCLE_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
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
        float swimY = holeCy;
        float scale = Math.max(1f, stripHeight / 24f);       // body length ~ 22 units

        // ---- water: a soft band and a few expanding ripples around the hole ----
        canvas.drawRect(0, 0, w, stripHeight, waterPaint);
        for (int i = 0; i < 3; i++) {
            float rp = (phase * 3f + i / 3f) % 1f;
            bubblePaint.setAlpha((int) (70 * (1f - rp)));
            canvas.drawCircle(holeCx, holeCy, holeR + rp * holeR * 2.4f, bubblePaint);
        }

        // ---- motion: swim in from the left, bite at the hole, leave to the right ----
        float bodyLen = 22f * scale;
        float travelStart = -bodyLen * 1.5f;
        float biteX = holeCx - holeR - bodyLen * 0.10f;
        float travelEnd = w + bodyLen * 1.5f;

        float x;
        float jaw;              // 0 closed, 1 wide open
        float headDown;         // slight pitch while biting
        if (phase < 0.62f) {
            float t = phase / 0.62f;
            float e = t * t * (3 - 2 * t);                  // smoothstep
            x = travelStart + (biteX - travelStart) * e;
            jaw = t > 0.82f ? (t - 0.82f) / 0.18f : 0f;     // open on approach
            headDown = jaw * 6f;
        } else if (phase < 0.72f) {
            float t = (phase - 0.62f) / 0.10f;              // bite: snap shut
            x = biteX + t * scale * 2f;
            jaw = 1f - Math.min(1f, t * 2.6f);
            headDown = (1f - t) * 6f;
        } else {
            float t = (phase - 0.72f) / 0.28f;
            float e = t * t;
            x = biteX + (travelEnd - biteX) * e;
            jaw = 0f;
            headDown = -4f * (1f - t);
        }
        float bob = (float) Math.sin(phase * Math.PI * 6f) * scale * 1.2f;

        canvas.save();
        canvas.translate(x, swimY + bob);
        canvas.rotate(headDown);
        canvas.scale(scale, scale);

        // ---- body (nose at +X), belly patch, dorsal fin, tail ----
        body.reset();
        body.moveTo(11f, 0f);                               // nose
        body.cubicTo(9f, -3.2f, 4f, -3.8f, 0f, -3.4f);
        body.cubicTo(-4f, -3f, -7f, -1.8f, -9f, 0f);        // tail root
        body.cubicTo(-7f, 1.8f, -4f, 3f, 0f, 3.4f);
        body.cubicTo(4f, 3.8f, 9f, 3.2f, 11f, 0f);
        body.close();
        canvas.drawPath(body, bodyPaint);
        outlinePaint.setStrokeWidth(0.45f);
        canvas.drawPath(body, outlinePaint);

        // tail flukes
        Path tail = new Path();
        tail.moveTo(-9f, 0f);
        tail.lineTo(-12.4f, -2.6f);
        tail.lineTo(-11.2f, 0f);
        tail.lineTo(-12.4f, 2.6f);
        tail.close();
        canvas.drawPath(tail, bodyPaint);
        canvas.drawPath(tail, outlinePaint);

        // dorsal fin
        Path fin = new Path();
        fin.moveTo(1.5f, -3.2f);
        fin.quadTo(-0.2f, -6.4f, -2.6f, -3.4f);
        fin.close();
        canvas.drawPath(fin, bodyPaint);
        canvas.drawPath(fin, outlinePaint);

        // white belly / flank patch
        belly.reset();
        belly.moveTo(8.5f, 0.6f);
        belly.cubicTo(5f, 2.9f, 0f, 3.2f, -5f, 1.6f);
        belly.cubicTo(-2f, 2.2f, 3f, 2.4f, 8.5f, 0.6f);
        belly.close();
        canvas.drawPath(belly, bellyPaint);

        // eye patch + eye
        canvas.drawCircle(7.6f, -1f, 0.9f, eyePaint);
        canvas.drawCircle(7.9f, -1f, 0.42f, bodyPaint);

        // ---- jaws: two tapered wedges hinged at the mouth, opening by `jaw` ----
        float open = 5.5f + jaw * 16f;                     // degrees
        canvas.save();
        canvas.translate(10.6f, 0f);
        canvas.rotate(-open);
        jawUpper.reset();
        jawUpper.moveTo(0f, 0f);
        jawUpper.lineTo(3.4f, -0.9f);
        jawUpper.lineTo(2.6f, 0.15f);
        jawUpper.close();
        canvas.drawPath(jawUpper, mouthPaint);
        canvas.restore();

        canvas.save();
        canvas.translate(10.6f, 0f);
        canvas.rotate(open);
        jawLower.reset();
        jawLower.moveTo(0f, 0f);
        jawLower.lineTo(3.2f, 0.9f);
        jawLower.lineTo(2.4f, -0.15f);
        jawLower.close();
        canvas.drawPath(jawLower, mouthPaint);
        canvas.restore();

        canvas.restore();

        // ---- bite bubbles right after the jaws close ----
        if (phase >= 0.66f && phase < 0.78f) {
            float t = (phase - 0.66f) / 0.12f;
            float bx = holeCx - holeR - 2f * scale;
            for (int i = 0; i < 4; i++) {
                float rr = (0.8f + i * 0.7f) * scale;
                bubblePaint.setAlpha((int) (150 * (1f - t)));
                canvas.drawCircle(bx - t * 10f * scale, holeCy + (i - 1.5f) * 1.4f * scale + t * 3f * scale, rr, bubblePaint);
            }
        }

        postInvalidateOnAnimation();
    }
}
