package gg.kinetic.v1_8_9.lwjgl3;

import gg.kinetic.core.bridge.WindowBridge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL44C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Binds Minecraft 1.8.9 directly to LWJGL 3.3.4 (GLFW + OpenGL 4.6 Core Profile) on Nobara Linux.
 * Includes AZDO persistent mapped buffer verification and GPU fence-sync frame pacing so the
 * driver render queue never backs up.
 */
public final class Lwjgl3WindowBridge implements WindowBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(Lwjgl3WindowBridge.class);
    private static volatile Lwjgl3WindowBridge instance;

    private long windowHandle = MemoryUtil.NULL;
    private int framebufferWidth = 1280;
    private int framebufferHeight = 720;
    private int windowedX = 100;
    private int windowedY = 100;
    private int windowedWidth = 1280;
    private int windowedHeight = 720;
    private float contentScaleX = 1.0f;
    private float contentScaleY = 1.0f;
    private boolean borderlessFullscreen = false;
    private boolean cursorGrabbed = false;

    private long activeGpuFence = 0L;
    private long lastFrameTimestampNanos = System.nanoTime();
    private double lastFrameTimeMs = 0.0;

    private int persistentRingBufferId = 0;
    private ByteBuffer persistentMappedPtr = null;
    private static final int PERSISTENT_BUFFER_SIZE = 16 * 1024 * 1024; // 16 MB AZDO ring buffer

    private final RawMouseInputHook rawMouseHook = new RawMouseInputHook();

    public Lwjgl3WindowBridge() {
        instance = this;
    }

    public static Lwjgl3WindowBridge getInstance() {
        return instance;
    }

    public RawMouseInputHook getRawMouseHook() {
        return rawMouseHook;
    }

    @Override
    public void createDisplay(String title, int width, int height, boolean borderless) {
        GLFWErrorCallback.createPrint(System.err).set();

        if (GLFW.glfwPlatformSupported(GLFW.GLFW_PLATFORM_WAYLAND)) {
            GLFW.glfwInitHint(GLFW.GLFW_PLATFORM, GLFW.GLFW_PLATFORM_WAYLAND);
        }

        if (!GLFW.glfwInit()) {
            throw new IllegalStateException("Failed to initialize GLFW 3.3.4 on Nobara Linux");
        }

        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, GLFW.GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 6);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_DOUBLEBUFFER, GLFW.GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_RELEASE_BEHAVIOR, GLFW.GLFW_RELEASE_BEHAVIOR_NONE);

        this.windowedWidth = width;
        this.windowedHeight = height;

        long primaryMonitor = GLFW.glfwGetPrimaryMonitor();
        GLFWVidMode vidMode = primaryMonitor != MemoryUtil.NULL ? GLFW.glfwGetVideoMode(primaryMonitor) : null;

        if (borderless && vidMode != null) {
            GLFW.glfwWindowHint(GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
            this.framebufferWidth = vidMode.width();
            this.framebufferHeight = vidMode.height();
            this.borderlessFullscreen = true;
        } else {
            this.framebufferWidth = width;
            this.framebufferHeight = height;
            this.borderlessFullscreen = false;
        }

        this.windowHandle = GLFW.glfwCreateWindow(this.framebufferWidth, this.framebufferHeight, title, MemoryUtil.NULL, MemoryUtil.NULL);
        if (this.windowHandle == MemoryUtil.NULL) {
            throw new IllegalStateException("Failed to create OpenGL 4.6 Core Profile GLFW window");
        }

        if (!borderless && vidMode != null) {
            this.windowedX = (vidMode.width() - width) / 2;
            this.windowedY = (vidMode.height() - height) / 2;
            try {
                GLFW.glfwSetWindowPos(this.windowHandle, this.windowedX, this.windowedY);
            } catch (Exception ignored) {
            }
        }

        GLFW.glfwMakeContextCurrent(this.windowHandle);
        GLFW.glfwSwapInterval(0);

        GLCapabilities caps = GL.createCapabilities();
        LOGGER.info("[Kinetic-GL] Initialized OpenGL {} on {} ({})",
                GL11C.glGetString(GL11C.GL_VERSION),
                GL11C.glGetString(GL11C.GL_RENDERER),
                GL11C.glGetString(GL11C.GL_VENDOR));

        if (!caps.OpenGL46 && !caps.GL_ARB_buffer_storage) {
            throw new IllegalStateException("Kinetic Client requires OpenGL 4.4+ / GL_ARB_buffer_storage for AZDO persistent buffers.");
        }

        initAzdoPersistentRingBuffer();
        setupResizeAndScaleCallbacks();
        this.rawMouseHook.attachToWindow(this.windowHandle);

        GLFW.glfwShowWindow(this.windowHandle);
    }

    private void initAzdoPersistentRingBuffer() {
        this.persistentRingBufferId = GL30C.glGenBuffers();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
        org.lwjgl.opengl.GL15C.glBindBuffer(GL44C.GL_ARRAY_BUFFER, this.persistentRingBufferId);

        int storageFlags = GL44C.GL_MAP_WRITE_BIT
                | GL44C.GL_MAP_PERSISTENT_BIT
                | GL44C.GL_MAP_COHERENT_BIT;

        GL44C.glBufferStorage(GL44C.GL_ARRAY_BUFFER, PERSISTENT_BUFFER_SIZE, storageFlags);
        this.persistentMappedPtr = GL30C.glMapBufferRange(
                GL44C.GL_ARRAY_BUFFER,
                0,
                PERSISTENT_BUFFER_SIZE,
                storageFlags
        );

        LOGGER.info("[Kinetic-AZDO] Allocated {} MB Persistent Coherent Mapped Ring Buffer (ID={})",
                PERSISTENT_BUFFER_SIZE / (1024 * 1024), this.persistentRingBufferId);
    }

    private void setupResizeAndScaleCallbacks() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer fw = stack.mallocInt(1);
            IntBuffer fh = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(this.windowHandle, fw, fh);
            this.framebufferWidth = Math.max(1, fw.get(0));
            this.framebufferHeight = Math.max(1, fh.get(0));

            FloatBuffer sx = stack.mallocFloat(1);
            FloatBuffer sy = stack.mallocFloat(1);
            GLFW.glfwGetWindowContentScale(this.windowHandle, sx, sy);
            this.contentScaleX = sx.get(0);
            this.contentScaleY = sy.get(0);
        }

        GLFW.glfwSetFramebufferSizeCallback(this.windowHandle, (win, width, height) -> {
            this.framebufferWidth = Math.max(1, width);
            this.framebufferHeight = Math.max(1, height);
            GL11C.glViewport(0, 0, this.framebufferWidth, this.framebufferHeight);
        });

        GLFW.glfwSetWindowContentScaleCallback(this.windowHandle, (win, xscale, yscale) -> {
            this.contentScaleX = xscale;
            this.contentScaleY = yscale;
        });
    }

    @Override
    public void pollEventsImmediate() {
        GLFW.glfwPollEvents();
    }

    @Override
    public void swapBuffersWithFenceSync() {
        if (this.activeGpuFence != 0L) {
            int waitStatus = GL32C.glClientWaitSync(this.activeGpuFence, GL32C.GL_SYNC_FLUSH_COMMANDS_BIT, 50_000_000L);
            if (waitStatus == GL32C.GL_WAIT_FAILED) {
                LOGGER.warn("[Kinetic-Sync] GPU fence wait failed.");
            }
            GL32C.glDeleteSync(this.activeGpuFence);
            this.activeGpuFence = 0L;
        }

        GLFW.glfwSwapBuffers(this.windowHandle);
        this.activeGpuFence = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);

        long now = System.nanoTime();
        this.lastFrameTimeMs = (now - this.lastFrameTimestampNanos) / 1_000_000.0;
        this.lastFrameTimestampNanos = now;
    }

    @Override
    public void setBorderlessFullscreen(boolean enabled) {
        if (this.borderlessFullscreen == enabled || this.windowHandle == MemoryUtil.NULL) {
            return;
        }
        this.borderlessFullscreen = enabled;
        long monitor = GLFW.glfwGetPrimaryMonitor();
        GLFWVidMode mode = monitor != MemoryUtil.NULL ? GLFW.glfwGetVideoMode(monitor) : null;
        if (mode == null) {
            return;
        }

        if (enabled) {
            GLFW.glfwSetWindowAttrib(this.windowHandle, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
            GLFW.glfwSetWindowMonitor(this.windowHandle, MemoryUtil.NULL, 0, 0, mode.width(), mode.height(), mode.refreshRate());
        } else {
            GLFW.glfwSetWindowAttrib(this.windowHandle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
            GLFW.glfwSetWindowMonitor(this.windowHandle, MemoryUtil.NULL, this.windowedX, this.windowedY, this.windowedWidth, this.windowedHeight, 0);
        }
    }

    @Override
    public void setCursorGrabbed(boolean grabbed) {
        if (this.cursorGrabbed == grabbed || this.windowHandle == MemoryUtil.NULL) {
            return;
        }
        this.cursorGrabbed = grabbed;
        rawMouseHook.resetBaseline();
        GLFW.glfwSetInputMode(
                this.windowHandle,
                GLFW.GLFW_CURSOR,
                grabbed ? GLFW.GLFW_CURSOR_DISABLED : GLFW.GLFW_CURSOR_NORMAL
        );
    }

    public boolean isCursorGrabbed() {
        return cursorGrabbed;
    }

    public ByteBuffer getPersistentMappedPtr() {
        return persistentMappedPtr;
    }

    @Override
    public boolean shouldClose() {
        return this.windowHandle != MemoryUtil.NULL && GLFW.glfwWindowShouldClose(this.windowHandle);
    }

    @Override
    public long getWindowHandle() {
        return windowHandle;
    }

    @Override
    public int getFramebufferWidth() {
        return framebufferWidth;
    }

    @Override
    public int getFramebufferHeight() {
        return framebufferHeight;
    }

    @Override
    public float getContentScaleX() {
        return contentScaleX;
    }

    @Override
    public float getContentScaleY() {
        return contentScaleY;
    }

    @Override
    public double getLastFrameTimeMs() {
        return lastFrameTimeMs;
    }

    @Override
    public void destroy() {
        if (this.activeGpuFence != 0L) {
            GL32C.glDeleteSync(this.activeGpuFence);
            this.activeGpuFence = 0L;
        }
        if (this.persistentRingBufferId != 0) {
            org.lwjgl.opengl.GL15C.glBindBuffer(GL44C.GL_ARRAY_BUFFER, this.persistentRingBufferId);
            GL30C.glUnmapBuffer(GL44C.GL_ARRAY_BUFFER);
            GL30C.glDeleteBuffers(this.persistentRingBufferId);
            this.persistentRingBufferId = 0;
        }
        if (this.windowHandle != MemoryUtil.NULL) {
            GLFW.glfwDestroyWindow(this.windowHandle);
            this.windowHandle = MemoryUtil.NULL;
        }
        GLFW.glfwTerminate();
    }

    public static final class DisplayShim {
        private DisplayShim() {
        }

        public static void create() {
            if (instance == null) {
                new Lwjgl3WindowBridge().createDisplay("Kinetic Client 1.8.9 [Java 25 | OpenGL 4.6]", 1280, 720, false);
            }
        }

        public static void update() {
            if (instance != null) {
                instance.pollEventsImmediate();
                instance.swapBuffersWithFenceSync();
            }
        }

        public static void sync(int fps) {
        }

        public static boolean isCloseRequested() {
            return instance != null && instance.shouldClose();
        }

        public static int getWidth() {
            return instance != null ? instance.getFramebufferWidth() : 1280;
        }

        public static int getHeight() {
            return instance != null ? instance.getFramebufferHeight() : 720;
        }

        public static void setTitle(String title) {
            if (instance != null && instance.getWindowHandle() != MemoryUtil.NULL) {
                GLFW.glfwSetWindowTitle(instance.getWindowHandle(), title);
            }
        }

        public static void setFullscreen(boolean fullscreen) {
            if (instance != null) {
                instance.setBorderlessFullscreen(fullscreen);
            }
        }

        public static void destroy() {
            if (instance != null) {
                instance.destroy();
            }
        }
    }
}
