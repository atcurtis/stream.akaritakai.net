package net.akaritakai.stream.script;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.scheduling.TestDatabase;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import javax.script.ScriptEngine;
import java.util.NoSuchElementException;
import java.util.Set;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptStoreTest {

    @BeforeClass
    public static void db() throws Exception {
        TestDatabase.scheduler();
    }

    @Test
    public void namesAreScriptNamesNotGroup() throws Exception {
        ScriptManager sm = new ScriptManager((ScriptEngine) null);
        sm.saveTask(TaskEntry.builder().group("g1").name("a").code("1").build());
        sm.saveTask(TaskEntry.builder().group("g1").name("b").code("2").build());
        assertEquals(Set.of("a", "b"), sm.getAllTaskNames("g1"));
    }

    @Test
    public void deleteRemovesScript() throws Exception {
        ScriptManager sm = new ScriptManager((ScriptEngine) null);
        sm.saveTask(TaskEntry.builder().group("g2").name("x").code("1").build());
        assertTrue(sm.deleteTask("x", "g2"));
        assertThrows(NoSuchElementException.class, () -> sm.loadTask("x", "g2"));
        assertFalse(sm.deleteTask("x", "g2"));
    }
}
