package io.github.customhome.launcher.homeassistant;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class VacuumCardTest {
    private static final String[] LIST = {"4001|Dust box missing", "4012|Stuck"};

    @Test
    public void errorCodeInWords() {
        assertEquals("Stuck", VacuumCard.textFor(4012, LIST));
        assertEquals("", VacuumCard.textFor(401, LIST));
        assertEquals("", VacuumCard.textFor(9999, LIST));
    }
}
