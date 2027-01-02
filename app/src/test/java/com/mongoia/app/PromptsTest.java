package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The prompt is built in layers as Markdown files shipped in assets/prompt (main.md, android.md
 * and apps/&lt;package&gt;.md). These tests read the same files from the source tree.
 */
public class PromptsTest {

    private static final Path DIR = Paths.get("src/main/assets/prompt");

    private static String read(String name) throws Exception {
        return new String(Files.readAllBytes(DIR.resolve(name)), StandardCharsets.UTF_8);
    }

    /* every {{placeholder}} used in a file */
    private static Set<String> placeholders(String text) {
        Set<String> names = new HashSet<>();
        Matcher m = Pattern.compile("\\{\\{([a-z_]+)\\}\\}").matcher(text);
        while (m.find()) names.add(m.group(1));
        return names;
    }

    @Test
    public void composeMainPicksTheToolsOrTheChatOnlyText() {
        String file = "BASE.\n\n<!-- tools:on -->\nTOOLS.\n\n<!-- tools:off -->\nCHAT ONLY.\n";
        assertEquals("BASE. TOOLS.", Prompts.composeMain(file, true));
        assertEquals("BASE. CHAT ONLY.", Prompts.composeMain(file, false));
        /* without the markers the file is the prompt as it is */
        assertEquals("Just this.", Prompts.composeMain("  Just this.  ", true));
        assertEquals("", Prompts.composeMain(null, true));
    }

    @Test
    public void fillReplacesOnlyTheKnownPlaceholders() {
        Map<String, String> vars = new HashMap<>();
        vars.put("android_version", "15");
        vars.put("sdk", null);
        assertEquals("Android 15, API , nothing {{else}}",
                Prompts.fill("Android {{android_version}}, API {{sdk}}, nothing {{else}}", vars));
        /* a value that itself looks like a placeholder is not replaced again */
        Map<String, String> odd = new HashMap<>();
        odd.put("a", "{{b}}");
        odd.put("b", "x");
        assertEquals("{{b}}", Prompts.fill("{{a}}", odd));
    }

    @Test
    public void appLayerPathIsBuiltFromThePackageName() {
        assertEquals("apps/org.telegram.messenger.md",
                Prompts.appLayerPath("org.telegram.messenger"));
        assertEquals("apps/com.mongoia.app.md", Prompts.appLayerPath(" com.mongoia.app "));
        /* only package identifiers: no paths, no empty names */
        assertNull(Prompts.appLayerPath(null));
        assertNull(Prompts.appLayerPath(""));
        assertNull(Prompts.appLayerPath("   "));
        assertNull(Prompts.appLayerPath("../etc/passwd"));
        assertNull(Prompts.appLayerPath("org/telegram"));
        assertNull(Prompts.appLayerPath("single"));
    }

    @Test
    public void theMainLayerShipsAsMarkdownWithTheThreeParts() throws Exception {
        String file = read("main.md");
        assertTrue(file.contains(Prompts.MARK_TOOLS));
        assertTrue(file.contains(Prompts.MARK_CHAT_ONLY));
        String tools = Prompts.composeMain(file, true);
        String chatOnly = Prompts.composeMain(file, false);
        assertTrue(tools.contains("search_tool"));
        assertFalse(chatOnly.contains("search_tool"));
        assertTrue(chatOnly.contains("No tools are available"));
        /* the main layer has no placeholders: it is used as it is */
        assertTrue(placeholders(file).isEmpty());
    }

    @Test
    public void theAndroidLayerIsAFilledTemplate() throws Exception {
        String file = read("android.md");
        assertTrue(file.contains("{{android_version}}"));
        assertTrue(file.contains("{{sdk}}"));
        Set<String> vars = Prompts.deviceVars().keySet();
        assertTrue("unknown placeholders in android.md: " + placeholders(file),
                vars.containsAll(placeholders(file)));
    }

