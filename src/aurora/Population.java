package aurora;

import java.io.File;
import java.io.IOException;
import java.util.Map;

/**
 * A gated population of the open FCS, loaded from an FCS that FlowJo exported for that population
 * (FlowJo: select the population → Export / Concatenate → FCS, with SEQUENCE included). Its events
 * are matched to the open file by SEQUENCE, and their measured values are compared so a population
 * from another tube is refused.
 */
final class Population {
    final String name;
    final File source;
    /** Membership for every event of the open FCS. */
    final boolean[] member;
    final int count;
    /** X and Y parameter names of the gate that defines the population, if known. */
    String[] gateAxes;
    /** FlowJo's own event count for a population read from a workspace (-1 if not from a workspace). */
    int flowJoCount = -1;

    Population(String name, File source, boolean[] member, int count) {
        this.name = name;
        this.source = source;
        this.member = member;
        this.count = count;
    }

    /** A population handed over by FlowJo, waiting for its parent file to open. */
    static final class Pending {
        final File parent, file;
        final String name;
        final String[] gateAxes;
        final long created = System.currentTimeMillis();

        Pending(File parent, File file, String name, String[] gateAxes) {
            this.parent = parent;
            this.file = file;
            this.name = name;
            this.gateAxes = gateAxes;
        }

        boolean fresh() {
            return System.currentTimeMillis() - created < 10 * 60 * 1000L;
        }
    }

    static String defaultName(File f) {
        return f.getName().replaceFirst("(?i)\\.fcs$", "");
    }

    static Population fromFile(FcsFile parent, File file, String name) throws IOException {
        FcsFile pop = FcsFile.read(file);
        FcsFile.require(pop.sequenceParameter >= 0, file.getName() + " has no SEQUENCE parameter. In FlowJo's export dialog, include the SEQUENCE parameter.");
        FcsFile.require(pop.eventCount > 0, file.getName() + " has no events.");
        Map<Long, Integer> index = TubeCheck.index(parent);
        boolean[] member = new boolean[parent.eventCount];
        int matched = 0;
        for (float v : pop.values[pop.sequenceParameter]) {
            Integer i = index.get((long) v);
            if (i != null && !member[i]) {
                member[i] = true;
                matched++;
            }
        }
        FcsFile.require(matched >= pop.eventCount * 0.99, file.getName() + " was not exported from " + parent.file.getName()
                + ": only " + matched + " of its " + pop.eventCount + " events have a SEQUENCE found in it.");
        TubeCheck.Agreement ag = TubeCheck.compare(pop, parent, null, 5000);
        FcsFile.require(ag.same(), file.getName() + " was not exported from " + parent.file.getName() + ": only " + ag.agreed + " of "
                + ag.compared + " events with the same SEQUENCE have the same " + ag.basis + ". It is probably from another tube.");
        return new Population(name == null || name.trim().isEmpty() ? defaultName(file) : name.trim(), file, member, matched);
    }
}
