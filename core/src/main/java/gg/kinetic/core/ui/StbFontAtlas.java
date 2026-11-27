package gg.kinetic.core.ui;

import gg.kinetic.core.ui.shader.GlslProgram;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.stb.STBTTAlignedQuad;
import org.lwjgl.stb.STBTTBakedChar;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * High-speed OpenGL 4.6 batched glyph renderer using STB TrueType.
 * Automatically discovers system fonts installed on Nobara Linux (Inter, JetBrains Mono,
 * Cantarell, DejaVu Sans, Liberation Sans) and bakes a 1024x1024 oversampled alpha atlas.
 */
public final class StbFontAtlas {

    private static final Logger LOGGER = LoggerFactory.getLogger(StbFontAtlas.class);

    private static final int ATLAS_WIDTH = 1024;
    private static final int ATLAS_HEIGHT = 1024;
    private static final int FIRST_CHAR = 32;
    private static final int CHAR_COUNT = 96;
    private static final float BASE_FONT_PIXEL_HEIGHT = 36.0f;
    private static final int MAX_GLYPHS_PER_BATCH = 4096;

    private static final String FONT_VERT = """
            #version 460 core
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in vec4 aColor;

            uniform vec2 uScreenSize;

            out vec2 vUv;
            out vec4 vColor;

            void main() {
                vUv = aUv;
                vColor = aColor;
                vec2 ndc = (aPos / uScreenSize) * 2.0 - 1.0;
                ndc.y = -ndc.y;
                gl_Position = vec4(ndc, 0.0, 1.0);
            }
            """;

    private static final String FONT_FRAG = """
            #version 460 core
            in vec2 vUv;
            in vec4 vColor;
            out vec4 fragColor;

            uniform sampler2D uFontAtlas;

            void main() {
                float cov = texture(uFontAtlas, vUv).r;
                float sharpened = smoothstep(0.05, 0.92, cov);
                fragColor = vec4(vColor.rgb, vColor.a * sharpened);
            }
            """;

    private final STBTTBakedChar.Buffer charData;
    private final int textureId;
    private final GlslProgram fontShader;
    private final int vaoId;
    private final int vboId;
    private final FloatBuffer vertexBuffer;
    private int queuedVertices = 0;

