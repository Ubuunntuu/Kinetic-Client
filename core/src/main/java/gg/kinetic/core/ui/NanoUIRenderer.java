package gg.kinetic.core.ui;

import gg.kinetic.core.ui.shader.DualKawaseBlurPipeline;
import gg.kinetic.core.ui.shader.GlslProgram;
import gg.kinetic.core.ui.theme.DesignTokens;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;

/**
 * Proprietary OpenGL 4.6 Core Profile 2D Vector UI Renderer using instanced
 * Signed Distance Field (SDF) GLSL shaders.
 * Zero texture-aliasing at any resolution, single instanced draw call per frame.
 */
public final class NanoUIRenderer {

    private static final int MAX_INSTANCES = 4096;
    private static final int FLOATS_PER_INSTANCE = 16;

    private static final String SDF_VERT = """
            #version 460 core
            layout(location = 0) in vec4 iRect;        // x, y, width, height
            layout(location = 1) in vec4 iStyle;       // cornerRadius, borderThickness, glowRadius, glassBlurWeight
            layout(location = 2) in vec4 iFillColor;   // rgba
            layout(location = 3) in vec4 iBorderColor; // rgba (also drives outer glow tint)

            uniform vec2 uScreenSize;

            out vec2 vLocalPos;
            out vec2 vHalfSize;
            out vec2 vScreenUv;
            out vec4 vStyle;
            out vec4 vFillColor;
            out vec4 vBorderColor;

            void main() {
                vec2 unitQuad = vec2(gl_VertexID & 1, (gl_VertexID >> 1) & 1);
                float pad = iStyle.z + 2.0; // Expand quad bounding box by glowRadius + 2px AA margin

                vec2 quadOrigin = iRect.xy - vec2(pad);
                vec2 quadSize = iRect.zw + vec2(pad * 2.0);
                vec2 pixelPos = quadOrigin + unitQuad * quadSize;

                vHalfSize = iRect.zw * 0.5;
                vec2 rectCenter = iRect.xy + vHalfSize;
                vLocalPos = pixelPos - rectCenter;

                vScreenUv = vec2(pixelPos.x / uScreenSize.x, 1.0 - (pixelPos.y / uScreenSize.y));
                vStyle = iStyle;
                vFillColor = iFillColor;
                vBorderColor = iBorderColor;

                vec2 ndc = (pixelPos / uScreenSize) * 2.0 - 1.0;
                ndc.y = -ndc.y;
                gl_Position = vec4(ndc, 0.0, 1.0);
            }
            """;

    private static final String SDF_FRAG = """
            #version 460 core
            in vec2 vLocalPos;
            in vec2 vHalfSize;
            in vec2 vScreenUv;
            in vec4 vStyle;
            in vec4 vFillColor;
            in vec4 vBorderColor;

            out vec4 fragColor;

            uniform sampler2D uBlurredBackground;

            float sdRoundedBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + r;
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            void main() {
                float radius = min(vStyle.x, min(vHalfSize.x, vHalfSize.y));
                float borderThickness = vStyle.y;
                float glowRadius = vStyle.z;
                float glassWeight = vStyle.w;

                float dist = sdRoundedBox(vLocalPos, vHalfSize, radius);
                float aa = max(fwidth(dist), 0.65);

                // Interior fill mask
                float fillAlpha = 1.0 - smoothstep(-aa, aa, dist);

                // Sample real-time Dual-Kawase blurred background when glassWeight > 0
                vec3 blurredBg = texture(uBlurredBackground, clamp(vScreenUv, 0.001, 0.999)).rgb;
                vec3 surfaceRgb = mix(vFillColor.rgb, mix(blurredBg, vFillColor.rgb, vFillColor.a), glassWeight);
                float surfaceAlpha = mix(vFillColor.a, max(vFillColor.a, 0.94), glassWeight);

                vec4 color = vec4(surfaceRgb, surfaceAlpha * fillAlpha);

                // 1px Inner crisp border
                if (borderThickness > 0.0) {
                    float innerDist = dist + borderThickness;
                    float borderMask = (1.0 - smoothstep(-aa, aa, dist)) - (1.0 - smoothstep(-aa, aa, innerDist));
                    borderMask = clamp(borderMask, 0.0, 1.0);
                    color.rgb = mix(color.rgb, vBorderColor.rgb, borderMask * vBorderColor.a);
                    color.a = max(color.a, borderMask * vBorderColor.a);
                }

                // Subtle 4px outer glow on active/hovered states
                if (glowRadius > 0.0 && dist > 0.0) {
                    float glowFactor = exp(-dist / max(glowRadius * 0.45, 0.5)) * smoothstep(glowRadius, 0.0, dist);
                    vec4 glowColor = vec4(vBorderColor.rgb, vBorderColor.a * glowFactor * 0.65);
                    color = mix(glowColor, color, color.a);
                }

                if (color.a <= 0.001) {
                    discard;
                }
                fragColor = color;
            }
            """;

    private final GlslProgram sdfProgram;
    private final DualKawaseBlurPipeline blurPipeline;
    private final StbFontAtlas fontAtlas;

    private final int vaoId;
    private final int instanceVboId;
    private final FloatBuffer instanceData;
    private int instanceCount = 0;

    private int frameWidth = 1280;
    private int frameHeight = 720;

