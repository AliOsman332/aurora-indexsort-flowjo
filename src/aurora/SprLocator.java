package aurora;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds the SPR file that belongs to an FCS file.
 *
 * <p>v0.2 only looked in the FCS's own folder and required the SPR to name the FCS exactly. This
 * version also searches nearby folders and folders the user pointed it at before, and recognises
 * a renamed FCS by its SEQUENCE values.
 */
final class SprLocator {
    /** How well an SPR fits an FCS. */
    static final class Candidate {
        final SprFile spr;
        final boolean nameMatches;
        /** SPR entries whose SEQUENCE is present in the FCS. */
        final int matched;
        final int fcsEvents;

        Candidate(SprFile spr, FcsFile fcs) {
            this.spr = spr;
            this.nameMatches = spr.fcsName.equalsIgnoreCase(fcs.file.getName());
            this.fcsEvents = fcs.eventCount;
            int m = 0;
            boolean[] found = new boolean[spr.size()];
            if (fcs.sequenceParameter >= 0) {
                float[] seq = fcs.values[fcs.sequenceParameter];
                for (float v : seq) {
                    Integer i = spr.indexOf.get((long) v);
                    if (i != null && v == Math.rint(v) && !found[i]) {
                        found[i] = true;
                        m++;
                    }
                }
            }
            matched = m;
        }

        /** Every SPR entry is present in the FCS. */
        boolean complete() {
            return matched > 0 && matched == spr.size();
        }

        /** FCS and SPR contain exactly the same sequences (typical Aurora CS index-sort FCS). */
        boolean exact() {
            return complete() && matched == fcsEvents;
        }

        /** Tube check, computed by {@link SprLocator#evaluate} for complete candidates. */
        TubeCheck.Result check;

        TubeCheck.Status status() {
            return check == null ? TubeCheck.Status.UNVERIFIED : check.status;
        }

        boolean automatic() {
            return status() == TubeCheck.Status.VERIFIED;
        }

        int score() {
            return (automatic() ? 8 : 0) + (exact() ? 4 : 0) + (complete() ? 2 : 0) + (nameMatches ? 1 : 0)
                    - (status() == TubeCheck.Status.MISMATCH ? 16 : 0);
        }

        String describe() {
            return spr.file.getName() + "  —  written for " + spr.fcsName + "  —  "
                    + matched + "/" + spr.size() + " SPR events found in this FCS"
                    + (nameMatches ? "" : "  (different file name)")
                    + (check == null ? "" : check.status == TubeCheck.Status.VERIFIED ? "  —  ✓ same tube"
                    : check.status == TubeCheck.Status.MISMATCH ? "  —  ✗ DIFFERENT TUBE" : "  —  not verified")
                    + "  —  " + spr.file.getParent();
        }

        @Override
        public String toString() {
            return describe();
        }
    }

    static final class Result {
        /** Chosen automatically, or null. */
        final Candidate chosen;
        /** All SPRs with at least one matching SEQUENCE, best first. */
        final List<Candidate> candidates;
        final List<File> searched;
        final int sprFilesSeen;

        Result(Candidate chosen, List<Candidate> candidates, List<File> searched, int seen) {
            this.chosen = chosen;
            this.candidates = candidates;
            this.searched = searched;
            this.sprFilesSeen = seen;
        }
    }

    static final int MAX_DIRECTORIES = 4000;

    static boolean isSpr(File f) {
        String n = f.getName();
        return !n.startsWith(".") && n.toLowerCase(Locale.ROOT).endsWith(".spr") && f.isFile();
    }

