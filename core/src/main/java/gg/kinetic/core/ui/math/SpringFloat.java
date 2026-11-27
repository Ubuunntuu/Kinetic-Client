package gg.kinetic.core.ui.math;

/**
 * Frame-rate independent critically damped spring interpolator and cubic-bezier(0.22, 1, 0.36, 1)
 * evaluator for 120Hz-540Hz+ UI motion.
 */
public final class SpringFloat {

    private float value;
    private float target;
    private float velocity;
    private final float omega;

    public SpringFloat(float initialValue, float stiffnessFrequency) {
        this.value = initialValue;
        this.target = initialValue;
        this.velocity = 0.0f;
        this.omega = stiffnessFrequency;
    }

    public void setTarget(float target) {
        this.target = target;
    }

    public void snapTo(float exactValue) {
        this.value = exactValue;
        this.target = exactValue;
        this.velocity = 0.0f;
    }

    /**
     * Exact analytical solution for a critically damped harmonic oscillator (zeta = 1.0).
     */
    public float update(float deltaSeconds) {
        float dt = Math.clamp(deltaSeconds, 0.0001f, 0.05f);
        float displacement = this.value - this.target;
        float exp = (float) Math.exp(-this.omega * dt);
        float nextDisplacement = (displacement + (this.velocity + this.omega * displacement) * dt) * exp;
        this.velocity = (this.velocity - (this.velocity + this.omega * displacement) * this.omega * dt) * exp;
        this.value = this.target + nextDisplacement;

        if (Math.abs(this.value - this.target) < 0.0005f && Math.abs(this.velocity) < 0.0005f) {
            this.value = this.target;
            this.velocity = 0.0f;
        }
        return this.value;
    }

    public float getValue() {
        return value;
    }

    public float getTarget() {
        return target;
    }

    /**
     * Evaluates cubic-bezier(0.22, 1.0, 0.36, 1.0) using Newton-Raphson solver.
     */
    public static float cubicBezierKinetic(float t) {
        float x = Math.clamp(t, 0.0f, 1.0f);
        final float x1 = 0.22f, y1 = 1.0f, x2 = 0.36f, y2 = 1.0f;

        float u = x;
        for (int i = 0; i < 6; i++) {
            float currentX = sampleBezier(u, x1, x2) - x;
            if (Math.abs(currentX) < 1e-5f) {
                break;
            }
            float derivative = sampleBezierDerivative(u, x1, x2);
            if (Math.abs(derivative) < 1e-6f) {
                break;
            }
            u -= currentX / derivative;
        }
        return sampleBezier(Math.clamp(u, 0.0f, 1.0f), y1, y2);
    }

    private static float sampleBezier(float t, float p1, float p2) {
        float inv = 1.0f - t;
        return 3.0f * inv * inv * t * p1 + 3.0f * inv * t * t * p2 + t * t * t;
    }

    private static float sampleBezierDerivative(float t, float p1, float p2) {
        float inv = 1.0f - t;
        return 3.0f * inv * inv * p1 + 6.0f * inv * t * (p2 - p1) + 3.0f * t * t * (1.0f - p2);
    }
}
