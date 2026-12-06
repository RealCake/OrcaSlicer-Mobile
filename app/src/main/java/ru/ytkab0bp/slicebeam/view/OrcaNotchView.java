package ru.ytkab0bp.slicebeam.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import ru.ytkab0bp.slicebeam.R;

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
 * The animal is posed by a spine, not a rigid bitmap. {@link #SPINE} joints hang behind the mouth,
 * spaced by a fixed length; every joint is rotated off the heading by a travelling sine wave whose
 * phase advances with speed (so it beats faster the harder it swims) and whose amplitude tapers from
 * a stiff head to a loose tail, plus a bend term proportional to the heading's angular velocity so
 * the body leans into turns. The artwork is then drawn as short horizontal slices of the sprite,
 * each hinged on the spine and slightly overlapped, which bends the whole body along the wave.
 */
public class OrcaNotchView extends View {
    private enum Phase {TRAVEL, LOOP, ATTACK, CHOMP, COOLDOWN}

    private static WeakReference<OrcaNotchView> active;
    private static boolean unlocked = false;

    /** Spine joints, head (0) to tail ({@code SPINE - 1}). */
    private static final int SPINE = 9;
    /** Sprite slices cut along the body; each is one hinged segment. */
    private static final int BANDS = 8;
    /** Fraction of the sprite that is the head, drawn as two pivoting jaws. */
    private static final float HEAD_FRAC = 0.20f;
    /** Tail-beat angular frequency at rest, radians per second. */
    private static final float BASE_FREQ = 7f;
    /** Extra beat frequency per px/s of swim speed. */
    private static final float SPEED_FREQ = 0.035f;
    /** Phase lag between two neighbouring spine joints, radians. */
    private static final float WAVE_STEP = 0.72f;
    /** How strongly the heading's angular velocity curls the spine. */
    private static final float TURN_BEND = 0.05f;

    private final Rect cutout;
    private final int stripHeight;
    private final Random random = new Random();
    private final List<Orca> orcas = new ArrayList<>();

    private final Paint water = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Bitmap sprite;

    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();

    private final float[] spineX = new float[SPINE];
    private final float[] spineY = new float[SPINE];
    private final float[] spineA = new float[SPINE];   // absolute angle of each joint, radians

    private ValueAnimator animator;
    private long lastFrameNs;
    private float simTime;              // shared clock, used by the rings around the hole

    public OrcaNotchView(Context context, Rect cutout, int stripHeight) {
        super(context);
        this.cutout = new Rect(cutout);
        this.stripHeight = stripHeight;

        water.setColor(Color.argb(32, 128, 128, 128));
        ring.setColor(Color.argb(90, 200, 200, 200));
        ring.setStyle(Paint.Style.STROKE);

        sprite = BitmapFactory.decodeResource(getResources(), R.drawable.orca_topview);

        restorePod();
        unlocked = !orcas.isEmpty();

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Rebuilds the pod the user has already earned; positions are resolved on the first frame. */
    private void restorePod() {
        orcas.clear();
        int n = OrcaNotchState.count();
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
        unlocked = true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        active = new WeakReference<>(this);
        if (orcas.isEmpty() && OrcaNotchState.count() > 0) {
            // sliced while this view did not exist
            restorePod();
            unlocked = true;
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
        float maxTurn;              // deg/s; keeps a course change from turning into a pirouette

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
            cruiseMul = 1.7f + random.nextFloat() * 0.7f;
            arc = (random.nextFloat() - 0.5f) * 1.6f;
            maxTurn = 150f + random.nextFloat() * 70f;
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
                vx = (float) Math.cos(a) * len * 2.2f;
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
                vx = (float) Math.cos(Math.toRadians(heading)) * len * 2.0f;
                vy = (float) Math.sin(Math.toRadians(heading)) * len * 0.9f;
            }
            pickTravelTarget();
        }

        /**
         * Somewhere ahead of the nose, deliberately not on top of the hole. Targets are drawn from a
         * forward cone rather than from the whole strip, because asking for a point behind the animal
         * is what used to make it whip round.
         */
        private void pickTravelTarget() {
            float len = bodyLen();
            float bx = holeCx();
            float minX = roamMinX(), maxX = roamMaxX();
            float minY = roamMinY(), maxY = roamMaxY();
            float reach = Math.max(len * 6f, getWidth() * 0.45f);

            float tx = x, ty = y;
            for (int attempt = 0; attempt < 8; attempt++) {
                float a = (float) Math.toRadians(heading + (random.nextFloat() - 0.5f) * 150f);
                float d = len * 3f + random.nextFloat() * reach;
                tx = Math.max(minX, Math.min(maxX, x + (float) Math.cos(a) * d));
                ty = Math.max(minY, Math.min(maxY, y + (float) Math.sin(a) * d * 0.4f));
                // keep a clear berth around the notch, otherwise the pod parks on it
                if (Math.hypot(tx - bx, ty - holeCy()) > len * 2.5f) break;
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
            // keep turning the way it is already going, otherwise entering a loop looks like a snap
            float cross = (x - loopCx) * vy - (y - loopCy) * vx;
            loopDir = cross >= 0f ? 1 : -1;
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
                    float rush = len * 4f;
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
                        vx = dx / dist * len * 3.2f + (random.nextFloat() - 0.5f) * len;
                        vy = dy / dist * len * 3.2f + (random.nextFloat() - 0.5f) * len * 0.6f;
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

            // a fish cannot slide sideways: bleed off the component of velocity across the body, so
            // the path follows the (rate limited) heading instead of the other way round
            float hRad = (float) Math.toRadians(heading);
            float hx = (float) Math.cos(hRad), hy = (float) Math.sin(hRad);
            float fwd = vx * hx + vy * hy;
            float lat = -vx * hy + vy * hx;
            lat *= (float) Math.exp(-6f * dt);
            vx = hx * fwd - hy * lat;
            vy = hy * fwd + hx * lat;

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

            // heading follows the velocity, but with a rate limit and a soft gain: a course change
            // eases round instead of spinning on the spot
            float prevHeading = heading;
            if (vx * vx + vy * vy > 4f) {
                float target = (float) Math.toDegrees(Math.atan2(vy, vx));
                float diff = ((target - heading + 540f) % 360f) - 180f;
                float stepDeg = diff * Math.min(1f, dt * 5f);
                // a dive may bank harder than a cruise
                float capDeg = (phase == Phase.ATTACK ? maxTurn * 1.8f : maxTurn) * dt;
                if (stepDeg > capDeg) stepDeg = capDeg;
                else if (stepDeg < -capDeg) stepDeg = -capDeg;
                heading += stepDeg;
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
            paintSprite(canvas, jaw);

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
     * Walks the spine from the mouth backward. Joint {@code i} is placed along the direction of joint
     * {@code i - 1}, so each hinge inherits the rotation the wave gave to the one in front of it.
     */
    private void computeSpine(float headX, float headY, float headingDeg, float ampScale,
                             float phaseRad, float omegaRad) {
        float segLen = bodyLen() / (SPINE - 1);
        float hRad = (float) Math.toRadians(headingDeg);

        spineX[0] = headX;
        spineY[0] = headY;

        for (int i = 0; i < SPINE; i++) {
            float u = i / (float) (SPINE - 1);
            // stiff at the head, loose at the tail
            float amp = (0.05f + 0.37f * (float) Math.pow(u, 1.5)) * ampScale;
            // the travelling wave, plus the turn bend which grows toward the tail
            spineA[i] = hRad + amp * (float) Math.sin(phaseRad - i * WAVE_STEP) + omegaRad * TURN_BEND * u;
            if (i > 0) {
                spineX[i] = spineX[i - 1] - (float) Math.cos(spineA[i - 1]) * segLen;
                spineY[i] = spineY[i - 1] - (float) Math.sin(spineA[i - 1]) * segLen;
            }
        }
    }

    // position and angle of the spine at a normalised distance down the body
    private float spinePx, spinePy, spinePA;

    private void spineAt(float v) {
        float f = Math.max(0f, Math.min(1f, v)) * (SPINE - 1);
        int i = (int) f;
        if (i > SPINE - 2) i = SPINE - 2;
        float t = f - i;
        spinePx = spineX[i] + (spineX[i + 1] - spineX[i]) * t;
        spinePy = spineY[i] + (spineY[i + 1] - spineY[i]) * t;
        spinePA = spineA[i] + (spineA[i + 1] - spineA[i]) * t;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        if (w <= 0 || cutout.isEmpty()) return;

        float bx = holeCx(), by = holeCy(), br = holeR();
        canvas.drawRect(0, 0, w, stripHeight, water);

        if (orcas.isEmpty()) return;   // nothing earned yet: just the water wash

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

    /**
     * Draws the sprite as slices hinged on the spine. In the sprite the nose is at the top, so local
     * +Y is "backward"; the canvas is rotated by {@code angle + 90} to map that onto the spine.
     */
    private void paintSprite(Canvas canvas, float jaw) {
        if (sprite == null) return;
        int sw = sprite.getWidth();
        int sh = sprite.getHeight();
        float s = bodyLen() / sh;
        float wpx = sw * s;

        // ---- head: two jaws pivoting about the nose
        int headRows = Math.max(1, Math.round(HEAD_FRAC * sh));
        float headLen = HEAD_FRAC * bodyLen() * 1.06f;
        float open = jaw * 16f;              // zero at rest, so the two jaws tile seamlessly
        float baseDeg = (float) Math.toDegrees(spineA[0]) + 90f;
        int halfSw = sw / 2;
        for (int side = 0; side < 2; side++) {
            canvas.save();
            canvas.translate(spineX[0], spineY[0]);
            canvas.rotate(baseDeg + (side == 0 ? open : -open));
            if (side == 0) {
                srcRect.set(0, 0, halfSw, headRows);
                dstRect.set(-wpx * 0.5f, 0f, 0f, headLen);
            } else {
                srcRect.set(halfSw, 0, sw, headRows);
                dstRect.set(0f, 0f, wpx * 0.5f, headLen);
            }
            canvas.drawBitmap(sprite, srcRect, dstRect, spritePaint);
            canvas.restore();
        }

        // ---- body: overlapping slices from just behind the head to the flukes
        float bodyFrac = 1f - HEAD_FRAC;
        float sliceLen = bodyFrac * bodyLen() / BANDS;
        for (int k = 0; k < BANDS; k++) {
            float v0 = HEAD_FRAC + bodyFrac * (k + 0.5f) / BANDS;   // centre of this slice
            int y0 = Math.round((HEAD_FRAC + bodyFrac * k / BANDS) * sh);
            int y1 = Math.round((HEAD_FRAC + bodyFrac * (k + 1) / BANDS) * sh);
            if (y1 <= y0) continue;

            spineAt(v0);
            canvas.save();
            canvas.translate(spinePx, spinePy);
            canvas.rotate((float) Math.toDegrees(spinePA) + 90f);
            // overlap a little so the outside of a bend does not tear open
            float halfH = sliceLen * 0.5f * 1.16f;
            srcRect.set(0, y0, sw, y1);
            dstRect.set(-wpx * 0.5f, -halfH, wpx * 0.5f, halfH);
            canvas.drawBitmap(sprite, srcRect, dstRect, spritePaint);
            canvas.restore();
        }
    }
}
