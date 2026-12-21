package de.cadoculus.occjfx.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeLoaderTest {

    @Test
    void parsesManifestInOrder() {
        List<NativeLoader.Entry> entries = NativeLoader.parse("""
                # comment
                aa11 10 libTKernel.so.8.1

                bb22 20 liboccjfx.so
                """);
        assertEquals(List.of(new NativeLoader.Entry("aa11", 10, "libTKernel.so.8.1"),
                new NativeLoader.Entry("bb22", 20, "liboccjfx.so")), entries);
    }

    @Test
    void rejectsPathsInManifest() {
        assertThrows(IllegalArgumentException.class, () -> NativeLoader.parse("aa 1 ../evil.so"));
        assertThrows(IllegalArgumentException.class, () -> NativeLoader.parse("aa 1 sub\\evil.dll"));
        assertThrows(IllegalArgumentException.class, () -> NativeLoader.parse("aa 1"));
    }

    @Test
    void platformIdMatchesClassifiers() {
        String p = NativeLoader.platform();
        assertTrue(p.matches("(linux|windows|osx)-(x86_64|aarch64)"), p);
    }
}
