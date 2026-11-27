package gg.kinetic.core.ui.menu;

import gg.kinetic.core.bridge.KineticBridge;
import gg.kinetic.core.bridge.WindowBridge;
import gg.kinetic.core.ui.NanoUIRenderer;
import gg.kinetic.core.ui.math.SpringFloat;
import gg.kinetic.core.ui.theme.DesignTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Replaces legacy GuiMainMenu / TitleScreen with Kinetic's ultra-clean dark glassmorphic layout:
 * - Top Bar: Microsoft/Offline Account Switcher pill (top-left), Version & Modloader Profile Selector,
 *   and quick settings + frameless window controls (top-right).
 * - Centerpiece: Sleek typographic Kinetic logo above 3 pill-shaped primary action buttons
 *   (Singleplayer, Multiplayer, Mod Browser) with critically damped spring hover elevation.
 * - Bottom Telemetry Bar: Live FPS, frametime (ms), Java 25 ZGC status, and Right-Shift hint.
 */
public final class KineticMainMenu {

    private static final Logger LOGGER = LoggerFactory.getLogger(KineticMainMenu.class);

    private static final String[] ACCOUNTS = {
            "Ubuunntuu [Microsoft]",
            "KineticDev [Offline]"
    };

    private static final String[] PROFILES = {
            "1.8.9 • Kinetic AZDO (Java 25)",
            "1.21.11 • Fabric + Kinetic Core",
            "1.21.11 • NeoForge + Kinetic Core"
    };

    private int activeAccountIndex = 0;
    private int activeProfileIndex = 0;
    private String activeModalStatus = "Ready • Raw Mouse Input Active";

    private final SpringFloat accountHoverSpring = new SpringFloat(0.0f, 22.0f);
    private final SpringFloat profileHoverSpring = new SpringFloat(0.0f, 22.0f);
    private final SpringFloat settingsHoverSpring = new SpringFloat(0.0f, 22.0f);
    private final SpringFloat fullscreenHoverSpring = new SpringFloat(0.0f, 22.0f);
    private final SpringFloat closeHoverSpring = new SpringFloat(0.0f, 22.0f);

    private final List<PrimaryActionPill> primaryButtons = List.of(
            new PrimaryActionPill("SINGLEPLAYER", "Launch local sandbox & benchmark worlds"),
            new PrimaryActionPill("MULTIPLAYER", "Low-latency direct Netty epoll server browser"),
            new PrimaryActionPill("MOD BROWSER", "55 built-in modules & Fabric/NeoForge profiles")
    );

    private boolean borderlessState = false;
    private float smoothedFps = 1000.0f;

    public void render(NanoUIRenderer ui, int width, int height, float mouseX, float mouseY, float deltaSeconds) {
        if (deltaSeconds > 0.00001f) {
            float instantFps = 1.0f / deltaSeconds;
            smoothedFps += (instantFps - smoothedFps) * Math.clamp(deltaSeconds * 6.0f, 0.01f, 1.0f);
        }

        renderTopBar(ui, width, mouseX, mouseY, deltaSeconds);
        renderCenterpiece(ui, width, height, mouseX, mouseY, deltaSeconds);
        renderBottomTelemetryBar(ui, width, height, deltaSeconds);
    }

    private void renderTopBar(NanoUIRenderer ui, int width, float mouseX, float mouseY, float dt) {
        float topY = 20.0f;
        float pillHeight = 36.0f;

        // 1. Account Switcher Pill (Top-Left)
        String accountLabel = ACCOUNTS[activeAccountIndex];
        float accountWidth = Math.max(210.0f, ui.measureTextWidth(accountLabel, 14.0f) + 46.0f);
        float accountX = 24.0f;
        boolean hoverAccount = isInside(mouseX, mouseY, accountX, topY, accountWidth, pillHeight);
        accountHoverSpring.setTarget(hoverAccount ? 1.0f : 0.0f);
        float accT = accountHoverSpring.update(dt);

        int accFill = DesignTokens.lerpColor(DesignTokens.SURFACE_ELEVATED, DesignTokens.SURFACE_ELEVATED_HOVER, accT);
        int accBorder = DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.BORDER_ACCENT, accT);
        ui.drawGlassCard(accountX, topY - accT * 1.5f, accountWidth, pillHeight, 18.0f, accFill, accBorder, accT * 4.0f);
        ui.drawCircle(accountX + 18.0f, topY + 18.0f - accT * 1.5f, 4.5f, DesignTokens.STATUS_ONLINE, 3.0f);
        ui.drawText(accountLabel, accountX + 32.0f, topY + 10.0f - accT * 1.5f, 14.0f, DesignTokens.TEXT_PRIMARY);

