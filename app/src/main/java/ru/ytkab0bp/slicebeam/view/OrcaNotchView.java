package ru.ytkab0bp.slicebeam.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.Random;

/**
 * A top-down orca that hunts a pinhole camera cutout.
 *
 * The movement is a tiny steering simulation rather than a keyframed path: the animal carries a
 * velocity, gets steering accelerations (a tangential component that keeps it circling, a weak radial
 * component that lets the radius breathe, and drag), and occasionally commits to an attack where it
 * accelerates straight at the hole, chomps when close enough, recoils off the impulse and then goes
 * back to circling. Randomness is injected into the orbit direction, the attack timings and a small
 * wander force, so no two laps look the same.
 *
 * The sprite is drawn from above with the nose at the origin and the body along -X, so rotating the
 * canvas by the velocity heading pivots the animal around its mouth. Idle until the first slice.
 */
public class OrcaNotchView extends View {
    private enum Phase { CIRCLE, ATTACK, CHOMP, COOLDOWN }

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
    private long lastFrameNs;

    // ---- simulation state ----
    private float x, y;                 // mouth position
    private float vx, vy;               // velocity, px/s
    private float heading;              // degrees, smoothed
    private float orbitAngle;
    private int orbitDir = 1;
    private float radius;               // current orbit radius
    private Phase phase = Phase.CIRCLE;
    private float phaseTime;            // seconds spent in the current phase
    private float attackDelay;          // seconds until the next attack is allowed
    private float jaw;                  // 0 closed .. 1 wide
    private float simTime;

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
        lastFrameNs = 0L;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1000L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.addUpdateListener(a -> {
            long now = System.nanoTime();
            if (lastFrameNs == 0L) lastFrameNs = now;
            float dt = (now - lastFrameNs) / 1_000_000_000f;
            lastFrameNs = now;
            step(Math.min(dt, 0.05f));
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

    // ------------------------------------------------------------------ simulation

    private float holeCx() { return cutout.centerX(); }
    private float holeCy() { return cutout.centerY(); }
    private float holeR() { return Math.max(cutout.width(), cutout.height()) * 0.5f; }
    private float scale() { return Math.max(0.9f, stripHeight / 40f); }
    private float bodyLen() { return 26f * scale(); }

    private void step(float dt) {
        if (dt <= 0f) return;
        simTime += dt;
        phaseTime += dt;

        float bx = holeCx(), by = holeCy(), br = holeR();
        float len = bodyLen();
        float minR = br + len * 0.22f;
        float maxR = Math.max(minR + len * 0.3f, Math.min(stripHeight * 0.45f + br,
                Math.min(bx, getWidth() - bx) - len * 0.45f));

        if (x == 0f && y == 0f) {
            radius = (minR + maxR) * 0.5f;
            x = bx + radius;
            y = by;
            orbitAngle = 0f;
            attackDelay = 1.5f + random.nextFloat() * 2f;
            vx = 0f;
            vy = 0f;
        }

        float steerX = 0f, steerY = 0f;
        float drag = 1.2f;          // per second

        switch (phase) {
            case CIRCLE: {
                orbitAngle += dt * 0.55f * orbitDir;
                radius += (maxR - minR) * 0.12f * (float) Math.sin(simTime * 0.4f) * dt;
                radius = Math.max(minR, Math.min(maxR, radius));

                float tx = bx + (float) Math.cos(orbitAngle) * radius;
                float ty = by + (float) Math.sin(orbitAngle) * radius * 0.42f;

                float dx = tx - x, dy = ty - y;
                float dist = (float) Math.hypot(dx, dy) + 0.001f;
                float speed = len * 0.85f;
                steerX = dx / dist * speed - vx;
                steerY = dy / dist * speed - vy;
                steerX *= 2.4f;
                steerY *= 2.4f;

                attackDelay -= dt;
                float mouthToEdge = (float) Math.hypot(x - bx, y - by) - br;
                if (attackDelay <= 0f && mouthToEdge < len * 0.9f && random.nextFloat() < dt * 1.2f) {
                    phase = Phase.ATTACK;
                    phaseTime = 0f;
                }
                break;
            }
            case ATTACK: {
                // Straight at the hole, hard acceleration.
                float dx = bx - x, dy = by - y;
                float dist = (float) Math.hypot(dx, dy) + 0.001f;
                float speed = len * 2.6f;
                steerX = (dx / dist * speed - vx) * 6f;
                steerY = (dy / dist * speed - vy) * 6f;
                if (dist < br + len * 0.30f || phaseTime > 1.6f) {
                    phase = Phase.CHOMP;
                    phaseTime = 0f;
                    jaw = 1f;
                }
                break;
            }
            case CHOMP: {
                // Three violent snaps, then shove off the hole.
                float t = phaseTime / 0.55f;
                jaw = Math.abs((float) Math.sin(Math.min(1f, t) * Math.PI * 3f));
                if (t >= 1f) {
                    float dx = x - bx, dy = y - by;
                    float dist = (float) Math.hypot(dx, dy) + 0.001f;
                    vx = dx / dist * len * 2.0f + (random.nextFloat() - 0.5f) * len;
                    vy = dy / dist * len * 2.0f + (random.nextFloat() - 0.5f) * len * 0.6f;
                    phase = Phase.COOLDOWN;
                    phaseTime = 0f;
                    attackDelay = 2.5f + random.nextFloat() * 3.5f;
                    jaw = 0f;
                }
                break;
            }
            case COOLDOWN: {
                drag = 2.6f;
                jaw *= Math.max(0f, 1f - dt * 6f);
                if (phaseTime > 0.7f + random.nextFloat() * 0.9f) {
                    phase = Phase.CIRCLE;
                    phaseTime = 0f;
                    orbitDir = random.nextBoolean() ? 1 : -1;
                    orbitAngle = (float) Math.atan2((y - by) / 0.42f, x - bx);
                    radius = Math.max(minR, Math.min(maxR, (float) Math.hypot(x - bx, (y - by) / 0.42f)));
                }
                break;
            }
        }

        // integrate with drag and a little wander
        vx += steerX * dt;
        vy += steerY * dt;
        float damp = (float) Math.exp(-drag * dt);
        vx *= damp;
        vy *= damp;

        x += vx * dt;
        y += vy * dt;

        // soft bounds so it never leaves the strip
        float margin = len * 0.2f;
        if (x < margin) { x = margin; vx = Math.abs(vx) * 0.5f; }
        if (x > getWidth() - margin) { x = getWidth() - margin; vx = -Math.abs(vx) * 0.5f; }
        if (y < margin) { y = margin; vy = Math.abs(vy) * 0.5f; }
        if (y > stripHeight - margin) { y = stripHeight - margin; vy = -Math.abs(vy) * 0.5f; }

        // heading follows the velocity, smoothed so turns look like swimming, not snapping
        if (vx * vx + vy * vy > 4f) {
            float target = (float) Math.toDegrees(Math.atan2(vy, vx));
            float diff = ((target - heading + 540f) % 360f) - 180f;
            heading += diff * Math.min(1f, dt * 9f);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        if (w <= 0 || cutout.isEmpty()) return;

        float bx = holeCx(), by = holeCy(), br = holeR();
        canvas.drawRect(0, 0, w, stripHeight, water);

        if (!unlocked) {
            drawOrca(canvas, bx - br - bodyLen() * 0.6f, by, 0f, 0f, scale());
            return;
        }

        // rings around the hole, slowly breathing
        for (int i = 0; i < 3; i++) {
            float rp = (simTime * 0.35f + i / 3f) % 1f;
            ring.setAlpha((int) (55 * (1f - rp)));
            canvas.drawCircle(bx, by, br + rp * (bodyLen() * 1.2f), ring);
        }

        drawOrca(canvas, x, y, heading, jaw, scale());

        if (jaw > 0.4f) {
            ring.setAlpha((int) (150 * jaw));
            float dir = (float) Math.toRadians(heading);
            for (int i = 0; i < 3; i++) {
                canvas.drawCircle(x + (float) Math.cos(dir) * (i + 1) * 2.4f * scale(),
                        y + (float) Math.sin(dir) * (i + 1) * 2.4f * scale(),
                        (0.8f + i * 0.4f) * scale(), ring);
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
