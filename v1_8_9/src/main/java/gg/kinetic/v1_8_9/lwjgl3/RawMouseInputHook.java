package gg.kinetic.v1_8_9.lwjgl3;

import gg.kinetic.core.bridge.InputCallback;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * High-frequency, lock-free raw mouse and keyboard input hook for Nobara Linux (Wayland/X11).
 * Uses Java 25 VarHandle atomic accumulation so the RenderTick reads accumulated raw mouse
 * deltas immediately before computing the camera view matrix (sub-millisecond latency).
 */
public final class RawMouseInputHook {

    private static final Logger LOGGER = LoggerFactory.getLogger(RawMouseInputHook.class);

    private static final VarHandle ACCUM_DX_HANDLE;
    private static final VarHandle ACCUM_DY_HANDLE;
    private static final VarHandle ACCUM_SCROLL_Y_HANDLE;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            ACCUM_DX_HANDLE = lookup.findVarHandle(RawMouseInputHook.class, "accumulatedDxBits", long.class);
            ACCUM_DY_HANDLE = lookup.findVarHandle(RawMouseInputHook.class, "accumulatedDyBits", long.class);
            ACCUM_SCROLL_Y_HANDLE = lookup.findVarHandle(RawMouseInputHook.class, "accumulatedScrollYBits", long.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @SuppressWarnings("unused")
    private volatile long accumulatedDxBits = Double.doubleToRawLongBits(0.0);
    @SuppressWarnings("unused")
    private volatile long accumulatedDyBits = Double.doubleToRawLongBits(0.0);
    @SuppressWarnings("unused")
    private volatile long accumulatedScrollYBits = Double.doubleToRawLongBits(0.0);

    private volatile double lastCursorX = Double.NaN;
    private volatile double lastCursorY = Double.NaN;
    private volatile double cursorX = 0.0;
    private volatile double cursorY = 0.0;
    private volatile boolean rawMotionActive = false;

    private final boolean[] mouseButtons = new boolean[16];
    private final boolean[] keyStates = new boolean[512];
    private final CopyOnWriteArrayList<InputCallback> listeners = new CopyOnWriteArrayList<>();

    private static volatile RawMouseInputHook instance;

    public RawMouseInputHook() {
        instance = this;
    }

    public static RawMouseInputHook getInstance() {
        return instance;
    }

    public void attachToWindow(long windowHandle) {
        if (GLFW.glfwRawMouseMotionSupported()) {
            GLFW.glfwSetInputMode(windowHandle, GLFW.GLFW_RAW_MOUSE_MOTION, GLFW.GLFW_TRUE);
            this.rawMotionActive = true;
            LOGGER.info("[Kinetic-Input] GLFW_RAW_MOUSE_MOTION enabled (Wayland/X11 desktop acceleration bypassed).");
        } else {
            LOGGER.warn("[Kinetic-Input] GLFW_RAW_MOUSE_MOTION not reported by compositor; falling back to standard cursor pos.");
        }

        GLFW.glfwSetCursorPosCallback(windowHandle, (win, xpos, ypos) -> {
            long now = System.nanoTime();
            this.cursorX = xpos;
            this.cursorY = ypos;

            if (Double.isNaN(this.lastCursorX)) {
                this.lastCursorX = xpos;
                this.lastCursorY = ypos;
                return;
            }

            double dx = xpos - this.lastCursorX;
            double dy = ypos - this.lastCursorY;
            this.lastCursorX = xpos;
            this.lastCursorY = ypos;

            addAtomicDouble(ACCUM_DX_HANDLE, dx);
            addAtomicDouble(ACCUM_DY_HANDLE, -dy);

            for (InputCallback cb : listeners) {
                cb.onRawMouseDelta(dx, -dy, now);
            }
        });

        GLFW.glfwSetMouseButtonCallback(windowHandle, (win, button, action, mods) -> {
            long now = System.nanoTime();
            if (button >= 0 && button < mouseButtons.length) {
                mouseButtons[button] = (action != GLFW.GLFW_RELEASE);
            }
            for (InputCallback cb : listeners) {
                cb.onMouseButton(button, action, mods, now);
            }
        });

        GLFW.glfwSetScrollCallback(windowHandle, (win, xoffset, yoffset) -> {
            long now = System.nanoTime();
            addAtomicDouble(ACCUM_SCROLL_Y_HANDLE, yoffset);
            for (InputCallback cb : listeners) {
                cb.onScroll(xoffset, yoffset, now);
            }
        });

        GLFW.glfwSetKeyCallback(windowHandle, (win, key, scancode, action, mods) -> {
            long now = System.nanoTime();
            if (key >= 0 && key < keyStates.length) {
                keyStates[key] = (action != GLFW.GLFW_RELEASE);
            }
            for (InputCallback cb : listeners) {
                cb.onKey(key, scancode, action, mods, now);
            }
        });
    }

    public void registerCallback(InputCallback callback) {
        listeners.addIfAbsent(callback);
    }

    public void resetBaseline() {
        this.lastCursorX = Double.NaN;
        this.lastCursorY = Double.NaN;
        ACCUM_DX_HANDLE.setVolatile(this, Double.doubleToRawLongBits(0.0));
        ACCUM_DY_HANDLE.setVolatile(this, Double.doubleToRawLongBits(0.0));
    }

    public double consumeDeltaX() {
        long bits = (long) ACCUM_DX_HANDLE.getAndSet(this, Double.doubleToRawLongBits(0.0));
        return Double.longBitsToDouble(bits);
    }

    public double consumeDeltaY() {
        long bits = (long) ACCUM_DY_HANDLE.getAndSet(this, Double.doubleToRawLongBits(0.0));
        return Double.longBitsToDouble(bits);
    }

    public double consumeScrollY() {
        long bits = (long) ACCUM_SCROLL_Y_HANDLE.getAndSet(this, Double.doubleToRawLongBits(0.0));
        return Double.longBitsToDouble(bits);
    }

    public boolean isButtonDown(int button) {
        return button >= 0 && button < mouseButtons.length && mouseButtons[button];
    }

    public boolean isKeyDown(int glfwKey) {
        return glfwKey >= 0 && glfwKey < keyStates.length && keyStates[glfwKey];
    }

    public double getCursorX() {
        return cursorX;
    }

    public double getCursorY() {
        return cursorY;
    }

    public boolean isRawMotionActive() {
        return rawMotionActive;
    }

    private void addAtomicDouble(VarHandle handle, double delta) {
        long prevBits;
        long nextBits;
        do {
            prevBits = (long) handle.getVolatile(this);
            double nextVal = Double.longBitsToDouble(prevBits) + delta;
            nextBits = Double.doubleToRawLongBits(nextVal);
        } while (!handle.compareAndSet(this, prevBits, nextBits));
    }

    public static final class MouseShim {
        private MouseShim() {
        }

        public static void create() {
        }

        public static void destroy() {
        }

        public static boolean isCreated() {
            return instance != null;
        }

        public static void setGrabbed(boolean grab) {
            Lwjgl3WindowBridge bridge = Lwjgl3WindowBridge.getInstance();
            if (bridge != null) {
                bridge.setCursorGrabbed(grab);
            }
        }

        public static boolean isGrabbed() {
            Lwjgl3WindowBridge bridge = Lwjgl3WindowBridge.getInstance();
            return bridge != null && bridge.isCursorGrabbed();
        }

        public static int getDX() {
            return instance != null ? (int) Math.round(instance.consumeDeltaX()) : 0;
        }

        public static int getDY() {
            return instance != null ? (int) Math.round(instance.consumeDeltaY()) : 0;
        }

        public static int getDWheel() {
            return instance != null ? (int) Math.round(instance.consumeScrollY() * 120.0) : 0;
        }

        public static int getX() {
            return instance != null ? (int) Math.round(instance.getCursorX()) : 0;
        }

        public static int getY() {
            Lwjgl3WindowBridge bridge = Lwjgl3WindowBridge.getInstance();
            int height = bridge != null ? bridge.getFramebufferHeight() : 720;
            return instance != null ? height - (int) Math.round(instance.getCursorY()) : 0;
        }

        public static boolean isButtonDown(int button) {
            return instance != null && instance.isButtonDown(button);
        }
    }

    public static final class KeyboardShim {
        private KeyboardShim() {
        }

        public static void create() {
        }

        public static void destroy() {
        }

        public static boolean isCreated() {
            return instance != null;
        }

        public static void enableRepeatEvents(boolean enable) {
        }

        public static boolean isKeyDown(int key) {
            return instance != null && instance.isKeyDown(key);
        }
    }
}