        // 2. Version & Modloader Profile Selector Pill
        String profileLabel = PROFILES[activeProfileIndex];
        float profileWidth = Math.max(255.0f, ui.measureTextWidth(profileLabel, 14.0f) + 36.0f);
        float profileX = accountX + accountWidth + 12.0f;
        boolean hoverProfile = isInside(mouseX, mouseY, profileX, topY, profileWidth, pillHeight);
        profileHoverSpring.setTarget(hoverProfile ? 1.0f : 0.0f);
        float profT = profileHoverSpring.update(dt);

        int profFill = DesignTokens.lerpColor(DesignTokens.SURFACE_ELEVATED, DesignTokens.SURFACE_ELEVATED_HOVER, profT);
        int profBorder = DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.BORDER_ACCENT, profT);
        ui.drawGlassCard(profileX, topY - profT * 1.5f, profileWidth, pillHeight, 18.0f, profFill, profBorder, profT * 4.0f);
        ui.drawCenteredText(profileLabel, profileX + profileWidth * 0.5f, topY + 10.0f - profT * 1.5f, 14.0f, DesignTokens.TEXT_SECONDARY);

        // 3. Top-Right Quick Settings & Frameless Window Controls
        float btnSize = 36.0f;
        float closeX = width - 24.0f - btnSize;
        float fullX = closeX - 10.0f - btnSize;
        float setX = fullX - 10.0f - 96.0f;

        // Settings Pill
        boolean hoverSettings = isInside(mouseX, mouseY, setX, topY, 96.0f, pillHeight);
        settingsHoverSpring.setTarget(hoverSettings ? 1.0f : 0.0f);
        float setT = settingsHoverSpring.update(dt);
        ui.drawGlassCard(setX, topY - setT * 1.5f, 96.0f, pillHeight, 18.0f,
                DesignTokens.lerpColor(DesignTokens.SURFACE_ELEVATED, DesignTokens.SURFACE_ELEVATED_HOVER, setT),
                DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.BORDER_ACCENT, setT),
                setT * 4.0f);
        ui.drawCenteredText("SETTINGS", setX + 48.0f, topY + 10.5f - setT * 1.5f, 13.0f, DesignTokens.TEXT_PRIMARY);

        // Borderless Fullscreen Toggle Button
        boolean hoverFull = isInside(mouseX, mouseY, fullX, topY, btnSize, pillHeight);
        fullscreenHoverSpring.setTarget(hoverFull ? 1.0f : 0.0f);
        float fullT = fullscreenHoverSpring.update(dt);
        ui.drawGlassCard(fullX, topY - fullT * 1.5f, btnSize, pillHeight, 18.0f,
                DesignTokens.lerpColor(DesignTokens.SURFACE_ELEVATED, DesignTokens.SURFACE_ELEVATED_HOVER, fullT),
                DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.BORDER_ACCENT, fullT),
                fullT * 4.0f);
        ui.drawCenteredText("F11", fullX + btnSize * 0.5f, topY + 11.0f - fullT * 1.5f, 12.5f, DesignTokens.TEXT_SECONDARY);

        // Close Button
        boolean hoverClose = isInside(mouseX, mouseY, closeX, topY, btnSize, pillHeight);
        closeHoverSpring.setTarget(hoverClose ? 1.0f : 0.0f);
        float closeT = closeHoverSpring.update(dt);
        int closeBorder = DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.STATUS_DANGER, closeT);
        ui.drawGlassCard(closeX, topY - closeT * 1.5f, btnSize, pillHeight, 18.0f,
                DesignTokens.SURFACE_ELEVATED, closeBorder, closeT * 4.0f);
        ui.drawCenteredText("X", closeX + btnSize * 0.5f, topY + 10.5f - closeT * 1.5f, 13.5f,
                DesignTokens.lerpColor(DesignTokens.TEXT_SECONDARY, DesignTokens.STATUS_DANGER, closeT));
    }

    private void renderCenterpiece(NanoUIRenderer ui, int width, int height, float mouseX, float mouseY, float dt) {
        float centerX = width * 0.5f;
        float cardWidth = 420.0f;
        float cardHeight = 356.0f;
        float cardX = centerX - cardWidth * 0.5f;
        float cardY = height * 0.5f - cardHeight * 0.5f;

        // Main Centerpiece Glass Container (Primary Surface + 18px Dual-Kawase blur + 1px inner border)
        ui.drawGlassCard(cardX, cardY, cardWidth, cardHeight, 24.0f,
                DesignTokens.SURFACE_PRIMARY, DesignTokens.BORDER_SUBTLE, 0.0f);

        // Kinetic Cyan Top Accent Bar
        ui.drawRoundedRectBorder(centerX - 36.0f, cardY + 22.0f, 72.0f, 4.0f, 2.0f, 0.0f,
                DesignTokens.ACCENT_CYAN, DesignTokens.ACCENT_CYAN, 4.0f);

        // Typographic Centerpiece Title
        ui.drawCenteredText("K I N E T I C", centerX, cardY + 42.0f, 34.0f, DesignTokens.TEXT_PRIMARY);
        ui.drawCenteredText("JAVA 25 ZGC  •  OPENGL 4.6 AZDO  •  SUB-MS INPUT", centerX, cardY + 84.0f, 12.5f, DesignTokens.TEXT_SECONDARY);

        // 3 Pill-Shaped Primary Action Buttons
        float btnWidth = 348.0f;
        float btnHeight = 52.0f;
        float btnX = centerX - btnWidth * 0.5f;
        float startY = cardY + 124.0f;
        float spacing = 64.0f;

        for (int i = 0; i < primaryButtons.size(); i++) {
            PrimaryActionPill pill = primaryButtons.get(i);
            float rawY = startY + i * spacing;
            boolean hovered = isInside(mouseX, mouseY, btnX, rawY, btnWidth, btnHeight);
            pill.hoverSpring.setTarget(hovered ? 1.0f : 0.0f);
            float t = pill.hoverSpring.update(dt);

            float elevatedY = rawY - (t * 3.0f);
            int fill = DesignTokens.lerpColor(DesignTokens.SURFACE_ELEVATED, DesignTokens.SURFACE_ELEVATED_HOVER, t);
            int border = DesignTokens.lerpColor(DesignTokens.BORDER_SUBTLE, DesignTokens.ACCENT_CYAN, t);

            // Pill button with 4px outer Kinetic Cyan glow on active/hover state
            ui.drawGlassCard(btnX, elevatedY, btnWidth, btnHeight, 26.0f, fill, border, t * 4.0f);

            int titleColor = DesignTokens.lerpColor(DesignTokens.TEXT_PRIMARY, DesignTokens.ACCENT_CYAN, t * 0.65f);
            ui.drawCenteredText(pill.title, centerX, elevatedY + 10.0f, 16.0f, titleColor);
            ui.drawCenteredText(pill.subtitle, centerX, elevatedY + 30.0f, 11.5f, DesignTokens.TEXT_SECONDARY);
        }

        // Status Feedback Pill Below Centerpiece
        ui.drawCenteredText(activeModalStatus, centerX, cardY + cardHeight + 18.0f, 13.0f, DesignTokens.TEXT_SECONDARY);
    }

    private void renderBottomTelemetryBar(NanoUIRenderer ui, int width, int height, float dt) {
        float barY = height - 42.0f;
        float frameMs = dt * 1000.0f;

        String telemetry = String.format("%.0f FPS  (%.2f ms)   |   Nobara Linux Wayland/X11   |   Generational ZGC",
                smoothedFps, frameMs);
        ui.drawText(telemetry, 24.0f, barY + 8.0f, 13.0f, DesignTokens.TEXT_MONOSPACE);

        String hint = "Press [RIGHT SHIFT] for 55-Module Overlay";
        float hintW = ui.measureTextWidth(hint, 13.0f);
        ui.drawText(hint, width - 24.0f - hintW, barY + 8.0f, 13.0f, DesignTokens.ACCENT_CYAN);
    }

    public void onMouseClick(float mouseX, float mouseY, int button, int screenWidth, int screenHeight) {
        if (button != 0) {
            return;
        }

        float topY = 20.0f;
        float pillHeight = 36.0f;

        // Account Switcher Click
        if (isInside(mouseX, mouseY, 24.0f, topY, 220.0f, pillHeight)) {
            activeAccountIndex = (activeAccountIndex + 1) % ACCOUNTS.length;
            activeModalStatus = "Switched active session to " + ACCOUNTS[activeAccountIndex];
            LOGGER.info("[Kinetic-UI] {}", activeModalStatus);
            return;
        }

        // Profile Switcher Click
        if (isInside(mouseX, mouseY, 256.0f, topY, 275.0f, pillHeight)) {
            activeProfileIndex = (activeProfileIndex + 1) % PROFILES.length;
            activeModalStatus = "Selected profile: " + PROFILES[activeProfileIndex];
            LOGGER.info("[Kinetic-UI] {}", activeModalStatus);
            return;
        }

        // Top-right Window Controls
        float btnSize = 36.0f;
        float closeX = screenWidth - 24.0f - btnSize;
        float fullX = closeX - 10.0f - btnSize;
        float setX = fullX - 10.0f - 96.0f;

        WindowBridge window = KineticBridge.window();
        if (isInside(mouseX, mouseY, closeX, topY, btnSize, pillHeight)) {
            org.lwjgl.glfw.GLFW.glfwSetWindowShouldClose(window.getWindowHandle(), true);
            return;
        }

        if (isInside(mouseX, mouseY, fullX, topY, btnSize, pillHeight)) {
            borderlessState = !borderlessState;
            window.setBorderlessFullscreen(borderlessState);
            activeModalStatus = "Borderless Fullscreen: " + (borderlessState ? "ENABLED" : "WINDOWED");
            return;
        }

        if (isInside(mouseX, mouseY, setX, topY, 96.0f, pillHeight)) {
            activeModalStatus = "Kinetic Engine Settings • OpenGL 4.6 AZDO Persistent Ring Buffer Active";
            return;
        }

        // Primary Centerpiece Pill Buttons
        float centerX = screenWidth * 0.5f;
        float cardHeight = 356.0f;
        float cardY = screenHeight * 0.5f - cardHeight * 0.5f;
        float btnWidth = 348.0f;
        float btnHeight = 52.0f;
        float btnX = centerX - btnWidth * 0.5f;
        float startY = cardY + 124.0f;
        float spacing = 64.0f;

        for (int i = 0; i < primaryButtons.size(); i++) {
            float rawY = startY + i * spacing;
            if (isInside(mouseX, mouseY, btnX, rawY, btnWidth, btnHeight)) {
                PrimaryActionPill pill = primaryButtons.get(i);
                activeModalStatus = "Selected [" + pill.title + "] -> Initializing sub-system...";
                LOGGER.info("[Kinetic-UI] Clicked primary action: {}", pill.title);
                return;
            }
        }
    }

    private static boolean isInside(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx <= (x + w) && my >= y && my <= (y + h);
    }

    private static final class PrimaryActionPill {
        final String title;
        final String subtitle;
        final SpringFloat hoverSpring = new SpringFloat(0.0f, 24.0f);

        PrimaryActionPill(String title, String subtitle) {
            this.title = title;
            this.subtitle = subtitle;
        }
    }
}
