package com.ojsystem.server.teacher;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.server.http.ApiException;
import org.junit.jupiter.api.Test;

class JavaSourceTest {

    @Test
    void prefersClassWithFileName() {
        String source = """
                class Helper {
                    public static void main(String[] args) {}
                }
                class Generator {
                    public static void main(String[] args) {}
                }
                """;
        assertEquals("Generator", JavaSource.mainClass("Generator.java", source));
    }

    @Test
    void acceptsSingleEntryClassWithoutFileNameMatch() {
        String source = "public class Foo { public static void main(String[] a) {} }";
        assertEquals("Foo", JavaSource.mainClass("Main.java", source));
    }

    @Test
    void rejectsMultipleEntriesWithoutFileNameMatch() {
        String source = """
                class A { public static void main(String[] a) {} }
                class B { public static void main(String[] a) {} }
                """;
        assertThrows(ApiException.class, () -> JavaSource.mainClass("Main.java", source));
    }

    @Test
    void rejectsSourceWithoutMain() {
        assertFalse(JavaSource.hasMain("public class A { void run() {} }"));
        assertThrows(ApiException.class,
                () -> JavaSource.mainClass("A.java", "public class A {}"));
    }

    @Test
    void detectsPackageDeclaration() {
        assertTrue(JavaSource.hasPackage("package com.example;\npublic class A {}"));
        assertFalse(JavaSource.hasPackage("// package demo;\npublic class A {}"));
    }

    @Test
    void acceptsMainWithVarargs() {
        assertDoesNotThrow(() -> JavaSource.mainClass("A.java",
                "public class A { public static void main(String... args) {} }"));
    }
}
