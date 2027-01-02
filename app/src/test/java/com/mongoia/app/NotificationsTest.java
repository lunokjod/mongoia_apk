package com.mongoia.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The list of active notifications is cleaned of what the shade does not show twice. */
public class NotificationsTest {

    private static PhoneTools.Notif n(String group, boolean summary, String app, String title, String text) {
        return new PhoneTools.Notif(group, summary, app, title, text);
    }

    private static List<String> lines(List<PhoneTools.Notif> in) {
        List<String> out = new ArrayList<>();
        for (PhoneTools.Notif x : PhoneTools.tidyNotifications(in)) out.add(x.line());
        return out;
    }

    @Test
    public void groupSummaryIsDroppedWhenItsChildrenAreThere() {
        List<PhoneTools.Notif> in = Arrays.asList(
                n("g1", true, "Gmail", "Buy Me a Coffee", "We've updated our policies"),
                n("g1", false, "Gmail", "Buy Me a Coffee", "We've updated our policies"),
                n("", false, "Telegram", "Anna", "hola"));
        assertEquals(Arrays.asList(
                "- [Gmail] Buy Me a Coffee: We've updated our policies",
                "- [Telegram] Anna: hola"), lines(in));
    }

    @Test
    public void summaryAloneIsKept() {
        List<PhoneTools.Notif> in = Arrays.asList(
                n("g1", true, "WhatsApp", "3 missatges", "del grup"));
        assertEquals(Arrays.asList("- [WhatsApp] 3 missatges: del grup"), lines(in));
    }

    @Test
    public void emptyAndRepeatedLinesAreCleaned() {
        List<PhoneTools.Notif> in = Arrays.asList(
                n("", false, "Security", null, null),
                n("", false, "Gmail", "Tema", "text"),
                n("", false, "Gmail", "Tema", "text"));
        assertEquals(Arrays.asList("- [Gmail] Tema: text (x2)"), lines(in));
    }
}
