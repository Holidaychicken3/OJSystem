package com.ojsystem.client.student;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Java 模板合法性与插入行为。 */
class JavaTemplateTest {

    @Test
    void templateIsAValidSkeleton() {
        assertTrue(JavaTemplate.TEMPLATE.contains("import java.util.*;"));
        assertTrue(JavaTemplate.TEMPLATE.contains("public class Main"));
        assertTrue(JavaTemplate.TEMPLATE.contains("public static void main"));
    }

    @Test
    void insertsAtCaretWithoutClearingExistingCode() {
        String existing = "// header\nclass A {}\n";
        String result = JavaTemplate.insert(existing, 0, "// template\n");
        assertTrue(result.startsWith("// template\n// header"));
        assertTrue(result.contains("class A {}"));
    }

    @Test
    void caretIsClampedToBounds() {
        assertEquals("abc", JavaTemplate.insert("abc", 99, ""));
        assertEquals("Xabc", JavaTemplate.insert("abc", -3, "X"));
    }
}
