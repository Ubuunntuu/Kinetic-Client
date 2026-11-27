package gg.kinetic.core.ui.shader;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.lwjgl.opengl.GL20C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Zero-allocation OpenGL 4.6 Core Profile GLSL shader program wrapper with fastutil uniform caching.
 */
public final class GlslProgram {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlslProgram.class);

    private final int programId;
    private final Object2IntOpenHashMap<String> uniformLocationCache = new Object2IntOpenHashMap<>();

    public GlslProgram(String debugName, String vertexSource, String fragmentSource) {
        uniformLocationCache.defaultReturnValue(-2);

        int vertId = compileStage(debugName + ".vert", GL20C.GL_VERTEX_SHADER, vertexSource);
        int fragId = compileStage(debugName + ".frag", GL20C.GL_FRAGMENT_SHADER, fragmentSource);

        this.programId = GL20C.glCreateProgram();
        GL20C.glAttachShader(this.programId, vertId);
        GL20C.glAttachShader(this.programId, fragId);
        GL20C.glLinkProgram(this.programId);

        if (GL20C.glGetProgrami(this.programId, GL20C.GL_LINK_STATUS) == GL20C.GL_FALSE) {
            String log = GL20C.glGetProgramInfoLog(this.programId);
            throw new IllegalStateException("Failed to link GLSL 460 program [" + debugName + "]:\n" + log);
        }

        GL20C.glDetachShader(this.programId, vertId);
        GL20C.glDetachShader(this.programId, fragId);
        GL20C.glDeleteShader(vertId);
        GL20C.glDeleteShader(fragId);
        LOGGER.info("[Kinetic-Shader] Linked OpenGL 4.6 GLSL program '{}' (ID={})", debugName, this.programId);
    }

    private int compileStage(String stageName, int type, String source) {
        int shaderId = GL20C.glCreateShader(type);
        GL20C.glShaderSource(shaderId, source);
        GL20C.glCompileShader(shaderId);

        if (GL20C.glGetShaderi(shaderId, GL20C.GL_COMPILE_STATUS) == GL20C.GL_FALSE) {
            String log = GL20C.glGetShaderInfoLog(shaderId);
            throw new IllegalStateException("Failed to compile GLSL 460 stage [" + stageName + "]:\n" + log);
        }
        return shaderId;
    }

    public void bind() {
        GL20C.glUseProgram(this.programId);
    }

    public void unbind() {
        GL20C.glUseProgram(0);
    }

    public int getUniformLocation(String name) {
        int loc = uniformLocationCache.getInt(name);
        if (loc == -2) {
            loc = GL20C.glGetUniformLocation(this.programId, name);
            uniformLocationCache.put(name, loc);
        }
        return loc;
    }

    public void setUniform1i(String name, int v) {
        int loc = getUniformLocation(name);
        if (loc >= 0) {
            GL20C.glUniform1i(loc, v);
        }
    }

    public void setUniform1f(String name, float v) {
        int loc = getUniformLocation(name);
        if (loc >= 0) {
            GL20C.glUniform1f(loc, v);
        }
    }

    public void setUniform2f(String name, float x, float y) {
        int loc = getUniformLocation(name);
        if (loc >= 0) {
            GL20C.glUniform2f(loc, x, y);
        }
    }

    public void destroy() {
        GL20C.glDeleteProgram(this.programId);
    }
}
