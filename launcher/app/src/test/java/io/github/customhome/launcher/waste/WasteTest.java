package io.github.customhome.launcher.waste;

import org.junit.Test;

import java.util.List;
import static org.junit.Assert.assertEquals;

public class WasteTest {
    @Test
    public void readsPickupsFromTheCalendar() {
        List<Waste.Pickup> pickups = Waste.parse("BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART;VALUE=DATE:20261110\n"
                + "SUMMARY:Biotonne\nEND:VEVENT\nBEGIN:VEVENT\nSUMMARY:No date\nEND:VEVENT\nEND:VCALENDAR");
        assertEquals(1, pickups.size());
        assertEquals("Biotonne", pickups.get(0).bin);
        assertEquals("20261110", pickups.get(0).day);
    }

    @Test
    public void shortensBinNames() {
        assertEquals("Restmüll", Waste.shortName("Restmülltonne"));
        assertEquals("Gelber Sack", Waste.shortName("Gelber Sack"));
    }
}
