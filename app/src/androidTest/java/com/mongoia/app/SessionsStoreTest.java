package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Sessions on disk: creation, listing, resume and delete (files under filesDir/sessions). */
@RunWith(AndroidJUnit4.class)
public class SessionsStoreTest {

    private Context ctx;
    private final List<String> created = new ArrayList<>();

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Sessions.reset();
    }

    @After
    public void tearDown() {
        for (String id : created) {
            Sessions.delete(ctx, id);
        }
        created.clear();
        Sessions.reset();
    }

    private static JSONArray messages() throws Exception {
        return new JSONArray()
                .put(new JSONObject().put("role", "user")
                        .put("content", "[time: 10:00 | origin: text typed in the box]\nhola"))
                .put(new JSONObject().put("role", "assistant").put("content", "què tal"));
    }

    private File file(String id) {
        return new File(new File(ctx.getFilesDir(), "sessions"), id + ".json");
    }

    private Sessions.Session commit(Sessions.Session s, String prompt, String title) throws Exception {
        Sessions.commit(ctx, s, messages(), prompt, title);
        if (!s.id.isEmpty()) created.add(s.id);
        return s;
    }

    @Test
    public void commitWritesTheSessionFile() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "hola", "");

        assertFalse("the session got an id", s.id.isEmpty());
        assertEquals("hola", s.title);
        assertTrue(s.created > 0);
        assertEquals(s.created, s.updated);
        assertTrue("file on disk", file(s.id).exists());
    }

    @Test
    public void committedSessionIsReadBackFromDisk() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "primera pregunta", "");

        Sessions.Session found = Sessions.find(ctx, s.id);
        assertNotNull(found);
        assertEquals(s.id, found.id);
        assertEquals("primera pregunta", found.title);
        assertEquals(2, found.messages.length());
        assertEquals("hola", found.messages.getJSONObject(0).get("content").toString().split("\n")[1]);
    }

    @Test
    public void commitWritesTheChatLogToDisk() throws Exception {
        Sessions.Session s = Sessions.active();
        Sessions.logAdd(new JSONObject().put("t", "q").put("s", "hola"));
        Sessions.logAdd(new JSONObject().put("t", "file").put("n", "a.txt")
                .put("m", "text/plain").put("u", "content://x"));
        Sessions.logAdd(new JSONObject().put("t", "a").put("s", "**resposta**"));
        commit(s, "hola", "");

        Sessions.forgetActive();
        Sessions.Session back = Sessions.find(ctx, s.id);
        assertNotNull(back);
        assertEquals(3, back.log.length());
        assertEquals("q", back.log.getJSONObject(0).getString("t"));
        assertEquals("hola", back.log.getJSONObject(0).getString("s"));
        assertEquals("file", back.log.getJSONObject(1).getString("t"));
        assertEquals("a.txt", back.log.getJSONObject(1).getString("n"));
        assertEquals("**resposta**", back.log.getJSONObject(2).getString("s"));
    }

    @Test
    public void modelTitleIsUsedWhenItComes() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "una pregunta llarga", "Títol sintetitzat");
        assertEquals("Títol sintetitzat", s.title);
        assertEquals("Títol sintetitzat", Sessions.find(ctx, s.id).title);
    }

    @Test
    public void longPromptBecomesAShortTitle() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "paraula ".repeat(40), "");
        assertEquals(60, s.title.length());
        assertTrue(s.title.endsWith("…"));
    }

    @Test
    public void commitKeepsTheSameIdOnLaterTurns() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "hola", "");
        String id = s.id;
        Sessions.commit(ctx, s, messages(), "segona", "");
        assertEquals(id, s.id);
        assertEquals(1, created.size());
    }

    @Test
    public void allListsTheNewestFirst() throws Exception {
        Sessions.Session first = commit(Sessions.active(), "primera", "");
        Thread.sleep(20);
        Sessions.reset();
        Sessions.Session second = commit(Sessions.active(), "segona", "");

        List<Sessions.Session> all = Sessions.all(ctx);
        int iFirst = indexOf(all, first.id);
        int iSecond = indexOf(all, second.id);
        assertTrue(iFirst >= 0 && iSecond >= 0);
        assertTrue("the newest session must come first", iSecond < iFirst);
    }

    @Test
    public void deleteRemovesTheFile() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "esborra'm", "");
        assertTrue(file(s.id).exists());

        assertTrue(Sessions.delete(ctx, s.id));
        assertFalse(file(s.id).exists());
        assertEquals(null, Sessions.find(ctx, s.id));
    }

    @Test
    public void aDeletedSessionIsNotWrittenBack() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "esborra'm", "");
        String id = s.id;
        Sessions.delete(ctx, id);

        /* the turn of the request still in flight commits after the delete */
        Sessions.commit(ctx, s, messages(), "esborra'm", "");
        assertFalse("the deleted session came back", file(id).exists());
    }

    @Test
    public void deletingTheActiveSessionStartsANewOne() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "esborra'm", "");
        Sessions.delete(ctx, s.id);
        Sessions.Session fresh = Sessions.active();
        assertTrue(fresh.id.isEmpty());
    }

    @Test
    public void deleteUnknownSessionIsFalse() {
        assertFalse(Sessions.delete(ctx, "no-existeix"));
        assertFalse(Sessions.delete(ctx, ""));
        assertFalse(Sessions.delete(ctx, null));
    }

    @Test
    public void resumeSwitchesTheActiveSession() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "reprèn-me", "");
        Sessions.reset();
        assertTrue(Sessions.active().id.isEmpty());

        Sessions.requestResume(s.id);
        Sessions.applyPendingResume(ctx);
        assertEquals(s.id, Sessions.active().id);
    }

    @Test
    public void findByDayFindsTheSession() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "avui", "");
        String day = Sessions.date(s.created).substring(0, 10);
        Sessions.Session found = Sessions.findByDay(ctx, day);
        assertNotNull(found);
        assertTrue(Sessions.date(found.created).startsWith(day));
    }

    @Test
    public void turnsAndTranscriptOfAStoredSession() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "hola", "");
        Sessions.Session found = Sessions.find(ctx, s.id);
        assertEquals(1, Sessions.turns(found));
        String transcript = Sessions.transcript(found, 12000);
        assertTrue(transcript.contains("User: hola"));
        assertTrue(transcript.contains("Assistant: què tal"));
        assertFalse(transcript.contains("[time:"));
    }

    /* ------------------------- resumed after a restart ------------------------- */

    @Test
    public void resumeLastKeepsTheSessionAcrossARestart() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "torna'm", "");
        Sessions.forgetActive();           /* fresh process: nothing in memory */
        Sessions.Session resumed = Sessions.resumeLast(ctx);
        assertEquals(s.id, resumed.id);
        assertEquals("torna'm", resumed.title);
        assertEquals(2, resumed.messages.length());
    }

    @Test
    public void backStartsANewSessionThatSurvivesARestart() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "antiga", "");
        Sessions.reset(ctx);               /* Back = new conversation */
        Sessions.forgetActive();
        Sessions.Session fresh = Sessions.resumeLast(ctx);
        assertTrue(fresh.id.isEmpty());
        assertEquals(0, fresh.messages.length());
    }

    @Test
    public void resumeWithoutStoredIdPicksTheNewestSession() throws Exception {
        Sessions.Session older = Sessions.active();
        commit(older, "antiga", "");
        Sessions.reset();
        Thread.sleep(5);
        Sessions.Session newer = Sessions.active();
        commit(newer, "nova", "");
        ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE).edit()
                .remove("active_session").commit();
        Sessions.forgetActive();
        Sessions.Session resumed = Sessions.resumeLast(ctx);
        assertEquals(newer.id, resumed.id);
    }

    @Test
    public void aResumedSessionIsRememberedForTheNextStart() throws Exception {
        Sessions.Session s = Sessions.active();
        commit(s, "reprèn", "");
        Sessions.reset(ctx);
        Sessions.requestResume(s.id);
        Sessions.applyPendingResume(ctx);
        assertEquals(s.id, Sessions.active().id);
        Sessions.forgetActive();
        assertEquals(s.id, Sessions.resumeLast(ctx).id);
    }

    /* ------------------------- task list per session ------------------------- */

    @Test
    public void theTaskListIsSavedWithItsSession() throws Exception {
        Sessions.reset();
        Sessions.Session s = Sessions.active();
        commit(s, "tasca", "");
        PhoneTools.execute(ctx, "set_todo_list", "{\"tasks\":[\"A\",\"B\"]}");
        PhoneTools.execute(ctx, "update_todo_list", "{\"done\":[2]}");
        assertEquals("1. [ ] A; 2. [x] B", PhoneTools.pendingTasksInline(ctx));

        /* the edit was written to the session file right away (saveActive) */
        Sessions.Session onDisk = Sessions.find(ctx, s.id);
        assertEquals(2, onDisk.todo.length());
        assertEquals("B", onDisk.todo.getJSONObject(1).optString("text"));

        Sessions.forgetActive();
        Sessions.resumeLast(ctx);
        assertEquals("1. [ ] A; 2. [x] B", PhoneTools.pendingTasksInline(ctx));
    }

    @Test
    public void aNewSessionStartsWithoutTasksAndTheOldOneKeepsItsOwn() throws Exception {
        Sessions.reset();
        Sessions.Session s = Sessions.active();
        commit(s, "antiga", "");
        PhoneTools.execute(ctx, "set_todo_list", "{\"tasks\":[\"A\"]}");
        assertEquals("1. [ ] A", PhoneTools.pendingTasksInline(ctx));

        Sessions.reset(ctx);   /* Back = new session: the tasks are gone */
        assertEquals("", PhoneTools.pendingTasksInline(ctx));

        /* the old session still has them, and resuming it brings them back */
        Sessions.Session old = Sessions.find(ctx, s.id);
        assertEquals(1, old.todo.length());
        assertEquals("A", old.todo.getJSONObject(0).optString("text"));
        Sessions.requestResume(s.id);
        Sessions.applyPendingResume(ctx);
        assertEquals("1. [ ] A", PhoneTools.pendingTasksInline(ctx));
    }

    private static int indexOf(List<Sessions.Session> all, String id) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) return i;
        }
        return -1;
    }
}
