package com.mongoia.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Set;

/** Fail-closed privacy rules: unknown apps are protected and MongoIA is never protected. */
@RunWith(AndroidJUnit4.class)
public class ProtectedAppsTest {

    private Context ctx;
    private boolean savedProtectAll;
    private Set<String> savedAllowed;
    private Set<String> savedProtected;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        /* the user's real settings are restored in tearDown */
        SharedPreferences p = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
        savedProtectAll = p.getBoolean("protect_all", true);
        savedAllowed = p.getStringSet("allowed_apps", null);
        savedProtected = p.getStringSet("protected_apps", null);
    }

    @After
    public void tearDown() {
        SharedPreferences.Editor e = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .edit().putBoolean("protect_all", savedProtectAll);
        if (savedAllowed == null) e.remove("allowed_apps"); else e.putStringSet("allowed_apps", savedAllowed);
        if (savedProtected == null) e.remove("protected_apps"); else e.putStringSet("protected_apps", savedProtected);
        e.commit();
    }

    @Test
    public void everyAppIsProtectedByDefault() {
        ProtectedApps.setAll(ctx, true);
        assertTrue(ProtectedApps.isDefaultProtected(ctx));
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.inexistent"));
        assertTrue(ProtectedApps.isProtected(ctx, "com.whatsapp"));
    }

    @Test
    public void unknownOrEmptyPackagesCountAsProtected() {
        ProtectedApps.setAll(ctx, true);
        assertTrue("a package that cannot be resolved must be refused", ProtectedApps.isProtected(ctx, ""));
        assertTrue(ProtectedApps.isProtected(ctx, null));
        ProtectedApps.setAll(ctx, false);
        assertTrue("even with 'protect all' off, nothing resolved means protected",
                ProtectedApps.isProtected(ctx, ""));
        assertTrue(ProtectedApps.isProtected(ctx, null));
    }

    @Test
    public void mongoiaItselfIsNeverProtected() {
        ProtectedApps.setAll(ctx, true);
        assertFalse(ProtectedApps.isProtected(ctx, ctx.getPackageName()));
        ProtectedApps.setAll(ctx, false);
        assertFalse(ProtectedApps.isProtected(ctx, ctx.getPackageName()));
        ProtectedApps.set(ctx, ctx.getPackageName(), true);
        assertFalse("the assistant must always read its own screen",
                ProtectedApps.isProtected(ctx, ctx.getPackageName()));
    }

    @Test
    public void unprotectingOneAppLeavesTheRestProtected() {
        ProtectedApps.setAll(ctx, true);
        ProtectedApps.set(ctx, "com.example.one", false);
        assertFalse(ProtectedApps.isProtected(ctx, "com.example.one"));
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.two"));

        ProtectedApps.set(ctx, "com.example.one", true);
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.one"));
    }

    @Test
    public void protectAllOffMeansNoneProtectedButTheChosenOnes() {
        ProtectedApps.setAll(ctx, false);
        assertFalse(ProtectedApps.isDefaultProtected(ctx));
        assertFalse(ProtectedApps.isProtected(ctx, "com.example.any"));

        ProtectedApps.set(ctx, "com.example.watched", true);
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.watched"));
        assertFalse(ProtectedApps.isProtected(ctx, "com.example.other"));
    }

    @Test
    public void setAllResetsBothLists() {
        ProtectedApps.setAll(ctx, true);
        ProtectedApps.set(ctx, "com.example.one", false);
        ProtectedApps.setAll(ctx, false);
        assertFalse(ProtectedApps.isProtected(ctx, "com.example.one"));
        ProtectedApps.setAll(ctx, true);
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.one"));
    }

    @Test
    public void setIgnoresEmptyPackages() {
        ProtectedApps.setAll(ctx, true);
        ProtectedApps.set(ctx, "", false);
        ProtectedApps.set(ctx, null, false);
        assertTrue(ProtectedApps.isProtected(ctx, "com.example.one"));
    }

    @Test
    public void blockedMessageNamesTheApp() {
        String msg = ProtectedApps.blockedMessage(ctx, "com.example.secret");
        assertTrue(msg.contains("com.example.secret"));
    }

    @Test
    public void allProtectedIsFalseAsSoonAsOneAppIsNot() {
        ProtectedApps.setAll(ctx, true);
        java.util.List<String> pkgs = java.util.Arrays.asList(
                "com.example.one", "com.example.two", "com.example.three");
        assertTrue(ProtectedApps.areAllProtected(ctx, pkgs));

        ProtectedApps.set(ctx, "com.example.two", false);
        assertFalse(ProtectedApps.areAllProtected(ctx, pkgs));
        /* the other direction: all off, only one on */
        ProtectedApps.setAll(ctx, false);
        assertFalse(ProtectedApps.areAllProtected(ctx, pkgs));
        ProtectedApps.set(ctx, "com.example.one", true);
        ProtectedApps.set(ctx, "com.example.two", true);
        assertFalse(ProtectedApps.areAllProtected(ctx, pkgs));
        ProtectedApps.set(ctx, "com.example.three", true);
        assertTrue(ProtectedApps.areAllProtected(ctx, pkgs));

        /* an empty list falls back to the stored default */
        ProtectedApps.setAll(ctx, true);
        assertTrue(ProtectedApps.areAllProtected(ctx, java.util.Collections.emptyList()));
        ProtectedApps.setAll(ctx, false);
        assertFalse(ProtectedApps.areAllProtected(ctx, java.util.Collections.emptyList()));
    }
}
