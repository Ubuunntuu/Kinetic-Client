package gg.kinetic.core.ui.theme;

/**
 * Strict Visual Design Tokens for Kinetic Client.
 * Ultra-minimalist dark glassmorphism inspired by Linear, Raycast, and macOS Sequoia.
 */
public final class DesignTokens {

    private DesignTokens() {
    }

    // Primary Surface: rgba(12, 12, 16, 0.78)
    public static final int SURFACE_PRIMARY = rgba(12, 12, 16, 0.78f);

    // Elevated Card Surface: rgba(22, 22, 28, 0.85)
    public static final int SURFACE_ELEVATED = rgba(22, 22, 28, 0.85f);

    // Hovered Elevated Card Surface: rgba(30, 30, 38, 0.92)
    public static final int SURFACE_ELEVATED_HOVER = rgba(30, 30, 38, 0.92f);

    // 1px Inner Border: rgba(255, 255, 255, 0.07)
    public static final int BORDER_SUBTLE = rgba(255, 255, 255, 0.07f);

    // Active / Hovered Border: rgba(0, 240, 255, 0.45)
    public static final int BORDER_ACCENT = rgba(0, 240, 255, 0.45f);

    // Accent Color: Pure Kinetic Cyan (#00F0FF)
    public static final int ACCENT_CYAN = 0xFF00F0FF;

    // Accent Glow (4px outer glow): rgba(0, 240, 255, 0.35)
    public static final int ACCENT_CYAN_GLOW = rgba(0, 240, 255, 0.35f);

    // Monochrome White Accent (#FFFFFF)
    public static final int ACCENT_WHITE = 0xFFFFFFFF;

    // Text Hierarchy
    public static final int TEXT_PRIMARY = 0xFFF4F4F6;   // #F4F4F6 (Inter SemiBold)
    public static final int TEXT_SECONDARY = 0xFF9CA3AF; // #9CA3AF (Inter Regular)
    public static final int TEXT_MONOSPACE = 0xFFE5E7EB; // #E5E7EB (JetBrains Mono)

    // Status Tokens
    public static final int STATUS_ONLINE = 0xFF10B981;
    public static final int STATUS_DANGER = 0xFFEF4444;

    // Dual-Kawase Blur Radius
    public static final float BLUR_RADIUS_PX = 18.0f;

    public static int rgba(int r, int g, int b, float a) {
        int alpha = Math.clamp(Math.round(a * 255.0f), 0, 255);
        return (alpha << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    public static int withAlpha(int argb, float alphaMultiplier) {
        int baseAlpha = (argb >>> 24) & 0xFF;
        int scaledAlpha = Math.clamp(Math.round(baseAlpha * alphaMultiplier), 0, 255);
        return (scaledAlpha << 24) | (argb & 0x00FFFFFF);
    }

    public static int lerpColor(int colorA, int colorB, float t) {
        float clamped = Math.clamp(t, 0.0f, 1.0f);
        int a1 = (colorA >>> 24) & 0xFF;
        int r1 = (colorA >>> 16) & 0xFF;
        int g1 = (colorA >>> 8) & 0xFF;
        int b1 = colorA & 0xFF;

        int a2 = (colorB >>> 24) & 0xFF;
        int r2 = (colorB >>> 16) & 0xFF;
        int g2 = (colorB >>> 8) & 0xFF;
        int b2 = colorB & 0xFF;

        int a = Math.round(a1 + (a2 - a1) * clamped);
        int r = Math.round(r1 + (r2 - r1) * clamped);
        int g = Math.round(g1 + (g2 - g1) * clamped);
        int b = Math.round(b1 + (b2 - b1) * clamped);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static float red(int argb) {
        return ((argb >>> 16) & 0xFF) / 255.0f;
    }

    public static float green(int argb) {
        return ((argb >>> 8) & 0xFF) / 255.0f;
    }

    public static float blue(int argb) {
        return (argb & 0xFF) / 255.0f;
    }

    public static float alpha(int argb) {
        return ((argb >>> 24) & 0xFF) / 255.0f;
    }
}
