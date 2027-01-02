package com.mongoia.app;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The skills: one Markdown guide per app under assets/prompt/apps, the same files the prompt
 * layers are built from (see Prompts). The model can ask which ones exist (list_skills) and read
 * any of them on demand (load_skill); a loaded skill stays in the system prompt for the session.
 */
final class Skills {

    /* the one-line summary a skill carries under its title: <!-- skill: … --> */
    private static final Pattern SUMMARY =
            Pattern.compile("<!--\\s*skill:\\s*(.*?)\\s*-->", Pattern.DOTALL);
    private static final int MAX_SUMMARY = 160;

    /* skills loaded with load_skill in this session */
    private static final Set<String> LOADED = new HashSet<>();
    private static final Object LOCK = new Object();

    static final class Skill {
        final String pkg;
        final String name;
        final String summary;

        Skill(String pkg, String name, String summary) {
            this.pkg = pkg;
            this.name = name == null ? pkg : name;
            this.summary = summary == null ? "" : summary;
        }

        /** "Google Drive (com.google.android.apps.docs)" */
        String label() {
            return name + " (" + pkg + ")";
        }
    }

    private Skills() {}

    /** Every skill in assets/prompt/apps, sorted by app name. */
    static List<Skill> all(Context ctx) {
        List<Skill> out = new ArrayList<>();
        String[] files;
        try {
            files = ctx.getAssets().list(Prompts.DIR + "/apps");
        } catch (Exception e) {
            return out;
        }
        if (files == null) return out;
        for (String file : files) {
            if (file == null || !file.endsWith(".md")) continue;
            String pkg = file.substring(0, file.length() - 3);
            if (Prompts.appLayerPath(pkg) == null) continue;
            String layer = Prompts.appLayer(ctx, pkg);
            if (layer.isEmpty()) continue;
            out.add(new Skill(pkg, Prompts.appLabel(ctx, pkg), summary(layer)));
        }
        Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** The one-line summary of a layer: its "<!-- skill: … -->" line, or its first sentence. */
    static String summary(String layer) {
        if (layer == null || layer.isEmpty()) return "";
        Matcher m = SUMMARY.matcher(layer);
        if (m.find()) return cut(oneLine(m.group(1)));
        /* no marker: the first sentence under the title */
        int nl = layer.indexOf('\n');
        String body = layer.startsWith("#") && nl > 0 ? layer.substring(nl + 1) : layer;
        int dot = body.indexOf(". ");
        return cut(oneLine((dot > 0 ? body.substring(0, dot) : body).replaceAll("[#*`>\\[\\]()]", " ")));
    }

    /**
     * The skills matching what the model asked for: the package or the app name exactly, or else
     * every skill whose name or package contains the query (or is contained in it).
     */
    static List<Skill> match(List<Skill> all, String query) {
        List<Skill> out = new ArrayList<>();
        if (all == null || all.isEmpty() || query == null) return out;
        String q = oneLine(query).toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return out;
        for (Skill s : all) {
            if (s.pkg.toLowerCase(Locale.ROOT).equals(q) || s.name.toLowerCase(Locale.ROOT).equals(q)) {
                out.add(s);
                return out;
            }
        }
        for (Skill s : all) {
            String name = s.name.toLowerCase(Locale.ROOT);
            if (name.contains(q) || (name.length() > 2 && q.contains(name))
                    || s.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(s);
            }
        }
        return out;
    }

    /* ---------------------------- loaded skills ---------------------------- */

    static void markLoaded(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        synchronized (LOCK) {
            LOADED.add(pkg);
        }
    }

    static Set<String> loadedPackages() {
        synchronized (LOCK) {
            return new HashSet<>(LOADED);
        }
    }

    static void reset() {
        synchronized (LOCK) {
            LOADED.clear();
        }
    }

    /**
     * The layers of the skills loaded with load_skill, as paragraphs for the system prompt.
     * skipPkg is the package the app layer of the prompt already covers (never twice).
     */
    static String loadedText(Context ctx, String skipPkg) {
        if (ctx == null) return "";
        List<String> pkgs;
        synchronized (LOCK) {
            pkgs = new ArrayList<>(LOADED);
        }
        if (pkgs.isEmpty()) return "";
        Collections.sort(pkgs);
        StringBuilder sb = new StringBuilder();
        for (String pkg : pkgs) {
            if (pkg.equals(skipPkg)) continue;
            String layer = Prompts.appLayer(ctx, pkg);
            if (layer.isEmpty()) continue;
            sb.append("\n\n").append(layer);
        }
        return sb.toString();
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static String cut(String s) {
        return s.length() > MAX_SUMMARY ? s.substring(0, MAX_SUMMARY - 1).trim() + "…" : s;
    }
}
