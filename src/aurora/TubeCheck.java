package aurora;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks that an SPR really belongs to the FCS it is applied to.
 *
 * <p>SEQUENCE values are event counters, so a large "parent" FCS with all acquired events contains
 * every SEQUENCE number of every sort from any tube. Counting matches therefore proves nothing for a
 * parent file (v0.3 accepted tube 1's SPR on tube 2's parent). Instead this finds the index-sort FCS
 * the SPR was written for and checks that its events have the same measured values as the events
 * with the same SEQUENCE in the target file. Different tubes have different values, so a wrong SPR
 * is refused.
 */
final class TubeCheck {
    enum Status {VERIFIED, MISMATCH, UNVERIFIED}

    static final class Result {
        final Status status;
        final String message;
        final File sortFcs;

        Result(Status status, String message, File sortFcs) {
            this.status = status;
            this.message = message;
            this.sortFcs = sortFcs;
        }
    }

    /** Agreement of two files on the events they share by SEQUENCE. */
    static final class Agreement {
        final int compared, agreed;
        final String basis;

        Agreement(int compared, int agreed, String basis) {
            this.compared = compared;
            this.agreed = agreed;
            this.basis = basis;
        }

        boolean same() {
            return compared > 0 && agreed >= Math.ceil(compared * 0.9);
        }
    }

    static boolean close(float a, float b) {
        if (Float.floatToIntBits(a) == Float.floatToIntBits(b)) return true;
        return Math.abs(a - b) <= 1e-4 * Math.max(Math.abs(a), Math.abs(b)) + 1e-3;
    }

    /**
     * Compares events of {@code a} and {@code b} with equal SEQUENCE (only the given SEQUENCE values,
     * or all of {@code a}'s if null). Scatter channels are raw measurements and must agree exactly;
     * if there are none, 80% of the shared channels must agree.
     */
    static Agreement compare(FcsFile a, FcsFile b, long[] sequences, int limit) {
        List<int[]> shared = new ArrayList<int[]>();
        List<int[]> scatter = new ArrayList<int[]>();
        for (int i = 0; i < a.parameterCount; i++) {
            if (i == a.sequenceParameter) continue;
            int j = b.parameter(a.names[i]);
            if (j < 0) continue;
            shared.add(new int[]{i, j});
            if (a.names[i].matches("(?i)(FSC|SSC).*")) scatter.add(new int[]{i, j});
        }
        if (shared.isEmpty() || a.sequenceParameter < 0 || b.sequenceParameter < 0) return new Agreement(0, 0, "no shared parameters");
        Map<Long, Integer> ia = index(a), ib = index(b);
        List<Long> seqs = new ArrayList<Long>();
        if (sequences != null) for (long s : sequences) seqs.add(s);
        else for (float v : a.values[a.sequenceParameter]) seqs.add((long) v);
        int compared = 0, agreed = 0;
        int step = Math.max(1, seqs.size() / Math.max(1, limit));
        for (int k = 0; k < seqs.size(); k += step) {
            Integer ea = ia.get(seqs.get(k)), eb = ib.get(seqs.get(k));
            if (ea == null || eb == null) continue;
            compared++;
            if (!scatter.isEmpty()) {
                boolean ok = true;
                for (int[] p : scatter) ok &= close(a.values[p[0]][ea], b.values[p[1]][eb]);
                if (ok) agreed++;
            } else {
                int n = 0;
                for (int[] p : shared) if (close(a.values[p[0]][ea], b.values[p[1]][eb])) n++;
                if (n >= Math.ceil(shared.size() * 0.8)) agreed++;
            }
        }
        return new Agreement(compared, agreed, scatter.isEmpty() ? shared.size() + " shared channels" : "scatter channels");
    }

    static Map<Long, Integer> index(FcsFile f) {
        float[] s = f.values[f.sequenceParameter];
        Map<Long, Integer> m = new HashMap<Long, Integer>(s.length * 2);
        for (int i = 0; i < s.length; i++) m.put((long) s[i], i);
        return m;
    }

