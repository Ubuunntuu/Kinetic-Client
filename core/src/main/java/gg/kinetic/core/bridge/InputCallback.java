package gg.kinetic.core.bridge;

/**
 * Zero-allocation primitive functional callback for sub-millisecond input polling.
 */
public interface InputCallback {

    void onRawMouseDelta(double deltaX, double deltaY, long timestampNanos);

    void onMouseButton(int button, int action, int mods, long timestampNanos);

    void onScroll(double offsetX, double offsetY, long timestampNanos);

    void onKey(int key, int scancode, int action, int mods, long timestampNanos);
}