    @Test
    public void theAppLayersAreFilledWithTheAppNameAndPackage() throws Exception {
        String file = read("apps/org.telegram.messenger.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Telegram");
        vars.put("package", "org.telegram.messenger");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Telegram (org.telegram.messenger)"));
        /* the instruction that matters in that app: send with the paper-plane button */
        assertTrue(filled.contains("paper-plane"));
        assertTrue(filled.contains("Enter"));
        assertFalse(filled.contains("{{"));
        /* every app layer may only use the two placeholders the loader fills */
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theGmailLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.gm.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Gmail");
        vars.put("package", "com.google.android.gm");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Gmail (com.google.android.gm)"));
        assertFalse(filled.contains("{{"));
        /* the fields of the compose screen that the loader's field= can find */
        assertTrue(filled.contains("Compose email"));
        assertTrue(filled.contains("Subject"));
        /* the two traps of that app: Enter does not send, and the chip is the recipient */
        assertTrue(filled.contains("Enter"));
        assertTrue(filled.contains("chip"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    /*
     * Every file in prompt/apps/ is a skill for one app: these two tests walk the whole directory
     * instead of naming the files, so a new layer is checked as soon as it is added.
     */
    private static java.util.List<Path> appLayerFiles() throws Exception {
        java.util.List<Path> out = new java.util.ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.list(DIR.resolve("apps"))) {
            s.filter(f -> f.getFileName().toString().endsWith(".md")).sorted().forEach(out::add);
        }
        return out;
    }

    @Test
    public void everyAppLayerFileIsANamedSkillWithOnlyTheTwoPlaceholders() throws Exception {
        java.util.List<Path> files = appLayerFiles();
        assertFalse("no app layer found in " + DIR.resolve("apps"), files.isEmpty());
        for (Path f : files) {
            String name = f.getFileName().toString();
            String pkg = name.substring(0, name.length() - ".md".length());
            /* the file name is the Android package identifier: the loader must be able to build
               its path from the package (a stray name would never be picked up) */
            assertEquals("apps/" + name, Prompts.appLayerPath(pkg));
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            assertTrue(name + ": no '# {{app_name}} ({{package}})' title",
                    text.startsWith("# {{app_name}} ({{package}})"));
            /* exactly the two placeholders the loader fills: {{app_name}} and {{package}} */
            assertEquals(name + ": unexpected placeholders",
                    new HashSet<>(java.util.Arrays.asList("app_name", "package")), placeholders(text));
            assertTrue(name + " is too short to be a guide", text.length() > 500);
        }
    }

    @Test
    public void theDriveLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.apps.docs.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Drive");
        vars.put("package", "com.google.android.apps.docs");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Drive (com.google.android.apps.docs)"));
        assertFalse(filled.contains("{{"));
        /* the flows that matter: search + open, and the actions sheet of a row */
        assertTrue(filled.contains("Search in Drive"));
        assertTrue(filled.contains("More actions for"));
        /* the traps of that app: the toolbar scrolls away (so the search bar is gone when the
           list is down), Docs/Sheets/Slides leave the app, and the trash confirmations */
        assertTrue(filled.contains("scrolls away"));
        assertTrue(filled.contains("editors.docs"));
        assertTrue(filled.contains("Move to trash"));
        assertTrue(filled.contains("Select destination"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void everySkillCarriesItsOneLineSummary() throws Exception {
        /* the "<!-- skill: … -->" line under the title is what list_skills shows: one line, short */
        for (Path f : appLayerFiles()) {
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            assertTrue(f.getFileName() + " has no '<!-- skill: … -->' line",
                    text.contains("<!-- skill: "));
            String summary = Skills.summary(text);
            assertFalse(f.getFileName() + " has no summary", summary.isEmpty());
            assertFalse(f.getFileName() + ": the summary is not one line: " + summary,
                    summary.contains("\n"));
            assertTrue(f.getFileName() + ": the summary is too long: " + summary.length(),
                    summary.length() <= 160);
            assertFalse(f.getFileName() + ": the summary keeps the marker: " + summary,
                    summary.contains("<!--") || summary.contains("-->"));
        }
        /* with no marker the first sentence under the title is used */
        assertEquals("Does things", Skills.summary("# Title\n\nDoes things. And more."));
    }

    @Test
    public void skillsAreFoundByAppNameOrByPackage() {
        java.util.List<Skills.Skill> all = java.util.Arrays.asList(
                new Skills.Skill("com.google.android.apps.docs", "Drive", "files"),
                new Skills.Skill("org.telegram.messenger", "Telegram", "chats"));
        assertEquals("com.google.android.apps.docs",
                Skills.match(all, "com.google.android.apps.docs").get(0).pkg);
        assertEquals("org.telegram.messenger", Skills.match(all, "Telegram").get(0).pkg);
        assertEquals("org.telegram.messenger", Skills.match(all, "telegram").get(0).pkg);
        assertEquals("org.telegram.messenger", Skills.match(all, "obre el telegram").get(0).pkg);
        assertEquals("com.google.android.apps.docs", Skills.match(all, "drive").get(0).pkg);
        /* both of them match: the caller has to pick one */
        assertEquals(1, Skills.match(all, "com.google.android").size());
        assertTrue(Skills.match(all, "qqqxx").isEmpty());
        assertTrue(Skills.match(all, "").isEmpty());
    }

    @Test
    public void theMapsLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.apps.maps.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Maps");
        vars.put("package", "com.google.android.apps.maps");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Maps (com.google.android.apps.maps)"));
        assertFalse(filled.contains("{{"));
        /* the flows that matter: searching (the box needs a second tap), reading a place and
           the directions screen */
        assertTrue(filled.contains("Search here"));
        assertTrue(filled.contains("business_place_card"));
        assertTrue(filled.contains("Directions to"));
        /* the traps of that app: the map and the result cards are not in the tree, the mode
           tabs have no click action, and there is no long press for a dropped pin */
        assertTrue(filled.contains("analyze_image"));
        assertTrue(filled.contains("tap_xy"));
        assertTrue(filled.contains("No long press"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theTermuxLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.termux.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Termux");
        vars.put("package", "com.termux");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Termux (com.termux)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the terminal text is not in the tree, the way to read
           it (a redirected file read with read_file) and the extra keys row */
        assertTrue(filled.contains("terminal_view"));
        assertTrue(filled.contains("~/storage/shared/Download/MongoIA/"));
        assertTrue(filled.contains("read_file"));
        assertTrue(filled.contains("CTRL"));
        assertTrue(filled.contains("new_session_button"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theDocsEditorLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.apps.docs.editors.docs.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Docs");
        vars.put("package", "com.google.android.apps.docs.editors.docs");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Docs (com.google.android.apps.docs.editors.docs)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the body is readable (viewport_view), the app you come
           from is this one (open_app first), the keyboard typing and the two palettes */
        assertTrue(filled.contains("viewport_view"));
        assertTrue(filled.contains("open_app"));
        assertTrue(filled.contains("Typed with the keyboard"));
        assertTrue(filled.contains("Heading style"));
        assertTrue(filled.contains("Share & export"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theDuckDuckGoLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.duckduckgo.mobile.android.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "DuckDuckGo");
        vars.put("package", "com.duckduckgo.mobile.android");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# DuckDuckGo (com.duckduckgo.mobile.android)"));
        assertFalse(filled.contains("{{"));
        /* searching and reading the results, the omnibar, and the traps: the fire button and
           the tab switcher wipe the user's session */
        assertTrue(filled.contains("inspect_screen"));
        assertTrue(filled.contains("Search domain"));
        assertTrue(filled.contains("omnibarTextInput"));
        assertTrue(filled.contains("Delete All"));
        assertTrue(filled.contains("Select Tabs"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theFirefoxLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/org.mozilla.firefox.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Firefox");
        vars.put("package", "org.mozilla.firefox");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Firefox (org.mozilla.firefox)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the compose test tags of the toolbar, the tab counter,
           the private tabs that block screenshots and the destructive actions to avoid */
        assertTrue(filled.contains("ADDRESSBAR_URL_BOX"));
        assertTrue(filled.contains("ADDRESSBAR_SEARCH_BOX"));
        assertTrue(filled.contains("TabCounterTestTags.tabCounter"));
        assertTrue(filled.contains("FLAG_SECURE"));
        assertTrue(filled.contains("Close all tabs"));
        assertTrue(filled.contains("Delete browsing data"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theSyncthingForkLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.github.catfriend1.syncthingandroid.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Syncthing-Fork");
        vars.put("package", "com.github.catfriend1.syncthingandroid");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Syncthing-Fork (com.github.catfriend1.syncthingandroid)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the three tabs share one ViewPager, the status block,
           the drawer entries that are disabled while stopped and the actions to never press */
        assertTrue(filled.contains("ViewPager"));
        assertTrue(filled.contains("FORCE STOP"));
        assertTrue(filled.contains("Show device ID"));
        assertTrue(filled.contains("Discard your changes?"));
        assertTrue(filled.contains("Reset Database"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theGoogleTasksLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.apps.tasks.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Tasks");
        vars.put("package", "com.google.android.apps.tasks");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Tasks (com.google.android.apps.tasks)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the create sheet, the auto-save on leaving a task, the
           completed section and the actions that change real data without asking */
        assertTrue(filled.contains("add_task_title"));
        assertTrue(filled.contains("add_task_done"));
        assertTrue(filled.contains("tasks_item_completed_check"));
        assertTrue(filled.contains("Completed (N)"));
        assertTrue(filled.contains("Default list can't be deleted"));
        assertTrue(filled.contains("Delete all completed tasks"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theGooglePhotosLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.apps.photos.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Photos");
        vars.put("package", "com.google.android.apps.photos");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Photos (com.google.android.apps.photos)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: thumbnails are described only by date, the selection
           bar, the viewer actions and the destructive ones to avoid */
        assertTrue(filled.contains("Photo taken on"));
        assertTrue(filled.contains("floating_selection_count"));
        assertTrue(filled.contains("photos_pager_menu_favorites"));
        assertTrue(filled.contains("Empty trash"));
        assertTrue(filled.contains("Backup is on"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theGoogleKeepLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.keep.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Keep");
        vars.put("package", "com.google.android.keep");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Keep (com.google.android.keep)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: the note card description, the create speed dial, the
           editor that autosaves, the selection toolbar and the destructive entries */
        assertTrue(filled.contains("browse_text_note"));
        assertTrue(filled.contains("speed_dial_create_close_button"));
        assertTrue(filled.contains("edit_note_text"));
        assertTrue(filled.contains("menu_change_labels"));
        assertTrue(filled.contains("Empty Trash"));
        assertTrue(filled.contains("Notes in Trash are deleted after 7 days"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theFeedlyLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.devhd.feedly.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Feedly");
        vars.put("package", "com.devhd.feedly");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Feedly (com.devhd.feedly)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: Flutter keeps the previous screens in the tree, the
           unread counter opens the drawer, the reader buttons have no label and the traps */
        assertTrue(filled.contains("Flutter"));
        assertTrue(filled.contains("navigation drawer"));
        assertTrue(filled.contains("Customize Boards"));
        assertTrue(filled.contains("Mark as read"));
        assertTrue(filled.contains("Get Search"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void thePlayStoreLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.android.vending.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Play Store");
        vars.put("package", "com.android.vending");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Play Store (com.android.vending)"));
        assertFalse(filled.contains("{{"));
        /* the facts that make it usable: obfuscated ids and cards in the description, the app
           page buttons, Manage apps & device and the actions that change the phone */
        assertTrue(filled.contains("0_resource_name_obfuscated"));
        assertTrue(filled.contains("content-desc"));
        assertTrue(filled.contains("Manage apps & device"));
        assertTrue(filled.contains("Update all"));
        assertTrue(filled.contains("Apps & games (N)"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void everyAppLayerFileIsAnonymised() throws Exception {
        /* a skill is written from what the phone shows, but the data seen there (names, numbers,
           addresses, accounts) must never be copied into the file: only the shape of it */
        String[][] leaks = {
                {"an e-mail of a real provider",
                        "@[A-Za-z0-9._-]+\\.(gmail|googlemail|hotmail|outlook|live|yahoo|icloud|gmx|proton|protonmail)\\b"},
                {"a phone number with a country code",
                        "\\+\\d{1,3}[\\s.-]?\\d{2,3}[\\s.-]?\\d{2,3}"},
                {"a phone number", "\\b[6789]\\d{2}[\\s.-]?\\d{2,3}[\\s.-]?\\d{2,3}\\b"},
                {"a street address", "(Carrer |Calle |Avinguda |Avenida |C/)"},
        };
        for (Path f : appLayerFiles()) {
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            for (String[] leak : leaks) {
                Matcher m = Pattern.compile(leak[1]).matcher(text);
                assertFalse(f.getFileName() + " contains " + leak[0] + ": " + (m.find() ? m.group() : ""),
                        m.reset().find());
            }
        }
    }

    @Test
    public void everyLayerFillsWithItsOwnVariablesAndLeavesNoPlaceholder() throws Exception {
        Map<String, String> appVars = new HashMap<>();
        appVars.put("app_name", "Una App");
        appVars.put("package", "com.example.app");
        for (Path f : appLayerFiles()) {
            String name = f.getFileName().toString();
            String filled = Prompts.fill(new String(Files.readAllBytes(f), StandardCharsets.UTF_8), appVars);
            assertFalse(name + " keeps a placeholder: " + filled, filled.contains("{{"));
            assertTrue(name + " lost its title", filled.startsWith("# Una App (com.example.app)"));
        }
        Map<String, String> vars = Prompts.deviceVars();
        /* every device variable is really used by android.md (a typo such as {{modelo}} would
           leave the text with a placeholder and go unnoticed) */
        Set<String> used = placeholders(read("android.md"));
        assertEquals("android.md does not use every device variable", vars.keySet(), used);
        String android = Prompts.fill(read("android.md"), vars);
        assertFalse("android.md keeps a placeholder: " + android, android.contains("{{"));
        assertTrue(android, android.contains("Android " + vars.get("android_version")));
        assertTrue(android, android.contains(vars.get("model")));
    }

    @Test
    public void theCalendarLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.calendar.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Calendar");
        vars.put("package", "com.google.android.calendar");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Calendar (com.google.android.calendar)"));
        assertFalse(filled.contains("{{"));
        /* the two things that make it work: the month grid has no titles (read Schedule) and
           the drawer is not in the accessibility tree (switch view with tap_xy) */
        assertTrue(filled.contains("Schedule"));
        assertTrue(filled.contains("tap_xy"));
        assertTrue(filled.contains("Creation menu"));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void theContactsLayerShipsWithItsOwnInstructions() throws Exception {
        String file = read("apps/com.google.android.contacts.md");
        Map<String, String> vars = new HashMap<>();
        vars.put("app_name", "Contacts");
        vars.put("package", "com.google.android.contacts");
        String filled = Prompts.fill(file, vars);
        assertTrue(filled.contains("# Contacts (com.google.android.contacts)"));
        assertFalse(filled.contains("{{"));
        /* the two flows that matter: search + open, and create with a phone number */
        assertTrue(filled.contains("Search contacts"));
        assertTrue(filled.contains("Create contact"));
        /* the two traps of that app: the phone field has no name (tap first) and deleting a
           synced contact moves it to the trash instead of deleting it */
        assertTrue(filled.contains("Move to Trash"));
        assertTrue(filled.contains("field="));
        assertTrue("unknown placeholders in the app layer: " + placeholders(file),
                vars.keySet().containsAll(placeholders(file)));
    }

    @Test
    public void fingerprintIsShortStableAndTellsPromptsApart() {
        String a = "Prompt A: the same text";
        String fp = Prompts.fingerprint(a);
        assertEquals(8, fp.length());
        assertTrue(fp, fp.matches("[0-9a-f]{8}"));
        /* the same text always gives the same fingerprint; a changed text does not */
        assertEquals(fp, Prompts.fingerprint(a));
        assertFalse(fp.equals(Prompts.fingerprint(a + "!")));
        assertFalse(fp.equals(Prompts.fingerprint("")));
        /* a null prompt is the empty one, never a crash */
        assertEquals(Prompts.fingerprint(""), Prompts.fingerprint(null));
    }
}