    /** Folders where the sort FCS named in an SPR might be. */
    static List<File> searchRoots(FcsFile target, SprFile spr) {
        Set<File> roots = new LinkedHashSet<File>();
        File sd = spr.file.getAbsoluteFile().getParentFile();
        File td = target.file.getAbsoluteFile().getParentFile();
        roots.add(sd);
        roots.add(td);
        if (sd != null && sd.getParentFile() != null && sd.getParentFile().getParentFile() != null) roots.add(sd.getParentFile());
        if (td != null && td.getParentFile() != null && td.getParentFile().getParentFile() != null) roots.add(td.getParentFile());
        roots.addAll(Settings.sprFolders());
        return new ArrayList<File>(roots);
    }

    static List<File> findByName(List<File> roots, String name, int depth) {
        List<File> out = new ArrayList<File>();
        Set<File> seen = new LinkedHashSet<File>();
        for (File root : roots) {
            if (root == null || !root.isDirectory()) continue;
            Deque<Object[]> q = new ArrayDeque<Object[]>();
            q.add(new Object[]{root, 0});
            while (!q.isEmpty() && seen.size() < SprLocator.MAX_DIRECTORIES) {
                Object[] it = q.poll();
                File dir = (File) it[0];
                int level = (Integer) it[1];
                if (!seen.add(dir.getAbsoluteFile())) continue;
                File[] list = dir.listFiles();
                if (list == null) continue;
                for (File f : list) {
                    if (f.isFile() && f.getName().equalsIgnoreCase(name) && !out.contains(f.getAbsoluteFile())) out.add(f.getAbsoluteFile());
                    else if (level < depth && f.isDirectory() && !f.getName().startsWith(".")) q.add(new Object[]{f, level + 1});
                }
            }
        }
        return out;
    }

    /** Full check: the target is the SPR's own sort file, or its values agree with that sort file. */
    static Result check(FcsFile target, SprFile spr) {
        return check(target, spr, null);
    }

    static Result check(FcsFile target, SprFile spr, File sortFcsHint) {
        // The target is itself the sort file: same name and every SPR event present.
        SprLocator.Candidate c = new SprLocator.Candidate(spr, target);
        if (c.exact() || (c.nameMatches && c.complete()))
            return new Result(Status.VERIFIED, c.nameMatches ? "The SPR names this file." : "This file has exactly the SPR's events.", target.file);
        if (!c.complete() && c.matched == 0)
            return new Result(Status.MISMATCH, "None of the SPR's events are in this file.", null);

        List<File> sortFiles = new ArrayList<File>();
        if (sortFcsHint != null) sortFiles.add(sortFcsHint);
        else sortFiles.addAll(findByName(searchRoots(target, spr), spr.fcsName, 2));
        sortFiles.remove(target.file.getAbsoluteFile());
        String lastProblem = null;
        for (File f : sortFiles) {
            if (f.getAbsoluteFile().equals(target.file.getAbsoluteFile())) continue;
            FcsFile sort;
            try {
                sort = FcsFile.read(f);
            } catch (Exception e) {
                lastProblem = f.getName() + " could not be read: " + e.getMessage();
                continue;
            }
            SprLocator.Candidate sc = new SprLocator.Candidate(spr, sort);
            if (!sc.complete()) {
                lastProblem = f.getName() + " does not contain all of the SPR's events.";
                continue;
            }
            Agreement ag = compare(sort, target, spr.sequences, 5000);
            if (ag.same())
                return new Result(Status.VERIFIED, "Checked against " + f.getName() + ": " + ag.agreed + "/" + ag.compared
                        + " sorted events have identical " + ag.basis + ".", f);
            return new Result(Status.MISMATCH, "The SPR's sort file " + f.getName() + " and " + target.file.getName()
                    + " disagree: only " + ag.agreed + " of " + ag.compared + " events with the same SEQUENCE have the same "
                    + ag.basis + ". This SPR is from a different tube or acquisition.", f);
        }
        return new Result(Status.UNVERIFIED, lastProblem != null ? lastProblem
                : "The index-sort FCS this SPR was written for (" + spr.fcsName + ") was not found, so it can't be confirmed that "
                + target.file.getName() + " is the same tube.", null);
    }
}