    /** Lists .spr files under {@code root}, breadth-first, at most {@code depth} folders deep. */
    static List<File> sprFiles(File root, int depth, Map<File, Integer> visitedDirs) {
        List<File> out = new ArrayList<File>();
        if (root == null || !root.isDirectory()) return out;
        Deque<Object[]> queue = new ArrayDeque<Object[]>();
        queue.add(new Object[]{root, 0});
        while (!queue.isEmpty() && visitedDirs.size() < MAX_DIRECTORIES) {
            Object[] item = queue.poll();
            File dir = (File) item[0];
            int level = (Integer) item[1];
            File canonical;
            try {
                canonical = dir.getCanonicalFile();
            } catch (Exception e) {
                canonical = dir.getAbsoluteFile();
            }
            // skip folders already listed with at least as much depth left to explore
            Integer before = visitedDirs.get(canonical);
            int left = depth - level;
            if (before != null && before >= left) continue;
            visitedDirs.put(canonical, left);
            File[] list = dir.listFiles();
            if (list == null) continue;
            for (File f : list) {
                if (isSpr(f)) out.add(f);
                else if (level < depth && f.isDirectory() && !f.getName().startsWith(".")
                        && !f.getName().endsWith(".app") && !f.getName().endsWith(".localized"))
                    queue.add(new Object[]{f, level + 1});
            }
        }
        return out;
    }

    /** Folders searched automatically for an FCS: its own folder (and subfolders), its parent, and remembered folders. */
    static List<Object[]> automaticScope(File fcs, List<File> remembered) {
        List<Object[]> scope = new ArrayList<Object[]>();
        File dir = fcs.getAbsoluteFile().getParentFile();
        scope.add(new Object[]{dir, 2});
        if (dir != null && dir.getParentFile() != null && dir.getParentFile().getParentFile() != null)
            scope.add(new Object[]{dir.getParentFile(), 2}); // skip filesystem roots
        for (File r : remembered) scope.add(new Object[]{r, 3});
        return scope;
    }

    static Result search(FcsFile fcs, List<Object[]> scope) {
        Map<File, Integer> visited = new HashMap<File, Integer>();
        Set<File> files = new LinkedHashSet<File>();
        List<File> searched = new ArrayList<File>();
        for (Object[] s : scope) {
            File root = (File) s[0];
            if (root == null || !root.isDirectory()) continue;
            searched.add(root);
            files.addAll(sprFiles(root, (Integer) s[1], visited));
        }
        return evaluate(fcs, files, searched);
    }

    static Result evaluate(FcsFile fcs, Iterable<File> files, List<File> searched) {
        List<Candidate> candidates = new ArrayList<Candidate>();
        int seen = 0;
        for (File f : files) {
            seen++;
            SprFile spr = SprFile.readCached(f);
            if (spr == null) continue;
            Candidate c = new Candidate(spr, fcs);
            if (c.matched > 0) candidates.add(c);
        }
        // Verify complete candidates (at most 20): reads the SPR's own sort FCS for parent files.
        int checked = 0;
        for (Candidate c : candidates)
            if (c.complete() && checked++ < 20) c.check = TubeCheck.check(fcs, c.spr);
        Collections.sort(candidates, new Comparator<Candidate>() {
            public int compare(Candidate a, Candidate b) {
                if (a.score() != b.score()) return b.score() - a.score();
                return b.matched - a.matched;
            }
        });
        Candidate chosen = null;
        if (!candidates.isEmpty() && candidates.get(0).automatic()) {
            Candidate best = candidates.get(0);
            boolean tie = false;
            for (int i = 1; i < candidates.size(); i++)
                if (candidates.get(i).automatic() && !sameContent(candidates.get(i).spr, best.spr)) tie = true;
            if (!tie) chosen = best;
        }
        return new Result(chosen, candidates, searched, seen);
    }

    /** Copies of the same SPR in two folders are not a real ambiguity. */
    static boolean sameContent(SprFile a, SprFile b) {
        if (a.size() != b.size() || !a.fcsName.equalsIgnoreCase(b.fcsName)) return false;
        for (int i = 0; i < a.size(); i++)
            if (a.sequences[i] != b.sequences[i] || a.positions[i] != b.positions[i]) return false;
        return true;
    }
}