    public StbFontAtlas() {
        this.charData = STBTTBakedChar.malloc(CHAR_COUNT);
        this.textureId = GL11C.glGenTextures();
        this.fontShader = new GlslProgram("kinetic_font_batch", FONT_VERT, FONT_FRAG);
        this.vertexBuffer = BufferUtils.createFloatBuffer(MAX_GLYPHS_PER_BATCH * 6 * 8);

        bakeSystemFontAtlas();

        this.vaoId = GL30C.glGenVertexArrays();
        this.vboId = GL15C.glGenBuffers();

        GL30C.glBindVertexArray(this.vaoId);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vboId);
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) this.vertexBuffer.capacity() * Float.BYTES, GL15C.GL_STREAM_DRAW);

        int stride = 8 * Float.BYTES;
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glVertexAttribPointer(0, 2, GL11C.GL_FLOAT, false, stride, 0L);
        GL20C.glEnableVertexAttribArray(1);
        GL20C.glVertexAttribPointer(1, 2, GL11C.GL_FLOAT, false, stride, 2L * Float.BYTES);
        GL20C.glEnableVertexAttribArray(2);
        GL20C.glVertexAttribPointer(2, 4, GL11C.GL_FLOAT, false, stride, 4L * Float.BYTES);

        GL30C.glBindVertexArray(0);
    }

    private void bakeSystemFontAtlas() {
        List<String> candidatePaths = List.of(
                "/usr/share/fonts/inter/Inter-SemiBold.ttf",
                "/usr/share/fonts/rsms-inter-fonts/Inter-Regular.ttf",
                "/usr/share/fonts/abattis-cantarell-fonts/Cantarell-VF.otf",
                "/usr/share/fonts/cantarell/Cantarell-VF.otf",
                "/usr/share/fonts/google-noto-vf/NotoSans[wght].ttf",
                "/usr/share/fonts/google-noto/NotoSans-SemiBold.ttf",
                "/usr/share/fonts/dejavu-sans-fonts/DejaVuSans.ttf",
                "/usr/share/fonts/liberation-sans/LiberationSans-Regular.ttf",
                "/usr/share/fonts/gnu-free/FreeSans.ttf"
        );

        Path resolvedFont = null;
        for (String candidate : candidatePaths) {
            Path p = Path.of(candidate);
            if (Files.isRegularFile(p)) {
                resolvedFont = p;
                break;
            }
        }

        if (resolvedFont == null) {
            try (var stream = Files.walk(Path.of("/usr/share/fonts"), 3)) {
                resolvedFont = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".ttf") || p.toString().endsWith(".otf"))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No system TTF/OTF font found in /usr/share/fonts"));
            } catch (IOException e) {
                throw new RuntimeException("Failed scanning /usr/share/fonts", e);
            }
        }

        try {
            byte[] ttfBytes = Files.readAllBytes(resolvedFont);
            ByteBuffer ttfBuffer = BufferUtils.createByteBuffer(ttfBytes.length);
            ttfBuffer.put(ttfBytes).flip();

            ByteBuffer bitmap = BufferUtils.createByteBuffer(ATLAS_WIDTH * ATLAS_HEIGHT);
            STBTruetype.stbtt_BakeFontBitmap(ttfBuffer, BASE_FONT_PIXEL_HEIGHT, bitmap, ATLAS_WIDTH, ATLAS_HEIGHT, FIRST_CHAR, this.charData);

            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.textureId);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 1);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R8, ATLAS_WIDTH, ATLAS_HEIGHT, 0, GL11C.GL_RED, GL11C.GL_UNSIGNED_BYTE, bitmap);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);

            LOGGER.info("[Kinetic-Typography] Baked 1024x1024 glyph atlas from '{}'", resolvedFont);
        } catch (IOException e) {
            throw new RuntimeException("Failed baking font atlas", e);
        }
    }

    public void queueText(String text, float x, float y, float pixelSize, int argbColor) {
        if (text == null || text.isEmpty()) {
            return;
        }
        float scale = pixelSize / BASE_FONT_PIXEL_HEIGHT;
        float a = ((argbColor >>> 24) & 0xFF) / 255.0f;
        float r = ((argbColor >>> 16) & 0xFF) / 255.0f;
        float g = ((argbColor >>> 8) & 0xFF) / 255.0f;
        float b = (argbColor & 0xFF) / 255.0f;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer xpos = stack.floats(0.0f);
            FloatBuffer ypos = stack.floats(0.0f);
            STBTTAlignedQuad quad = STBTTAlignedQuad.malloc(stack);

            float baselineY = y + pixelSize * 0.78f;

            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c < FIRST_CHAR || c >= FIRST_CHAR + CHAR_COUNT) {
                    continue;
                }
                if (queuedVertices + 6 >= MAX_GLYPHS_PER_BATCH * 6) {
                    break;
                }

                STBTruetype.stbtt_GetBakedQuad(this.charData, ATLAS_WIDTH, ATLAS_HEIGHT, c - FIRST_CHAR, xpos, ypos, quad, true);

                float x0 = x + quad.x0() * scale;
                float y0 = baselineY + quad.y0() * scale;
                float x1 = x + quad.x1() * scale;
                float y1 = baselineY + quad.y1() * scale;

                float s0 = quad.s0();
                float t0 = quad.t0();
                float s1 = quad.s1();
                float t1 = quad.t1();

                putVertex(x0, y0, s0, t0, r, g, b, a);
                putVertex(x1, y0, s1, t0, r, g, b, a);
                putVertex(x1, y1, s1, t1, r, g, b, a);

                putVertex(x0, y0, s0, t0, r, g, b, a);
                putVertex(x1, y1, s1, t1, r, g, b, a);
                putVertex(x0, y1, s0, t1, r, g, b, a);
            }
        }
    }

    public float measureTextWidth(String text, float pixelSize) {
        if (text == null || text.isEmpty()) {
            return 0.0f;
        }
        float scale = pixelSize / BASE_FONT_PIXEL_HEIGHT;
        float width = 0.0f;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= FIRST_CHAR && c < FIRST_CHAR + CHAR_COUNT) {
                width += this.charData.get(c - FIRST_CHAR).xadvance() * scale;
            }
        }
        return width;
    }

    private void putVertex(float x, float y, float u, float v, float r, float g, float b, float a) {
        vertexBuffer.put(x).put(y).put(u).put(v).put(r).put(g).put(b).put(a);
        queuedVertices++;
    }

    public void flush(int screenWidth, int screenHeight) {
        if (queuedVertices == 0) {
            return;
        }
        vertexBuffer.flip();

        GL11C.glEnable(GL11C.GL_BLEND);
        GL11C.glBlendFunc(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA);

        fontShader.bind();
        fontShader.setUniform2f("uScreenSize", (float) screenWidth, (float) screenHeight);
        fontShader.setUniform1i("uFontAtlas", 0);

        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.textureId);

        GL30C.glBindVertexArray(this.vaoId);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vboId);
        GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, 0L, vertexBuffer);

        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, queuedVertices);

        GL30C.glBindVertexArray(0);
        fontShader.unbind();

        vertexBuffer.clear();
        queuedVertices = 0;
    }

    public void destroy() {
        this.charData.free();
        GL11C.glDeleteTextures(this.textureId);
        GL15C.glDeleteBuffers(this.vboId);
        GL30C.glDeleteVertexArrays(this.vaoId);
        this.fontShader.destroy();
    }
}
