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
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A pod of top-down orcas that patrols the status-bar strip and hunts its pinhole camera cutout.
 * Every successful slice adds one more animal ({@link OrcaNotchState#markSliced()}).
 * <p>
 * Each orca runs a small steering simulation. It mostly <em>roams</em>: it picks a target somewhere
 * across the whole strip (never right on top of the hole, so the pod does not pile up there), dashes
 * at it with a personal cruise speed and a slight arc, and sometimes breaks into wide flat loops
 * instead of a straight run. When it happens to pass close to the notch it may commit to an attack,
 * accelerate straight in, chomp, recoil off the impulse and then bolt back out to roam.
 * <p>
 * The body itself is a spine, not a rigid sprite. {@link #SPINE} nodes hang behind the mouth, spaced
 * by a fixed length; every node is rotated off the heading by a travelling sine wave whose phase
 * advances with speed (so it beats faster the harder it swims) and whose amplitude tapers from a
 * stiff head to a loose tail, plus a bend term proportional to the heading's angular velocity so the
 * body leans into turns. The skin is a smoothed polygon sampled from a width profile along that
 * spine, which makes the whole animal flex and recoil instead of gliding like a sticker.
 */
public class OrcaNotchView extends View {
    private enum Phase {TRAVEL, LOOP, ATTACK, CHOMP, COOLDOWN}

    private static WeakReference<OrcaNotchView> active;
    private static boolean unlocked = false;

    /** Spine nodes, head (0) to tail ({@code SPINE - 1}). */
    private static final int SPINE = 9;
    /** Tail-beat angular frequency at rest, radians per second. */
    private static final float BASE_FREQ = 7f;
    /** Extra beat frequency per px/s of swim speed. */
    private static final float SPEED_FREQ = 0.035f;
    /** Phase lag between two neighbouring spine nodes, radians. */
    private static final float WAVE_STEP = 0.72f;
    /** How strongly the heading's angular velocity curls the spine. */
    private static final float TURN_BEND = 0.05f;
    /** Half width of the body, in sprite units, sampled at each spine node. */
    private static final float[] HALF_WIDTH = {0f, 4.55f, 5.15f, 4.95f, 4.35f, 3.55f, 2.55f, 1.6f, 0.9f};

    private final Rect cutout;
    private final int stripHeight;
    private final Random random = new Random();
    private final List<Orca> orcas = new ArrayList<>();

    private final Paint water = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint black = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouth = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ridge = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path bodyPath = new Path();
    private final Path bandPath = new Path();
    private final Path ridgePath = new Path();
    private final Path pecPath = new Path();
    private final Path flukePath = new Path();
    private final Path jawUpPath = new Path();
    private final Path jawDownPath = new Path();

    private final float[] spineX = new float[SPINE];
    private final float[] spineY = new float[SPINE];
    private final float[] spineA = new float[SPINE];   // absolute angle of each node, radians
    private final float[] halfW = new float[SPINE];    // half width in px, already scaled
    private final float[] skinLx = new float[SPINE];
    private final float[] skinLy = new float[SPINE];
    private final float[] skinRx = new float[SPINE];
    private final float[] skinRy = new float[SPINE];
    private final float[] scratchAx = new float[SPINE];
    private final float[] scratchAy = new float[SPINE];
    private final float[] scratchBx = new float[SPINE];
    private final float[] scratchBy = new float[SPINE];

    private ValueAnimator animator;
    private long lastFrameNs;
    private float simTime;              // shared clock, used by the rings around the hole

    public OrcaNotchView(Context context, Rect cutout, int stripHeight) {
        super(context);
        this.cutout = new Rect(cutout);
        this.stripHeight = stripHeight;

        water.setColor(Color.argb(32, 128, 128, 128));
        black.setColor(Color.BLACK);
        white.setColor(Color.WHITE);
        outline.setColor(Color.WHITE);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(0.4f);
        mouth.setColor(Color.argb(255, 25, 25, 25));
        ring.setColor(Color.argb(90, 200, 200, 200));
        ring.setStyle(Paint.Style.STROKE);
        ridge.setColor(Color.argb(110, 255, 255, 255));
        ridge.setStyle(Paint.Style.STROKE);
        ridge.setStrokeWidth(0.45f);

        unlocked = OrcaNotchState.isSliced();
        restorePod();

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Rebuilds the pod the user has already earned; positions are resolved on the first frame. */
    private void restorePod() {
        orcas.clear();
        if (!unlocked) return;
        int n = Math.max(1, OrcaNotchState.count());
        for (int i = 0; i < n; i++) {
            orcas.add(new Orca(false));
        }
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
            v.addOrca();
            v.start();
            v.invalidate();
        }
    }

    /** One more orca, swimming out from the hole. Does nothing once the pod is full. */
    private void addOrca() {
        if (orcas.size() >= OrcaNotchState.MAX_ORCAS) return;
        orcas.add(new Orca(true));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        active = new WeakReference<>(this);
        if (!unlocked && OrcaNotchState.isSliced()) {
            // sliced while this view did not exist
            unlocked = true;
            restorePod();
        }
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

    // ------------------------------------------------------------------ geometry helpers

    private float holeCx() {
        return cutout.centerX();
    }

    private float holeCy() {
        return cutout.centerY();
    }

    private float holeR() {
        return Math.max(cutout.width(), cutout.height()) * 0.5f;
    }

    private float scale() {
        return Math.max(0.9f, stripHeight / 40f);
    }

    private float bodyLen() {
        return 26f * scale();
    }

    /** Left/right limit for a mouth: the body may hang off the edge a little, not completely. */
    private float roamMinX() {
        return bodyLen() * 0.35f;
    }

    private float roamMaxX() {
        return Math.max(roamMinX() + 1f, getWidth() - bodyLen() * 0.35f);
    }

    /** The strip is short, so the vertical band a body can occupy is narrow. */
    private float roamMinY() {
        return Math.min(stripHeight * 0.5f, bodyLen() * 0.3f);
    }

    private float roamMaxY() {
        return Math.max(roamMinY() + 1f, stripHeight - bodyLen() * 0.3f);
    }

    private void step(float dt) {
        if (dt <= 0f) return;
        simTime += dt;
        for (int i = 0; i < orcas.size(); i++) {
            orcas.get(i).step(dt);
        }
    }

    // ------------------------------------------------------------------ one animal

    /** A single orca: steering state, swim phase, jaws — and the code to move and draw it. */
    private final class Orca {
        float x, y;                 // mouth position
        float vx, vy;               // velocity, px/s
        float speed;                // |v|, px/s
        float heading;              // degrees, smoothed
        float omega;                // smoothed heading angular velocity, rad/s
        float swimPhase;            // radians, drives the travelling wave
        Phase phase = Phase.TRAVEL;
        float age;
        float phaseTime;            // seconds spent in the current phase
        float attackDelay;          // seconds until the next attack is allowed
        float jaw;                  // 0 closed .. 1 wide

        // roaming
        float targetX, targetY;
        float roamTimer;            // give up on an unreachable target after a while
        float cruiseMul;            // personal speed
        float arc;                  // -1..1, how much the path curves

        // wide flat loop
        float loopCx, loopCy, loopRx, loopRy;
        float loopAngle, loopStart;
        int loopDir = 1;
        float loopTurns;

        final boolean bornAtHole;
        boolean placed;

        Orca(boolean bornAtHole) {
            this.bornAtHole = bornAtHole;
            // stagger the beat so the pod does not pulse in unison
            swimPhase = random.nextFloat() * (float) (Math.PI * 2);
            cruiseMul = 3.0f + random.nextFloat() * 1.2f;
            arc = (random.nextFloat() - 0.5f) * 1.6f;
            attackDelay = 1.5f + random.nextFloat() * 2.5f;
        }

        /** Resolves world positions once the view actually has a width. */
        private void ensurePlaced() {
            if (placed) return;
            int w = getWidth();
            if (w <= 0) return;
            placed = true;

            float len = bodyLen();
            float bx = holeCx(), by = holeCy(), br = holeR();

            if (bornAtHole) {
                // just released from the hole: start right next to it and shoot away
                float a = random.nextFloat() * (float) (Math.PI * 2);
                x = bx + (float) Math.cos(a) * (br + len * 0.45f);
                y = by + (float) Math.sin(a) * (br + len * 0.45f);
                vx = (float) Math.cos(a) * len * 3.5f;
                vy = (float) Math.sin(a) * len * 0.9f;
                heading = (float) Math.toDegrees(a);
                attackDelay = 3f + random.nextFloat() * 3f;
            } else {
                // spread the pod across the strip, away from the notch
                x = roamMinX() + random.nextFloat() * (roamMaxX() - roamMinX());
                if (Math.abs(x - bx) < len * 2.5f) {
                    x = bx + (x < bx ? -1f : 1f) * len * 2.5f;
                    x = Math.max(roamMinX(), Math.min(roamMaxX(), x));
                }
                y = roamMinY() + random.nextFloat() * (roamMaxY() - roamMinY());
                heading = random.nextFloat() * 360f;
                vx = (float) Math.cos(Math.toRadians(heading)) * len * 3.0f;
                vy = (float) Math.sin(Math.toRadians(heading)) * len * 1.2f;
            }
            pickTravelTarget();
        }

        /** Somewhere across the strip, deliberately not on top of the hole. */
        private void pickTravelTarget() {
            float len = bodyLen();
            float bx = holeCx();
            float minX = roamMinX(), maxX = roamMaxX();
            float minY = roamMinY(), maxY = roamMaxY();

            float tx = minX + random.nextFloat() * (maxX - minX);
            float ty = minY + random.nextFloat() * (maxY - minY);

            // keep a clear berth around the notch, otherwise the pod parks on it
            if (Math.abs(tx - bx) < len * 3f) {
                float side = tx < bx ? -1f : 1f;
                tx = bx + side * (len * 3f + random.nextFloat() * len * 2f);
                tx = Math.max(minX, Math.min(maxX, tx));
                if (Math.abs(tx - bx) < len * 1.6f) {
                    // no room on that side, flip to the other one
                    tx = bx - side * (len * 3f + random.nextFloat() * len * 2f);
                    tx = Math.max(minX, Math.min(maxX, tx));
                }
            }
            targetX = tx;
            targetY = ty;
            roamTimer = 5f + random.nextFloat() * 4f;
        }

        /** A wide, very flat ellipse: the strip has no vertical room for a round circle. */
        private void pickLoop() {
            float len = bodyLen();
            float margin = len * 0.5f;
            float maxRx = Math.max(len, getWidth() * 0.5f - margin);
            // roughly one to three body lengths across, much bigger than a tight orbit
            loopRx = Math.min(maxRx, getWidth() * (0.08f + random.nextFloat() * 0.10f));
            loopRy = Math.max(2f, Math.min(loopRx * 0.45f,
                    (roamMaxY() - roamMinY()) * 0.5f));
            loopCx = margin + loopRx + random.nextFloat() * Math.max(1f, getWidth() - 2f * (margin + loopRx));
            loopCy = (roamMinY() + roamMaxY()) * 0.5f;
            loopCy = Math.max(roamMinY() + loopRy, Math.min(roamMaxY() - loopRy, loopCy));
            loopAngle = (float) Math.atan2((y - loopCy) / Math.max(1f, loopRy), x - loopCx);
            loopStart = loopAngle;
            loopDir = random.nextBoolean() ? 1 : -1;
            loopTurns = 1f + random.nextFloat() * 1.5f;
            phase = Phase.LOOP;
            phaseTime = 0f;
        }

        /** If the animal happens to be near the notch, it may dive in. */
        private void maybeAttack(float dt) {
            if (attackDelay > 0f) return;
            float d = (float) Math.hypot(x - holeCx(), y - holeCy());
            if (d > bodyLen() * 2.8f) return;
            if (random.nextFloat() < dt * 1.5f) {
                phase = Phase.ATTACK;
                phaseTime = 0f;
            }
        }

        private void step(float dt) {
            ensurePlaced();
            if (!placed) return;

            age += dt;
            phaseTime += dt;

            float bx = holeCx(), by = holeCy(), br = holeR();
            float len = bodyLen();
            float cruise = len * cruiseMul;

            float steerX = 0f, steerY = 0f;
            float drag = 1.1f;          // per second

            switch (phase) {
                case TRAVEL: {
                    float dx = targetX - x, dy = targetY - y;
                    float dist = (float) Math.hypot(dx, dy) + 0.001f;
                    steerX = dx / dist * cruise - vx;
                    steerY = dy / dist * cruise - vy;
                    steerX *= 5f;
                    steerY *= 5f;

                    // a constant sideways force gives sweeping arcs instead of laser lines
                    steerX += -dy / dist * arc * cruise * 0.7f;
                    steerY += dx / dist * arc * cruise * 0.7f;

                    roamTimer -= dt;
                    if (dist < len * 0.6f || roamTimer <= 0f) {
                        if (random.nextFloat() < 0.45f) {
                            pickLoop();
                        } else {
                            pickTravelTarget();
                        }
                    }
                    maybeAttack(dt);
                    break;
                }
                case LOOP: {
                    float spin = cruise / Math.max(len, loopRx) * 1.2f;
                    loopAngle += dt * spin * loopDir;

                    float tx = loopCx + (float) Math.cos(loopAngle) * loopRx;
                    float ty = loopCy + (float) Math.sin(loopAngle) * loopRy;
                    float dx = tx - x, dy = ty - y;
                    float dist = (float) Math.hypot(dx, dy) + 0.001f;
                    steerX = (dx / dist * cruise - vx) * 5f;
                    steerY = (dy / dist * cruise - vy) * 5f;

                    float swept = Math.abs(loopAngle - loopStart);
                    if (swept > (float) (Math.PI * 2) * loopTurns || phaseTime > 8f) {
                        phase = Phase.TRAVEL;
                        phaseTime = 0f;
                        pickTravelTarget();
                    }
                    maybeAttack(dt);
                    break;
                }
                case ATTACK: {
                    // Straight at the hole, hard acceleration.
                    float dx = bx - x, dy = by - y;
                    float dist = (float) Math.hypot(dx, dy) + 0.001f;
                    float rush = len * 6f;
                    steerX = (dx / dist * rush - vx) * 6f;
                    steerY = (dy / dist * rush - vy) * 6f;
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
                        vx = dx / dist * len * 4.5f + (random.nextFloat() - 0.5f) * len;
                        vy = dy / dist * len * 4.5f + (random.nextFloat() - 0.5f) * len * 0.6f;
                        phase = Phase.COOLDOWN;
                        phaseTime = 0f;
                        attackDelay = 3f + random.nextFloat() * 4f;
                        jaw = 0f;
                    }
                    break;
                }
                case COOLDOWN: {
                    // brief: it has somewhere else to be
                    drag = 2.2f;
                    jaw *= Math.max(0f, 1f - dt * 6f);
                    if (phaseTime > 0.45f + random.nextFloat() * 0.5f) {
                        phase = Phase.TRAVEL;
                        phaseTime = 0f;
                        pickTravelTarget();
                    }
                    break;
                }
            }

            // integrate with drag
            vx += steerX * dt;
            vy += steerY * dt;
            float damp = (float) Math.exp(-drag * dt);
            vx *= damp;
            vy *= damp;

            x += vx * dt;
            y += vy * dt;

            // soft bounds so it never leaves the strip
            float margin = len * 0.2f;
            if (x < margin) {
                x = margin;
                vx = Math.abs(vx) * 0.5f;
            }
            if (x > getWidth() - margin) {
                x = getWidth() - margin;
                vx = -Math.abs(vx) * 0.5f;
            }
            if (y < margin) {
                y = margin;
                vy = Math.abs(vy) * 0.5f;
            }
            if (y > stripHeight - margin) {
                y = stripHeight - margin;
                vy = -Math.abs(vy) * 0.5f;
            }

            // heading follows the velocity, smoothed so turns look like swimming, not snapping
            float prevHeading = heading;
            if (vx * vx + vy * vy > 4f) {
                float target = (float) Math.toDegrees(Math.atan2(vy, vx));
                float diff = ((target - heading + 540f) % 360f) - 180f;
                heading += diff * Math.min(1f, dt * 9f);
            }

            // angular velocity of the heading, low-passed; the spine bends with it
            float turned = ((heading - prevHeading + 540f) % 360f) - 180f;
            float instantOmega = (float) Math.toRadians(turned) / dt;
            omega += (instantOmega - omega) * Math.min(1f, dt * 10f);

            // tail beat: always ticking over, faster the harder it swims
            speed = (float) Math.hypot(vx, vy);
            swimPhase += (BASE_FREQ + speed * SPEED_FREQ) * dt;
            if (swimPhase > 1e5f) swimPhase %= (float) (Math.PI * 2);
        }

        /** Overall wave amplitude; a resting fish barely wags, a sprinting one beats hard. */
        private float amplitudeScale() {
            float t = Math.min(1f, speed / Math.max(1f, bodyLen()));
            return 0.45f + 0.55f * t;
        }

        void draw(Canvas canvas) {
            if (!placed) return;
            computeSpine(x, y, heading, amplitudeScale() + jaw * 0.45f, swimPhase, omega);
            paintBody(canvas, jaw, swimPhase);

            if (jaw > 0.4f) {
                ring.setAlpha((int) (150 * jaw));
                float dir = (float) Math.toRadians(heading);
                float s = scale();
                for (int i = 0; i < 3; i++) {
                    canvas.drawCircle(x + (float) Math.cos(dir) * (i + 1) * 2.4f * s,
                            y + (float) Math.sin(dir) * (i + 1) * 2.4f * s,
                            (0.8f + i * 0.4f) * s, ring);
                }
            }
        }
    }

    // ------------------------------------------------------------------ spine

    /**
     * Walks the spine from the mouth backward. Node {@code i} is placed along the direction of node
     * {@code i - 1}, so each hinge inherits the rotation the wave gave to the one in front of it.
     */
    private void computeSpine(float headX, float headY, float headingDeg, float ampScale,
                             float phaseRad, float omegaRad) {
        float segLen = bodyLen() / (SPINE - 1);
        float hRad = (float) Math.toRadians(headingDeg);
        float s = scale();

        spineX[0] = headX;
        spineY[0] = headY;

        for (int i = 0; i < SPINE; i++) {
            float u = i / (float) (SPINE - 1);
            // stiff at the head, loose at the tail
            float amp = (0.05f + 0.37f * (float) Math.pow(u, 1.5)) * ampScale;
            // the travelling wave, plus the turn bend which grows toward the tail
            spineA[i] = hRad + amp * (float) Math.sin(phaseRad - i * WAVE_STEP) + omegaRad * TURN_BEND * u;
            halfW[i] = HALF_WIDTH[i] * s;
            if (i > 0) {
                spineX[i] = spineX[i - 1] - (float) Math.cos(spineA[i - 1]) * segLen;
                spineY[i] = spineY[i - 1] - (float) Math.sin(spineA[i - 1]) * segLen;
            }
        }
    }

    /** Appends a smooth chain (quadratics through the midpoints) from {@code from} to {@code to}. */
    private static void appendQuadChain(Path p, float[] xs, float[] ys, int from, int to) {
        if (from == to) {
            p.lineTo(xs[to], ys[to]);
            return;
        }
        int step = to > from ? 1 : -1;
        int i = from;
        while (i != to) {
            int next = i + step;
            p.quadTo(xs[i], ys[i], (xs[i] + xs[next]) * 0.5f, (ys[i] + ys[next]) * 0.5f);
            i = next;
        }
        p.lineTo(xs[to], ys[to]);
    }

    /** Closed polygon between two offset factors on one side of the spine, used for the flank. */
    private void buildBand(Path p, float side, float innerF, float outerF, int from, int to) {
        int n = to - from + 1;
        if (n < 2) {
            p.reset();
            return;
        }
        for (int k = 0; k < n; k++) {
            int i = from + k;
            float px = -(float) Math.sin(spineA[i]) * side;
            float py = (float) Math.cos(spineA[i]) * side;
            float w = halfW[i];
            scratchAx[k] = spineX[i] + px * w * outerF;
            scratchAy[k] = spineY[i] + py * w * outerF;
            scratchBx[k] = spineX[i] + px * w * innerF;
            scratchBy[k] = spineY[i] + py * w * innerF;
        }
        p.reset();
        p.moveTo(scratchAx[0], scratchAy[0]);
        appendQuadChain(p, scratchAx, scratchAy, 1, n - 1);
        p.lineTo(scratchBx[n - 1], scratchBy[n - 1]);
        appendQuadChain(p, scratchBx, scratchBy, n - 2, 0);
        p.close();
    }

    /**
     * Pushes a canvas frame onto node {@code i}, offset to one side of the spine and oriented along
     * that node, in sprite units. Callers must {@code restore()}. Mirrored frames flip local Y so the
     * same artwork can be reused for the other flank.
     */
    private void nodeFrame(Canvas canvas, int i, float side, float offsetF, float extraDeg, boolean mirror) {
        float px = -(float) Math.sin(spineA[i]) * side;
        float py = (float) Math.cos(spineA[i]) * side;
        float ox = spineX[i] + px * halfW[i] * offsetF;
        float oy = spineY[i] + py * halfW[i] * offsetF;
        float s = scale();
        canvas.save();
        canvas.translate(ox, oy);
        canvas.rotate((float) Math.toDegrees(spineA[i]) + extraDeg);
        canvas.scale(s, mirror ? -s : s);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        if (w <= 0 || cutout.isEmpty()) return;

        float bx = holeCx(), by = holeCy(), br = holeR();
        canvas.drawRect(0, 0, w, stripHeight, water);

        if (!unlocked) {
            // parked just left of the hole, straight and still
            computeSpine(bx - br - bodyLen() * 0.6f, by, 0f, 0f, 0f, 0f);
            paintBody(canvas, 0f, 0f);
            return;
        }

        // rings around the hole, slowly breathing
        for (int i = 0; i < 3; i++) {
            float rp = (simTime * 0.35f + i / 3f) % 1f;
            ring.setAlpha((int) (55 * (1f - rp)));
            canvas.drawCircle(bx, by, br + rp * (bodyLen() * 1.2f), ring);
        }

        for (int i = 0; i < orcas.size(); i++) {
            orcas.get(i).draw(canvas);
        }
    }

    /** Draws the skin and all the details of the animal described by the current spine state. */
    private void paintBody(Canvas canvas, float jaw, float phaseRad) {
        // ---- skin polygon: nose tip -> left flank -> tail -> right flank -> nose
        for (int i = 0; i < SPINE; i++) {
            float px = -(float) Math.sin(spineA[i]);
            float py = (float) Math.cos(spineA[i]);
            float w = halfW[i];
            skinLx[i] = spineX[i] + px * w;
            skinLy[i] = spineY[i] + py * w;
            skinRx[i] = spineX[i] - px * w;
            skinRy[i] = spineY[i] - py * w;
        }
        bodyPath.reset();
        bodyPath.moveTo(spineX[0], spineY[0]);
        appendQuadChain(bodyPath, skinLx, skinLy, 1, SPINE - 1);
        bodyPath.lineTo(skinRx[SPINE - 1], skinRy[SPINE - 1]);
        appendQuadChain(bodyPath, skinRx, skinRy, SPINE - 2, 1);
        bodyPath.close();

        // ---- tail flukes, hinged on the last node so they trail the wave
        nodeFrame(canvas, SPINE - 1, 1f, 0f, 0f, false);
        flukePath.reset();
        flukePath.moveTo(0f, 0f);
        flukePath.lineTo(-4.9f, -3.4f);
        flukePath.quadTo(-2.6f, 0f, -4.9f, 3.4f);
        flukePath.close();
        canvas.drawPath(flukePath, black);
        canvas.drawPath(flukePath, outline);
        canvas.restore();

        canvas.drawPath(bodyPath, black);
        canvas.drawPath(bodyPath, outline);

        // ---- white flanks, following the curve instead of a straight streak
        for (int sidePass = 0; sidePass < 2; sidePass++) {
            buildBand(bandPath, sidePass == 0 ? 1f : -1f, 0.44f, 0.97f, 1, 6);
            canvas.drawPath(bandPath, white);
        }

        // ---- dorsal ridge along the spine
        ridgePath.reset();
        ridgePath.moveTo(spineX[3], spineY[3]);
        appendQuadChain(ridgePath, spineX, spineY, 4, 6);
        canvas.drawPath(ridgePath, ridge);

        // ---- pectoral fins, fluttering a little with the beat
        float flap = 9f * (float) Math.sin(phaseRad * 0.9f);
        for (int sidePass = 0; sidePass < 2; sidePass++) {
            nodeFrame(canvas, 2, sidePass == 0 ? 1f : -1f, 0.6f, flap, sidePass == 1);
            pecPath.reset();
            pecPath.moveTo(0f, 0f);
            pecPath.cubicTo(-3.0f, -3.4f, -6.0f, -4.2f, -7.2f, -3.2f);
            pecPath.cubicTo(-5.5f, -1.6f, -3.0f, 0.4f, -1.4f, 1.6f);
            pecPath.close();
            canvas.drawPath(pecPath, black);
            canvas.drawPath(pecPath, outline);
            canvas.restore();
        }

        // ---- eye patches and eyes
        for (int sidePass = 0; sidePass < 2; sidePass++) {
            nodeFrame(canvas, 1, sidePass == 0 ? 1f : -1f, 0f, 0f, sidePass == 1);
            canvas.drawOval(-2.35f, -4.4f, 1.45f, -2.2f, white);
            canvas.drawCircle(-2.05f, -3.2f, 0.45f, black);
            canvas.restore();
        }

        // ---- jaws, pivoting on the mouth node
        float open = 3f + jaw * 17f;
        nodeFrame(canvas, 0, 1f, 0f, 0f, false);
        jawUpPath.reset();
        jawUpPath.moveTo(0f, 0f);
        jawUpPath.cubicTo(-1.6f, -2.6f, -2.4f, -3.6f, -3.4f, -3.9f);
        jawUpPath.lineTo(-2.2f, -0.4f);
        jawUpPath.close();
        jawDownPath.reset();
        jawDownPath.moveTo(0f, 0f);
        jawDownPath.cubicTo(-1.6f, 2.6f, -2.4f, 3.6f, -3.4f, 3.9f);
        jawDownPath.lineTo(-2.2f, 0.4f);
        jawDownPath.close();
        canvas.save();
        canvas.rotate(-open);
        canvas.drawPath(jawUpPath, mouth);
        canvas.restore();
        canvas.save();
        canvas.rotate(open);
        canvas.drawPath(jawDownPath, mouth);
        canvas.restore();
        canvas.restore();
    }
}
