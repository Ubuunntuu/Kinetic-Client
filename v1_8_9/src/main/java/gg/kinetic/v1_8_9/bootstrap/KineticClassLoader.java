package gg.kinetic.v1_8_9.bootstrap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replaces legacy 1.8.9 LaunchWrapper with a Java 25 (Classfile version 69) ASM 9.7.1
 * transforming classloader. Redirects legacy LWJGL 2 Display, Mouse, and Keyboard calls
 * directly to Kinetic's zero-overhead LWJGL 3.3.4 bridge.
 */
public final class KineticClassLoader extends URLClassLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(KineticClassLoader.class);

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private static final Map<String, String> LWJGL2_TO_KINETIC_REMAP = Map.of(
            "org/lwjgl/opengl/Display", "gg/kinetic/v1_8_9/lwjgl3/Lwjgl3WindowBridge$DisplayShim",
            "org/lwjgl/input/Mouse", "gg/kinetic/v1_8_9/lwjgl3/RawMouseInputHook$MouseShim",
            "org/lwjgl/input/Keyboard", "gg/kinetic/v1_8_9/lwjgl3/RawMouseInputHook$KeyboardShim"
    );

    private final Map<String, Class<?>> transformedCache = new ConcurrentHashMap<>(4096);

    public KineticClassLoader(URL[] urls, ClassLoader parent) {
        super("Kinetic-J25-ClassLoader", urls, parent);
    }

    @Override
    public void addURL(URL url) {
        super.addURL(url);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }

            if (isParentDelegated(name)) {
                return super.loadClass(name, resolve);
            }

            Class<?> cached = transformedCache.get(name);
            if (cached != null) {
                return cached;
            }

            try {
                byte[] rawBytes = readClassBytes(name);
                if (rawBytes != null) {
                    byte[] transformed = transformBytecode(name, rawBytes);
                    Class<?> defined = defineClass(name, transformed, 0, transformed.length);
                    transformedCache.put(name, defined);
                    if (resolve) {
                        resolveClass(defined);
                    }
                    return defined;
                }
            } catch (IOException e) {
                LOGGER.error("[Kinetic-ClassLoader] Failed transforming {}: {}", name, e.getMessage());
            }

            return super.loadClass(name, resolve);
        }
    }

    private boolean isParentDelegated(String name) {
        return name.startsWith("java.")
                || name.startsWith("jdk.")
                || name.startsWith("javax.")
                || name.startsWith("sun.")
                || name.startsWith("org.objectweb.asm.")
                || name.startsWith("org.slf4j.")
                || name.startsWith("org.joml.")
                || name.startsWith("gg.kinetic.core.")
                || name.startsWith("gg.kinetic.v1_8_9.lwjgl3.")
                || (name.startsWith("org.lwjgl.")
                    && !name.equals("org.lwjgl.opengl.Display")
                    && !name.startsWith("org.lwjgl.input."));
    }

    private byte[] readClassBytes(String binaryName) throws IOException {
        String resourcePath = binaryName.replace('.', '/') + ".class";
        try (InputStream is = getResourceAsStream(resourcePath)) {
            if (is == null) {
                return null;
            }
            return is.readAllBytes();
        }
    }

    private byte[] transformBytecode(String className, byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);

        Remapper lwjglRemapper = new Remapper() {
            @Override
            public String map(String internalName) {
                return LWJGL2_TO_KINETIC_REMAP.getOrDefault(internalName, internalName);
            }
        };

        ClassVisitor visitor = new ClassRemapper(new Java25CompatibilityVisitor(writer, className), lwjglRemapper);
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class Java25CompatibilityVisitor extends ClassVisitor {
        private final String className;

        Java25CompatibilityVisitor(ClassVisitor cv, String className) {
            super(Opcodes.ASM9, cv);
            this.className = className;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitTypeInsn(int opcode, String type) {
                    if (opcode == Opcodes.CHECKCAST && "java/net/URLClassLoader".equals(type)) {
                        LOGGER.debug("[Kinetic-ASM] Stripped legacy URLClassLoader CHECKCAST in {}", className);
                        super.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/ClassLoader");
                        return;
                    }
                    super.visitTypeInsn(opcode, type);
                }
            };
        }
    }
}
