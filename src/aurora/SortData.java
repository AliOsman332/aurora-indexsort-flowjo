package aurora;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** An FCS file joined to its SPR via the SEQUENCE parameter. */
public final class SortData {
    final FcsFile fcs;
    final SprFile spr;
    /** SPR plate position for each FCS event, or -1 if the event was not index-sorted. */
    final int[] positions;
    /** 1-based order of each FCS event in the SPR, or 0 if not index-sorted. */
    final int[] sortOrder;
    final long[] sequence;
    /** FCS event numbers (0-based) of indexed events, in SPR order. */
    final int[] indexed;
    /** SPR entries with no event in the FCS. */
    final int sprMissing;
    /** Result of the same-tube check (null when not run, e.g. in tests). */
    TubeCheck.Result check;
    /** Gated populations loaded for display as background. */
    final java.util.List<Population> populations = new java.util.ArrayList<Population>();

    private SortData(FcsFile fcs, SprFile spr, int[] positions, int[] sortOrder, long[] sequence, int[] indexed, int missing) {
        this.fcs = fcs;
        this.spr = spr;
        this.positions = positions;
        this.sortOrder = sortOrder;
        this.sequence = sequence;
        this.indexed = indexed;
        this.sprMissing = missing;
    }

    static SortData join(FcsFile fcs, SprFile spr) throws IOException {
        FcsFile.require(fcs.sequenceParameter >= 0, fcs.file.getName() + " has no SEQUENCE parameter. Use the original FCS written by SpectroFlo CS.");
        int n = fcs.eventCount;
        float[] seqCol = fcs.values[fcs.sequenceParameter];
        int[] pos = new int[n], order = new int[n];
        long[] seq = new long[n];
        int[] eventForSpr = new int[spr.size()];
        Arrays.fill(eventForSpr, -1);
        Set<Long> seen = new HashSet<Long>(n * 2);
        for (int i = 0; i < n; i++) {
            double id = seqCol[i];
            FcsFile.require(Double.isFinite(id) && id == Math.rint(id) && id >= 0 && id <= 16777216, "Unusable SEQUENCE value " + id + " at event " + (i + 1));
            seq[i] = (long) id;
            FcsFile.require(seen.add(seq[i]), "Duplicate SEQUENCE " + seq[i] + " in " + fcs.file.getName());
            Integer k = spr.indexOf.get(seq[i]);
            if (k == null) {
                pos[i] = -1;
            } else {
                pos[i] = spr.positions[k];
                order[i] = k + 1;
                eventForSpr[k] = i;
            }
        }
        int count = 0, missing = 0;
        for (int e : eventForSpr) if (e >= 0) count++; else missing++;
        FcsFile.require(count > 0, "None of the " + spr.size() + " events in " + spr.file.getName() + " are in " + fcs.file.getName() + ". This SPR belongs to a different sort.");
        int[] indexed = new int[count];
        int j = 0;
        for (int e : eventForSpr) if (e >= 0) indexed[j++] = e;
        return new SortData(fcs, spr, pos, order, seq, indexed, missing);
    }

    static SortData load(File fcsFile, File sprFile) throws IOException {
        return join(FcsFile.read(fcsFile), SprFile.read(sprFile));
    }

    int eventCount() {
        return fcs.eventCount;
    }

    boolean isIndexed(int event) {
        return positions[event] >= 0;
    }

    /** Zero-based well index (0=A1 ... 95=H12) for the chosen SPR numbering base, or -1. */
    int wellIndex(int event, int base) {
        int p = positions[event];
        if (p < 0) return -1;
        int i = p - base;
        return i >= 0 && i < 96 ? i : -1;
    }

    static String wellName(int index) {
        return index < 0 ? "INVALID" : "" + (char) ('A' + index / 12) + (index % 12 + 1);
    }

    String well(int event, int base) {
        return positions[event] < 0 ? "—" : wellName(wellIndex(event, base));
    }

    /** Command-line check: prints the event-to-well table for FCS files (auto-locating SPRs). */
    public static void main(String[] args) throws Exception {
        for (String a : args) {
            FcsFile fcs = FcsFile.read(new File(a));
            SprLocator.Result r = SprLocator.search(fcs, SprLocator.automaticScope(fcs.file, Settings.sprFolders()));
            if (r.chosen == null) {
                System.out.println(a + ": no SPR chosen automatically (" + r.candidates.size() + " candidates)");
                continue;
            }
            SortData d = join(fcs, r.chosen.spr);
            System.out.println(fcs.file.getName() + " + " + d.spr.file.getName() + ": " + d.indexed.length + " indexed events");
            System.out.println("sort_order,event,sequence,position,well");
            for (int e : d.indexed)
                System.out.println(d.sortOrder[e] + "," + (e + 1) + "," + d.sequence[e] + "," + d.positions[e] + "," + d.well(e, 0));
        }
    }
}
