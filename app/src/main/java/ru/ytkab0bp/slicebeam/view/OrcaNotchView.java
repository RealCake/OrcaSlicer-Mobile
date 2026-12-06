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
 * The pod moves as a flock. Each animal accumulates steering <em>accelerations</em> every frame —
 * separation from its neighbours, alignment with their headings, cohesion toward their centre, a
 * weak pull toward its own waypoint — then integrates them with drag. Nothing is clamped and nothing
 * is fenced: there are no walls at the edges of the strip, so an animal may swim clean out of it and
 * is simply cropped by the view.
 * <p>
 * An animal that passes close to the notch after its cooldown may commit to a dive. It only "eats"
 * if the jaws actually reach the hole ({@code bitten}); otherwise it breaks off and goes back to
 * cruising, so it never poses as if it had bitten when it has not.
 * <p>
 * The animal is posed by a spine. {@link #SPINE} joints hang behind the mouth, spaced by a fixed
 * length; every joint is rotated off the heading by a travelling sine wave whose phase advances with
 * speed and whose amplitude tapers from a stiff head to a loose tail, plus a bend proportional to the
 * heading's angular velocity so the body leans into turns. The artwork is drawn as short horizontal
 * slices of the sprite, each hinged on the spine and slightly overlapped.
 */
public class OrcaNotchView extends View {
    private enum Phase {CRUISE, CIRCLE, ATTACK, CHOMP, COOLDOWN}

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

    // ---- flocking, in multiples of one body length ----
    /** Neighbours closer than this push each other apart. */
    private static final float SEP_RADIUS = 1.6f;
    /** Neighbours inside this radius share a heading. */
    private static final float ALIGN_RADIUS = 3.0f;
    /** Neighbours inside this radius pull toward their centre. */
    private static final float COH_RADIUS = 3.6f;
    /** Weight of the pull toward the animal's own waypoint. */
    private static final float GOAL_GAIN = 3.5f;
    /** How hard it copies its neighbours' headings. */
    private static final float ALIGN_GAIN = 2.0f;
    /** How hard it is pulled toward the flock centre. */
    private static final float COH_GAIN = 0.45f;
    /** How hard neighbours push each other apart. */
    private static final float SEP_GAIN = 3.0f;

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
    private final float[] spineA = new float[SPINE];

    private ValueAnimator animator;
    private long lastFrameNs;
    private float simTime;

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
        OrcaNotchView v = active == null ? null : active.get();
        unlocked = true;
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

    private float roamMinX() {
        return bodyLen() * 0.35f;
    }

    private float roamMaxX() {
        return Math.max(roamMinX() + 1f, getWidth() - bodyLen() * 0.35f);
    }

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

    private final class Orca {
        float x, y;                 // mouth position
        float vx, vy;               // velocity, px/s
        float speed;                // |v|, px/s
        float heading;              // degrees, smoothed
        float omega;                // smoothed heading angular velocity, rad/s
        float swimPhase;            // radians, drives the travelling wave
        Phase phase = Phase.CRUISE;
        float phaseTime;
        float attackDelay;          // seconds until the next hunt is allowed
        boolean bitten;             // true only once the jaws actually reached the hole
        float jaw;

        // where this animal currently wants to go; the steering goal for this frame
        float targetX, targetY;
        float roamTimer;
        float cruiseMul;            // personal speed
        float maxTurn;              // deg/s

        // wide flat circle
        float loopCx, loopCy, loopRx, loopRy;
        float loopAngle, loopStart;
        int loopDir = 1;
        float loopTurns;

        final boolean bornAtHole;
        boolean placed;

        Orca(boolean bornAtHole) {
            this.bornAtHole = bornAtHole;
            swimPhase = random.nextFloat() * (float) (Math.PI * 2);
            cruiseMul = 1.7f + random.nextFloat() * 0.7f;
            maxTurn = 150f + random.nextFloat() * 70f;
            attackDelay = 4f + random.nextFloat() * 4f;
        }

        private void ensurePlaced() {
            if (placed) return;
            if (getWidth() <= 0) return;
            placed = true;

            float len = bodyLen();
            float bx = holeCx(), by = holeCy(), br = holeR();

            if (bornAtHole) {
                float a = random.nextFloat() * (float) (Math.PI * 2);
                x = bx + (float) Math.cos(a) * (br + len * 0.45f);
                y = by + (float) Math.sin(a) * (br + len * 0.45f);
                vx = (float) Math.cos(a) * len * 2.2f;
                vy = (float) Math.sin(a) * len * 0.9f;
                heading = (float) Math.toDegrees(a);
                attackDelay = 5f + random.nextFloat() * 5f;
            } else {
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
         * Somewhere ahead of the nose, deliberately not on top of the hole: a waypoint behind the
         * animal is what used to make it whip round.
         */
        private void pickTravelTarget() {
            float len = bodyLen();
            float bx = holeCx();
            float minX = roamMinX(), maxX = roamMaxX();
            // targets may sit outside the strip: the animal dives out of the frame and comes back
            float minY = roamMinY() - len * 0.3f, maxY = roamMaxY() + len * 0.9f;
            float reach = Math.max(len * 6f, getWidth() * 0.45f);

            float tx = x, ty = y;
            for (int attempt = 0; attempt < 8; attempt++) {
                float a = (float) Math.toRadians(heading + (random.nextFloat() - 0.5f) * 150f);
                float d = len * 3f + random.nextFloat() * reach;
                tx = Math.max(minX, Math.min(maxX, x + (float) Math.cos(a) * d));
                ty = Math.max(minY, Math.min(maxY, y + (float) Math.sin(a) * d * 0.4f));
                if (Math.hypot(tx - bx, ty - holeCy()) > len * 2.5f) break;
            }
            targetX = tx;
            targetY = ty;
            roamTimer = 5f + random.nextFloat() * 4f;
        }

        /** A wide, very flat circle: the strip has no vertical room for a round one. */
        private void beginCircle() {
            float len = bodyLen();
            float margin = len * 0.5f;
            float maxRx = Math.max(len, getWidth() * 0.5f - margin);
            loopRx = Math.min(maxRx, getWidth() * (0.08f + random.nextFloat() * 0.10f));
            loopRy = Math.max(2f, Math.min(loopRx * 0.45f, (roamMaxY() - roamMinY()) * 0.5f));
            loopCx = margin + loopRx + random.nextFloat() * Math.max(1f, getWidth() - 2f * (margin + loopRx));
            loopCy = (roamMinY() + roamMaxY()) * 0.5f;
            loopCy = Math.max(roamMinY() + loopRy, Math.min(roamMaxY() - loopRy, loopCy));
            loopAngle = (float) Math.atan2((y - loopCy) / Math.max(1f, loopRy), x - loopCx);
            loopStart = loopAngle;
            // keep turning the way it is already going
            loopDir = ((x - loopCx) * vy - (y - loopCy) * vx) >= 0f ? 1 : -1;
            loopTurns = 1f + random.nextFloat() * 1.5f;
            phase = Phase.CIRCLE;
            phaseTime = 0f;
        }

        /** Decide what to do this frame, and where the goal point is. */
        private void updatePhase(float dt, float bx, float by, float br, float len) {
            float distHole = (float) Math.hypot(x - bx, y - by);

            switch (phase) {
                case CRUISE: {
                    roamTimer -= dt;
                    if (Math.hypot(targetX - x, targetY - y) < len * 0.6f || roamTimer <= 0f) {
                        if (random.nextFloat() < 0.35f) beginCircle();
                        else pickTravelTarget();
                    }
                    hunt(distHole, len);
                    break;
                }
                case CIRCLE: {
                    float spin = (len * cruiseMul) / Math.max(len, loopRx) * 1.2f;
                    loopAngle += dt * spin * loopDir;
                    targetX = loopCx + (float) Math.cos(loopAngle) * loopRx;
                    targetY = loopCy + (float) Math.sin(loopAngle) * loopRy;
                    if (Math.abs(loopAngle - loopStart) > (float) (Math.PI * 2) * loopTurns
                            || phaseTime > 8f) {
                        phase = Phase.CRUISE;
                        phaseTime = 0f;
                        pickTravelTarget();
                    }
                    hunt(distHole, len);
                    break;
                }
                case ATTACK: {
                    targetX = bx;
                    targetY = by;
                    if (distHole < br + len * 0.35f) {
                        // jaws on the hole: this one counts
                        phase = Phase.CHOMP;
                        phaseTime = 0f;
                        jaw = 1f;
                        bitten = true;
                    } else if (phaseTime > 6f) {
                        // never closed the distance; break off without a bite
                        phase = Phase.CRUISE;
                        phaseTime = 0f;
                        bitten = false;
                        attackDelay = 4f + random.nextFloat() * 4f;
                        pickTravelTarget();
                    }
                    break;
                }
                case CHOMP: {
                    float t = phaseTime / 0.55f;
                    jaw = Math.abs((float) Math.sin(Math.min(1f, t) * Math.PI * 3f));
                    if (t >= 1f) {
                        jaw = 0f;
                        if (!bitten) {
                            phase = Phase.CRUISE;
                            phaseTime = 0f;
                            pickTravelTarget();
                            break;
                        }
                        // shove off, then go and be somewhere else
                        float dx = x - bx, dy = y - by;
                        float d = (float) Math.hypot(dx, dy) + 0.001f;
                        vx = dx / d * len * 3.2f;
                        vy = dy / d * len * 3.2f;
                        targetX = x + dx / d * len * 4f;
                        targetY = y + dy / d * len * 4f;
                        bitten = false;
                        phase = Phase.COOLDOWN;
                        phaseTime = 0f;
                        // a landed bite buys a long rest
                        attackDelay = 18f + random.nextFloat() * 22f;
                    }
                    break;
                }
                case COOLDOWN: {
                    if (phaseTime > 0.5f + random.nextFloat() * 0.4f) {
                        phase = Phase.CRUISE;
                        phaseTime = 0f;
                        pickTravelTarget();
                    }
                    break;
                }
            }
        }

        /**
         * A passing animal may dive at the notch, but only once its cooldown has run out and only if
         * there is a dive left to make: already sitting on the hole, an "attack" would just be a
         * twitch, so it keeps cruising instead.
         */
        private void hunt(float distHole, float len) {
            if (attackDelay > 0f) return;
            if (distHole > len * 3.5f) return;               // too far to commit
            if (distHole < holeR() + len) return;            // already on top of it
            phase = Phase.ATTACK;
            phaseTime = 0f;
            bitten = false;
        }

        private void step(float dt) {
            ensurePlaced();
            if (!placed) return;

            phaseTime += dt;
            attackDelay -= dt;

            float bx = holeCx(), by = holeCy(), br = holeR();
            float len = bodyLen();

            updatePhase(dt, bx, by, br, len);

            // desired speed for this phase; the dive eases off as it closes on the hole so the jaws
            // arrive on it instead of shooting past
            float desired = len * cruiseMul;
            if (phase == Phase.ATTACK) {
                float d = (float) Math.hypot(bx - x, by - y);
                desired = Math.min(len * 3.2f, d * 6f);
            }

            // ---- goal seeking
            float ax = 0f, ay = 0f;
            float gdx = targetX - x, gdy = targetY - y;
            float gd = (float) Math.hypot(gdx, gdy) + 0.001f;
            ax += (gdx / gd * desired - vx) * GOAL_GAIN;
            ay += (gdy / gd * desired - vy) * GOAL_GAIN;

            // ---- flocking: separation, alignment, cohesion (skipped while eating)
            if (phase != Phase.ATTACK && phase != Phase.CHOMP) {
                float sepR = len * SEP_RADIUS;
                float alignR = len * ALIGN_RADIUS;
                float cohR = len * COH_RADIUS;
                float avgVx = 0f, avgVy = 0f, sumX = 0f, sumY = 0f;
                int n = 0;
                for (int i = 0; i < orcas.size(); i++) {
                    Orca o = orcas.get(i);
                    if (o == this || !o.placed) continue;
                    float dx = o.x - x, dy = o.y - y;
                    float d = (float) Math.hypot(dx, dy);
                    if (d < 0.001f || d > cohR) continue;
                    if (d < sepR) {
                        float w = 1f - d / sepR;
                        ax -= dx / d * w * desired * SEP_GAIN;
                        ay -= dy / d * w * desired * SEP_GAIN;
                    }
                    if (d < alignR) {
                        avgVx += o.vx;
                        avgVy += o.vy;
                        sumX += o.x;
                        sumY += o.y;
                        n++;
                    }
                }
                if (n > 0) {
                    ax += (avgVx / n - vx) * ALIGN_GAIN;
                    ay += (avgVy / n - vy) * ALIGN_GAIN;
                    float cdx = sumX / n - x, cdy = sumY / n - y;
                    float cd = (float) Math.hypot(cdx, cdy) + 0.001f;
                    ax += cdx / cd * desired * COH_GAIN;
                    ay += cdy / cd * desired * COH_GAIN;
                }
            }

            // No edge term and no clamping: the animal is free to swim out of the strip. Whatever it
            // does outside simply falls outside the view and is cropped.

            // ---- integrate
            vx += ax * dt;
            vy += ay * dt;
            float damp = (float) Math.exp(-(phase == Phase.COOLDOWN ? 2.2f : 1.1f) * dt);
            vx *= damp;
            vy *= damp;

            // a fish only swims forward: bleed off sideways and backwards velocity, so the path
            // follows the heading instead of dragging the animal tail-first
            float hRad = (float) Math.toRadians(heading);
            float hx = (float) Math.cos(hRad), hy = (float) Math.sin(hRad);
            float fwd = vx * hx + vy * hy;
            float lat = -vx * hy + vy * hx;
            lat *= (float) Math.exp(-6f * dt);
            if (fwd < 0f) fwd *= (float) Math.exp(-7f * dt);
            vx = hx * fwd - hy * lat;
            vy = hy * fwd + hx * lat;

            // speed ceiling, so a stack of forces cannot fling it away
            float maxSpeed = len * (phase == Phase.ATTACK ? 4.5f : cruiseMul * 1.35f);
            float sp = (float) Math.hypot(vx, vy);
            if (sp > maxSpeed) {
                vx = vx / sp * maxSpeed;
                vy = vy / sp * maxSpeed;
            }

            x += vx * dt;
            y += vy * dt;

            // heading follows the velocity, rate limited so a course change eases round
            float prevHeading = heading;
            if (vx * vx + vy * vy > 4f) {
                float target = (float) Math.toDegrees(Math.atan2(vy, vx));
                float diff = ((target - heading + 540f) % 360f) - 180f;
                float stepDeg = diff * Math.min(1f, dt * 5f);
                float cap = phase == Phase.ATTACK ? maxTurn * 1.8f
                        : phase == Phase.COOLDOWN ? maxTurn * 3f : maxTurn;
                float capDeg = cap * dt;
                if (stepDeg > capDeg) stepDeg = capDeg;
                else if (stepDeg < -capDeg) stepDeg = -capDeg;
                heading += stepDeg;
            }

            float turned = ((heading - prevHeading + 540f) % 360f) - 180f;
            float instantOmega = (float) Math.toRadians(turned) / dt;
            omega += (instantOmega - omega) * Math.min(1f, dt * 10f);

            speed = (float) Math.hypot(vx, vy);
            swimPhase += (BASE_FREQ + speed * SPEED_FREQ) * dt;
            if (swimPhase > 1e5f) swimPhase %= (float) (Math.PI * 2);
        }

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

    private void computeSpine(float headX, float headY, float headingDeg, float ampScale,
                             float phaseRad, float omegaRad) {
        float segLen = bodyLen() / (SPINE - 1);
        float hRad = (float) Math.toRadians(headingDeg);

        spineX[0] = headX;
        spineY[0] = headY;

        for (int i = 0; i < SPINE; i++) {
            float u = i / (float) (SPINE - 1);
            float amp = (0.05f + 0.37f * (float) Math.pow(u, 1.5)) * ampScale;
            spineA[i] = hRad + amp * (float) Math.sin(phaseRad - i * WAVE_STEP) + omegaRad * TURN_BEND * u;
            if (i > 0) {
                spineX[i] = spineX[i - 1] - (float) Math.cos(spineA[i - 1]) * segLen;
                spineY[i] = spineY[i - 1] - (float) Math.sin(spineA[i - 1]) * segLen;
            }
        }
    }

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

        if (orcas.isEmpty()) return;

        for (int i = 0; i < 3; i++) {
            float rp = (simTime * 0.35f + i / 3f) % 1f;
            ring.setAlpha((int) (55 * (1f - rp)));
            canvas.drawCircle(bx, by, br + rp * (bodyLen() * 1.2f), ring);
        }

        for (int i = 0; i < orcas.size(); i++) {
            orcas.get(i).draw(canvas);
        }
    }

    private void paintSprite(Canvas canvas, float jaw) {
        if (sprite == null) return;
        int sw = sprite.getWidth();
        int sh = sprite.getHeight();
        float s = bodyLen() / sh;
        float wpx = sw * s;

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

        float bodyFrac = 1f - HEAD_FRAC;
        float sliceLen = bodyFrac * bodyLen() / BANDS;
        for (int k = 0; k < BANDS; k++) {
            float v0 = HEAD_FRAC + bodyFrac * (k + 0.5f) / BANDS;
            int y0 = Math.round((HEAD_FRAC + bodyFrac * k / BANDS) * sh);
            int y1 = Math.round((HEAD_FRAC + bodyFrac * (k + 1) / BANDS) * sh);
            if (y1 <= y0) continue;

            spineAt(v0);
            canvas.save();
            canvas.translate(spinePx, spinePy);
            canvas.rotate((float) Math.toDegrees(spinePA) + 90f);
            float halfH = sliceLen * 0.5f * 1.16f;
            srcRect.set(0, y0, sw, y1);
            dstRect.set(-wpx * 0.5f, -halfH, wpx * 0.5f, halfH);
            canvas.drawBitmap(sprite, srcRect, dstRect, spritePaint);
            canvas.restore();
        }
    }
}