    public NanoUIRenderer() {
        this.sdfProgram = new GlslProgram("kinetic_sdf_ui", SDF_VERT, SDF_FRAG);
        this.blurPipeline = new DualKawaseBlurPipeline();
        this.fontAtlas = new StbFontAtlas();
        this.instanceData = BufferUtils.createFloatBuffer(MAX_INSTANCES * FLOATS_PER_INSTANCE);

        this.vaoId = GL30C.glGenVertexArrays();
        this.instanceVboId = GL15C.glGenBuffers();

        GL30C.glBindVertexArray(this.vaoId);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.instanceVboId);
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) instanceData.capacity() * Float.BYTES, GL15C.GL_STREAM_DRAW);

        int stride = FLOATS_PER_INSTANCE * Float.BYTES;
        for (int attr = 0; attr < 4; attr++) {
            GL20C.glEnableVertexAttribArray(attr);
            GL20C.glVertexAttribPointer(attr, 4, GL11C.GL_FLOAT, false, stride, (long) attr * 4 * Float.BYTES);
            GL33C.glVertexAttribDivisor(attr, 1);
        }

        GL30C.glBindVertexArray(0);
    }

    public void beginFrame(int width, int height, float timeSeconds, float normMouseX, float normMouseY) {
        this.frameWidth = Math.max(1, width);
        this.frameHeight = Math.max(1, height);
        this.instanceData.clear();
        this.instanceCount = 0;

        this.blurPipeline.renderAuroraAndBuildBlurPyramid(
                this.frameWidth,
                this.frameHeight,
                timeSeconds,
                normMouseX,
                normMouseY,
                DesignTokens.BLUR_RADIUS_PX
        );
    }

    public void drawGlassCard(float x, float y, float w, float h, float radius, int fillColor, int borderColor, float glowRadius) {
        pushSdfInstance(x, y, w, h, radius, 1.0f, glowRadius, 1.0f, fillColor, borderColor);
    }

    public void drawRoundedRect(float x, float y, float w, float h, float radius, int fillColor) {
        pushSdfInstance(x, y, w, h, radius, 0.0f, 0.0f, 0.0f, fillColor, 0);
    }

    public void drawRoundedRectBorder(float x, float y, float w, float h, float radius, float borderPx, int fillColor, int borderColor, float glowRadius) {
        pushSdfInstance(x, y, w, h, radius, borderPx, glowRadius, 0.0f, fillColor, borderColor);
    }

    public void drawCircle(float centerX, float centerY, float radius, int fillColor, float glowRadius) {
        pushSdfInstance(centerX - radius, centerY - radius, radius * 2.0f, radius * 2.0f, radius, 0.0f, glowRadius, 0.0f, fillColor, fillColor);
    }

    public void drawText(String text, float x, float y, float sizePx, int argbColor) {
        fontAtlas.queueText(text, x, y, sizePx, argbColor);
    }

    public void drawCenteredText(String text, float centerX, float y, float sizePx, int argbColor) {
        float w = fontAtlas.measureTextWidth(text, sizePx);
        fontAtlas.queueText(text, centerX - (w * 0.5f), y, sizePx, argbColor);
    }

    public float measureTextWidth(String text, float sizePx) {
        return fontAtlas.measureTextWidth(text, sizePx);
    }

    private void pushSdfInstance(
            float x, float y, float w, float h,
            float cornerRadius, float borderThickness, float glowRadius, float glassBlurWeight,
            int fillArgb, int borderArgb
    ) {
        if (instanceCount >= MAX_INSTANCES) {
            flushSdfInstances();
        }

        instanceData.put(x).put(y).put(w).put(h);
        instanceData.put(cornerRadius).put(borderThickness).put(glowRadius).put(glassBlurWeight);
        instanceData.put(DesignTokens.red(fillArgb))
                .put(DesignTokens.green(fillArgb))
                .put(DesignTokens.blue(fillArgb))
                .put(DesignTokens.alpha(fillArgb));
        instanceData.put(DesignTokens.red(borderArgb))
                .put(DesignTokens.green(borderArgb))
                .put(DesignTokens.blue(borderArgb))
                .put(DesignTokens.alpha(borderArgb));

        instanceCount++;
    }

    public void flushSdfInstances() {
        if (instanceCount == 0) {
            return;
        }
        instanceData.flip();

        GL11C.glEnable(GL11C.GL_BLEND);
        GL11C.glBlendFunc(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA);

        sdfProgram.bind();
        sdfProgram.setUniform2f("uScreenSize", (float) frameWidth, (float) frameHeight);
        sdfProgram.setUniform1i("uBlurredBackground", 0);

        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, blurPipeline.getBlurredBackgroundTextureId());

        GL30C.glBindVertexArray(this.vaoId);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.instanceVboId);
        GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, 0L, instanceData);

        GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLE_STRIP, 0, 4, instanceCount);

        GL30C.glBindVertexArray(0);
        sdfProgram.unbind();

        instanceData.clear();
        instanceCount = 0;
    }

    public void endFrame() {
        flushSdfInstances();
        fontAtlas.flush(this.frameWidth, this.frameHeight);
    }

    public void destroy() {
        blurPipeline.destroy();
        fontAtlas.destroy();
        sdfProgram.destroy();
        GL15C.glDeleteBuffers(instanceVboId);
        GL30C.glDeleteVertexArrays(vaoId);
    }
}
