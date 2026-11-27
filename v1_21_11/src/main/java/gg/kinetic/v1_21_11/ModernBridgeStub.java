package gg.kinetic.v1_21_11;

import gg.kinetic.core.bridge.KineticBridge;
import gg.kinetic.core.bridge.WindowBridge;

/**
 * Binds Minecraft 1.21.11+ (native LWJGL 3.3.4 runtime) to the shared KineticBridge API.
 */
public final class ModernBridgeStub {

    private ModernBridgeStub() {
    }

    public static void bindModernRuntime(WindowBridge modernWindowBridge) {
        KineticBridge.registerWindowBridge("1.21.11", modernWindowBridge);
    }
}
