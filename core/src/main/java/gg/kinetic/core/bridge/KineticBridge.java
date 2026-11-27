package gg.kinetic.core.bridge;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Central service registry linking kinetic-core to the active version bridge (1.8.9 or 1.21.11+).
 */
public final class KineticBridge {

    private static final AtomicReference<WindowBridge> WINDOW_BRIDGE = new AtomicReference<>();
    private static volatile String activeMinecraftVersion = "UNKNOWN";

    private KineticBridge() {
    }

    public static void registerWindowBridge(String mcVersion, WindowBridge bridge) {
        Objects.requireNonNull(mcVersion, "mcVersion cannot be null");
        Objects.requireNonNull(bridge, "bridge cannot be null");
        activeMinecraftVersion = mcVersion;
        WINDOW_BRIDGE.set(bridge);
    }

    public static WindowBridge window() {
        WindowBridge bridge = WINDOW_BRIDGE.get();
        if (bridge == null) {
            throw new IllegalStateException("Kinetic WindowBridge has not been initialized yet!");
        }
        return bridge;
    }

    public static String getActiveMinecraftVersion() {
        return activeMinecraftVersion;
    }
}
