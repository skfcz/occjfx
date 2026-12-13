package de.cadoculus.occjfx.gen.emit;

import org.junit.jupiter.api.Test;
import de.cadoculus.occjfx.gen.parse.CommentCleaner;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NamingTest {

    @Test
    void javaMethodNames() {
        assertEquals("isDone", Binder.javaMethodName("IsDone"));
        assertEquals("xyz", Binder.javaMethodName("XYZ"));
        assertEquals("uvBounds", Binder.javaMethodName("UVBounds"));
        assertEquals("x", Binder.javaMethodName("X"));
        assertEquals("get_type_name", Binder.javaMethodName("get_type_name"));
        assertEquals("default_", Binder.javaMethodName("Default"));   // Java keyword
        assertEquals("close_", Binder.javaMethodName("Close"));       // OccObject.close()
    }

    @Test
    void identifiers() {
        assertEquals("theX", Binder.identifier("theX"));
        assertEquals("int_", Binder.identifier("int"));
        assertEquals("self_", Binder.identifier("self"));
        assertEquals("p1x", Binder.identifier("1x"));
    }

    @Test
    void comments() {
        assertEquals("Creates a point.\nSecond line.", CommentCleaner.clean("//! Creates a point.\n  //! Second line."));
        assertEquals("Doc", CommentCleaner.clean("/** Doc */"));
        assertEquals("&lt;T&gt; *&#47;", DocText.javadoc("<T> */"));
    }
}
