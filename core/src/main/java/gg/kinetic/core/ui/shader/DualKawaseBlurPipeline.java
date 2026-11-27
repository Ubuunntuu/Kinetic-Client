package gg.kinetic.core.ui.shader;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Hardware-accelerated Dual-Kawase Gaussian Blur pipeline (Radius: 18px) and procedural
 * low-GPU-usage Aurora/Grid background shader that reacts to mouse parallax.
 */
public final class DualKawaseBlurPipeline {

    private static final String FULLSCREEN_VERT = """
            #version 460 core
            out vec2 vUv;
            void main() {
                vec2 pos = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                vUv = pos;
                gl_Position = vec4(pos * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private static final String AURORA_GRID_FRAG = """
            #version 460 core
            in vec2 vUv;
            out vec4 fragColor;

            uniform vec2 uResolution;
            uniform float uTime;
            uniform vec2 uMouseParallax;

            float hash(vec2 p) {
                return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
            }

            float noise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                vec2 u = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i + vec2(0.0, 0.0)), hash(i + vec2(1.0, 0.0)), u.x),
                           mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x), u.y);
            }

            void main() {
                vec2 aspect = vec2(uResolution.x / max(uResolution.y, 1.0), 1.0);
                vec2 uv = (vUv - 0.5) * aspect;
                vec2 parallaxUv = uv + (uMouseParallax * 0.035);

                // Base dark obsidian surface (#0C0C10)
                vec3 baseColor = vec3(12.0 / 255.0, 12.0 / 255.0, 16.0 / 255.0);

                // Subtle architectural perspective grid
                vec2 gridCoord = parallaxUv * 18.0;
                vec2 gridLine = abs(fract(gridCoord - 0.5) - 0.5) / fwidth(gridCoord);
                float lineAlpha = 1.0 - min(min(gridLine.x, gridLine.y), 1.0);
                float radialMask = smoothstep(1.15, 0.1, length(uv));
                vec3 gridContribution = vec3(0.0, 0.94, 1.0) * (lineAlpha * 0.045 * radialMask);

                // Procedural Dual-Wave Kinetic Cyan / Deep Violet Aurora Ribbons
                float n1 = noise(parallaxUv * 2.2 + vec2(uTime * 0.12, -uTime * 0.08));
                float n2 = noise(parallaxUv * 3.8 - vec2(uTime * 0.09, uTime * 0.14));
                float ribbon1 = smoothstep(0.45, 0.0, abs(parallaxUv.y + (n1 - 0.5) * 0.55));
                float ribbon2 = smoothstep(0.55, 0.0, abs(parallaxUv.x * 0.6 - parallaxUv.y + (n2 - 0.5) * 0.65));

                vec3 kineticCyan = vec3(0.0, 0.941, 1.0);
                vec3 deepIndigo = vec3(0.18, 0.12, 0.48);

                vec3 aurora = kineticCyan * (ribbon1 * 0.13 * radialMask)
                            + deepIndigo * (ribbon2 * 0.16 * radialMask);

                vec3 finalRgb = baseColor + gridContribution + aurora;
                fragColor = vec4(finalRgb, 1.0);
            }
            """;

    private static final String KAWASE_DOWN_FRAG = """
            #version 460 core
            in vec2 vUv;
            out vec4 fragColor;

            uniform sampler2D uTexture;
            uniform vec2 uHalfPixel;
            uniform float uOffset;

            void main() {
                vec2 d = uHalfPixel * uOffset;
                vec4 sum = texture(uTexture, vUv) * 4.0;
                sum += texture(uTexture, vUv - d);
                sum += texture(uTexture, vUv + d);
                sum += texture(uTexture, vUv + vec2(d.x, -d.y));
                sum += texture(uTexture, vUv - vec2(d.x, -d.y));
                fragColor = sum * 0.125;
            }
            """;

    private static final String KAWASE_UP_FRAG = """
            #version 460 core
            in vec2 vUv;
            out vec4 fragColor;

            uniform sampler2D uTexture;
            uniform vec2 uHalfPixel;
            uniform float uOffset;

            void main() {
                vec2 d = uHalfPixel * uOffset;
                vec4 sum = texture(uTexture, vUv + vec2(-d.x * 2.0, 0.0));
                sum += texture(uTexture, vUv + vec2(-d.x, d.y)) * 2.0;
                sum += texture(uTexture, vUv + vec2(0.0, d.y * 2.0));
                sum += texture(uTexture, vUv + vec2(d.x, d.y)) * 2.0;
                sum += texture(uTexture, vUv + vec2(d.x * 2.0, 0.0));
                sum += texture(uTexture, vUv + vec2(d.x, -d.y)) * 2.0;
                sum += texture(uTexture, vUv + vec2(0.0, -d.y * 2.0));
                sum += texture(uTexture, vUv + vec2(-d.x, -d.y)) * 2.0;
                fragColor = sum / 12.0;
            }
            """;

    private final GlslProgram auroraProgram;
    private final GlslProgram downsampleProgram;
    private final GlslProgram upsampleProgram;
    private final int emptyVao;

    private static final int MIP_LEVELS = 3;
    private final int[] fboIds = new int[MIP_LEVELS];
    private final int[] texIds = new int[MIP_LEVELS];
    private final int[] levelWidths = new int[MIP_LEVELS];
    private final int[] levelHeights = new int[MIP_LEVELS];

    private int currentWidth = -1;
    private int currentHeight = -1;

    public DualKawaseBlurPipeline() {
        this.auroraProgram = new GlslProgram("kinetic_aurora_grid", FULLSCREEN_VERT, AURORA_GRID_FRAG);
        this.downsampleProgram = new GlslProgram("kawase_down", FULLSCREEN_VERT, KAWASE_DOWN_FRAG);
        this.upsampleProgram = new GlslProgram("kawase_up", FULLSCREEN_VERT, KAWASE_UP_FRAG);
        this.emptyVao = GL30C.glGenVertexArrays();
    }

    private void ensureFramebufferChain(int width, int height) {
        if (width == this.currentWidth && height == this.currentHeight && fboIds[0] != 0) {
            return;
        }
        destroyFramebuffers();

        this.currentWidth = Math.max(16, width);
        this.currentHeight = Math.max(16, height);

        int w = this.currentWidth;
        int h = this.currentHeight;

        for (int i = 0; i < MIP_LEVELS; i++) {
            levelWidths[i] = Math.max(4, w >> i);
            levelHeights[i] = Math.max(4, h >> i);

            fboIds[i] = GL30C.glGenFramebuffers();
            texIds[i] = GL11C.glGenTextures();

            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texIds[i]);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, levelWidths[i], levelHeights[i], 0,
                    GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);

            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fboIds[i]);
            GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, texIds[i], 0);
        }

        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, 0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
    }

    /**
     * Renders the procedural Aurora/Grid background and executes a Dual-Kawase blur pyramid
     * (Radius 18px) for glassmorphic cards.
     */
    public void renderAuroraAndBuildBlurPyramid(int width, int height, float timeSeconds, float normMouseX, float normMouseY, float blurRadiusPx) {
        ensureFramebufferChain(width, height);

        GL30C.glBindVertexArray(this.emptyVao);
        GL11C.glDisable(GL11C.GL_DEPTH_TEST);
        GL11C.glDisable(GL11C.GL_BLEND);

        // 1. Render sharp Aurora & Grid to FBO[0] and default backbuffer simultaneously
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fboIds[0]);
        GL11C.glViewport(0, 0, levelWidths[0], levelHeights[0]);
        auroraProgram.bind();
        auroraProgram.setUniform2f("uResolution", (float) width, (float) height);
        auroraProgram.setUniform1f("uTime", timeSeconds);
        auroraProgram.setUniform2f("uMouseParallax", normMouseX, normMouseY);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);

        // Blit crisp background directly to screen backbuffer
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, fboIds[0]);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, 0);
        GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);

        // 2. Dual-Kawase Downsample Passes (0 -> 1 -> 2)
        float offset = Math.max(1.0f, blurRadiusPx / 9.0f);
        downsampleProgram.bind();
        downsampleProgram.setUniform1i("uTexture", 0);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);

        for (int i = 0; i < MIP_LEVELS - 1; i++) {
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fboIds[i + 1]);
            GL11C.glViewport(0, 0, levelWidths[i + 1], levelHeights[i + 1]);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texIds[i]);
            downsampleProgram.setUniform2f("uHalfPixel", 0.5f / levelWidths[i], 0.5f / levelHeights[i]);
            downsampleProgram.setUniform1f("uOffset", offset);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        }

        // 3. Dual-Kawase Upsample Passes (2 -> 1 -> 0)
        upsampleProgram.bind();
        upsampleProgram.setUniform1i("uTexture", 0);
        for (int i = MIP_LEVELS - 1; i > 0; i--) {
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fboIds[i - 1]);
            GL11C.glViewport(0, 0, levelWidths[i - 1], levelHeights[i - 1]);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texIds[i]);
            upsampleProgram.setUniform2f("uHalfPixel", 0.5f / levelWidths[i], 0.5f / levelHeights[i]);
            upsampleProgram.setUniform1f("uOffset", offset);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        }

        // Restore main framebuffer viewport
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, 0);
        GL11C.glViewport(0, 0, width, height);
        GL30C.glBindVertexArray(0);
    }

    public int getBlurredBackgroundTextureId() {
        return texIds[0];
    }

    private void destroyFramebuffers() {
        for (int i = 0; i < MIP_LEVELS; i++) {
            if (fboIds[i] != 0) {
                GL30C.glDeleteFramebuffers(fboIds[i]);
                fboIds[i] = 0;
            }
            if (texIds[i] != 0) {
                GL11C.glDeleteTextures(texIds[i]);
                texIds[i] = 0;
            }
        }
    }

    public void destroy() {
        destroyFramebuffers();
        auroraProgram.destroy();
        downsampleProgram.destroy();
        upsampleProgram.destroy();
        GL30C.glDeleteVertexArrays(emptyVao);
    }
}
