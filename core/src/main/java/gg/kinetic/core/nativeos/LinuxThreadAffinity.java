package gg.kinetic.core.nativeos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * Uses Java 25 Foreign Function & Memory API (Project Panama) to invoke glibc's
 * pthread_self() and pthread_setaffinity_np() on Nobara Linux, pinning the
 * Render Thread to a dedicated physical performance core.
 */
public final class LinuxThreadAffinity {

    private static final Logger LOGGER = LoggerFactory.getLogger(LinuxThreadAffinity.class);
    private static final int CPU_SETSIZE_BYTES = 128; // 1024 bits (standard glibc cpu_set_t size)

    private static final MethodHandle PTHREAD_SELF;
    private static final MethodHandle PTHREAD_SETAFFINITY_NP;
    private static final MethodHandle SCHED_GETCPU;
    private static final boolean SUPPORTED;

    static {
        MethodHandle selfHandle = null;
        MethodHandle affinityHandle = null;
        MethodHandle getCpuHandle = null;
        boolean ok = false;

        String osName = System.getProperty("os.name", "").toLowerCase();
        if (osName.contains("linux")) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup stdlib = linker.defaultLookup();

                MemorySegment pthreadSelfSym = stdlib.find("pthread_self").orElseThrow();
                MemorySegment setAffinitySym = stdlib.find("pthread_setaffinity_np").orElseThrow();
                MemorySegment getCpuSym = stdlib.find("sched_getcpu").orElse(null);

                selfHandle = linker.downcallHandle(
                        pthreadSelfSym,
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG)
                );

                affinityHandle = linker.downcallHandle(
                        setAffinitySym,
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_LONG,
                                ValueLayout.JAVA_LONG,
                                ValueLayout.ADDRESS
                        )
                );

                if (getCpuSym != null) {
                    getCpuHandle = linker.downcallHandle(
                            getCpuSym,
                            FunctionDescriptor.of(ValueLayout.JAVA_INT)
                    );
                }
                ok = true;
            } catch (Throwable t) {
                LOGGER.warn("[Kinetic-Native] Failed to bind Linux pthread FFI handles: {}", t.getMessage());
            }
        }

        PTHREAD_SELF = selfHandle;
        PTHREAD_SETAFFINITY_NP = affinityHandle;
        SCHED_GETCPU = getCpuHandle;
        SUPPORTED = ok;
    }

    private LinuxThreadAffinity() {
    }

    public static boolean pinCurrentThreadToCores(int... coreIds) {
        if (!SUPPORTED || coreIds == null || coreIds.length == 0) {
            return false;
        }

        int maxProcessors = Runtime.getRuntime().availableProcessors();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment cpuSet = arena.allocate(CPU_SETSIZE_BYTES, 8L);
            cpuSet.fill((byte) 0);

            for (int core : coreIds) {
                if (core >= 0 && core < maxProcessors && core < (CPU_SETSIZE_BYTES * 8)) {
                    int byteIndex = core / 8;
                    int bitMask = 1 << (core % 8);
                    byte current = cpuSet.get(ValueLayout.JAVA_BYTE, byteIndex);
                    cpuSet.set(ValueLayout.JAVA_BYTE, byteIndex, (byte) (current | bitMask));
                }
            }

            long pthreadId = (long) PTHREAD_SELF.invokeExact();
            int result = (int) PTHREAD_SETAFFINITY_NP.invokeExact(pthreadId, (long) CPU_SETSIZE_BYTES, cpuSet);

            if (result == 0) {
                int currentCpu = getCurrentCpuCore();
                LOGGER.info("[Kinetic-Native] Pinned thread '{}' (pthread={}) to CPU mask -> active on Core #{}",
                        Thread.currentThread().getName(), pthreadId, currentCpu);
                return true;
            } else {
                LOGGER.warn("[Kinetic-Native] pthread_setaffinity_np returned error code: {}", result);
                return false;
            }
        } catch (Throwable t) {
            LOGGER.warn("[Kinetic-Native] Error pinning thread affinity: {}", t.getMessage());
            return false;
        }
    }

    public static int getCurrentCpuCore() {
        if (!SUPPORTED || SCHED_GETCPU == null) {
            return -1;
        }
        try {
            return (int) SCHED_GETCPU.invokeExact();
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
