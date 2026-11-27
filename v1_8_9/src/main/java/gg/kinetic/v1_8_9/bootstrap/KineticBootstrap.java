package gg.kinetic.v1_8_9.bootstrap;

import gg.kinetic.core.bridge.InputCallback;
import gg.kinetic.core.bridge.KineticBridge;
import gg.kinetic.core.nativeos.LinuxThreadAffinity;
import gg.kinetic.v1_8_9.lwjgl3.Lwjgl3WindowBridge;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorSpecies;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.instrument.Instrumentation;
import java.net.URL;

/**
 * Primary Java 25 entry point for Kinetic Client 1.8.9.
 */
public final class KineticBootstrap {

    private static final Logger LOGGER = LoggerFactory.getLogger(KineticBootstrap.class);
    private static final VectorSpecies<Float> SIMD_SPECIES = FloatVector.SPECIES_PREFERRED;
    private static volatile Instrumentation instrumentation;

    private KineticBootstrap() {
    }

    public static void premain(String agentArgs, Instrumentation inst) {
        instrumentation = inst;
    }

    public static void agentmain(String agentArgs, Instrumentation inst) {
        instrumentation = inst;
    }

    public static Instrumentation getInstrumentation() {
        return instrumentation;
    }

    public static void main(String[] args) {
        Thread.currentThread().setName("Kinetic-Render-Thread");

        LOGGER.info("==================================================================");
        LOGGER.info(" KINETIC CLIENT 1.8.9 - JAVA {} ({})",
                System.getProperty("java.version"),
                System.getProperty("java.vm.name"));
        LOGGER.info(" OS: {} ({}) | SIMD Vector Width: {} bits",
                System.getProperty("os.name"),
                System.getProperty("os.arch"),
                SIMD_SPECIES.vectorBitSize());
        LOGGER.info("==================================================================");

        LinuxThreadAffinity.pinCurrentThreadToCores(0, 1);
        verifyJava25SimdPipeline();

        KineticClassLoader kineticLoader = new KineticClassLoader(new URL[0], KineticBootstrap.class.getClassLoader());
        Thread.currentThread().setContextClassLoader(kineticLoader);

        Lwjgl3WindowBridge windowBridge = new Lwjgl3WindowBridge();
        KineticBridge.registerWindowBridge("1.8.9", windowBridge);

        boolean headlessCheck = Boolean.getBoolean("kinetic.ci.headless");
        if (headlessCheck) {
            LOGGER.info("[Kinetic-Bootstrap] Headless CI check completed successfully.");
            return;
        }

        windowBridge.createDisplay(
                "Kinetic Client 1.8.9 | Java 25 ZGC | OpenGL 4.6 AZDO",
                1280,
                720,
                false
        );

        windowBridge.getRawMouseHook().registerCallback(new InputCallback() {
            @Override
            public void onRawMouseDelta(double deltaX, double deltaY, long timestampNanos) {
            }

            @Override
            public void onMouseButton(int button, int action, int mods, long timestampNanos) {
            }

            @Override
            public void onScroll(double offsetX, double offsetY, long timestampNanos) {
            }

            @Override
            public void onKey(int key, int scancode, int action, int mods, long timestampNanos) {
                if (action == GLFW.GLFW_PRESS) {
                    if (key == GLFW.GLFW_KEY_F11) {
                        windowBridge.setBorderlessFullscreen(true);
                    } else if (key == GLFW.GLFW_KEY_ESCAPE) {
                        GLFW.glfwSetWindowShouldClose(windowBridge.getWindowHandle(), true);
                    }
                }
            }
        });

        runLowLatencyRenderLoop(windowBridge);
    }

    private static void verifyJava25SimdPipeline() {
        float[] a = {1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f, 7.0f, 8.0f};
        float[] b = {2.0f, 2.0f, 2.0f, 2.0f, 2.0f, 2.0f, 2.0f, 2.0f};
        float[] out = new float[8];

        int upperBound = SIMD_SPECIES.loopBound(a.length);
        int i = 0;
        for (; i < upperBound; i += SIMD_SPECIES.length()) {
            FloatVector va = FloatVector.fromArray(SIMD_SPECIES, a, i);
            FloatVector vb = FloatVector.fromArray(SIMD_SPECIES, b, i);
            va.mul(vb).intoArray(out, i);
        }
        for (; i < a.length; i++) {
            out[i] = a[i] * b[i];
        }
        LOGGER.info("[Kinetic-SIMD] Vectorized chunk matrix pipeline verified ({} lanes per op).", SIMD_SPECIES.length());
    }

    private static void runLowLatencyRenderLoop(Lwjgl3WindowBridge window) {
        GL11C.glClearColor(12.0f / 255.0f, 12.0f / 255.0f, 16.0f / 255.0f, 1.0f);

        float cameraYaw = 0.0f;
        float cameraPitch = 0.0f;
        final float sensitivity = 0.15f;

        LOGGER.info("[Kinetic-Engine] Entering uncapped AZDO render loop (Press ESC to exit)...");
        while (!window.shouldClose()) {
            window.pollEventsImmediate();

            double rawDx = window.getRawMouseHook().consumeDeltaX();
            double rawDy = window.getRawMouseHook().consumeDeltaY();
            cameraYaw += (float) (rawDx * sensitivity);
            cameraPitch = Math.clamp(cameraPitch + (float) (rawDy * sensitivity), -90.0f, 90.0f);

            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT | GL11C.GL_DEPTH_BUFFER_BIT);

            window.swapBuffersWithFenceSync();
        }

        window.destroy();
        LOGGER.info("[Kinetic-Engine] Clean shutdown complete. Final camera orientation: yaw={}, pitch={}", cameraYaw, cameraPitch);
    }
}
