package gg.kinetic.core.bridge;

/**
 * Version-agnostic LWJGL 3.3.4 GLFW & OpenGL 4.6 Core Profile window bridge.
 */
public interface WindowBridge {

    void createDisplay(String title, int width, int height, boolean borderlessFullscreen);

    void pollEventsImmediate();

    void swapBuffersWithFenceSync();

    void setBorderlessFullscreen(boolean enabled);

    void setCursorGrabbed(boolean grabbed);

    boolean shouldClose();

    long getWindowHandle();

    int getFramebufferWidth();

    int getFramebufferHeight();

    float getContentScaleX();

    float getContentScaleY();

    double getLastFrameTimeMs();

    void destroy();
}
