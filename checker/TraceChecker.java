import java.nio.file.*;
import java.util.*;

public class TraceChecker {

    /*
     * Prints FAIL with where the problem is (an event number or EOF) and the
     * reason, then exits with status 1.
     */
    static void fail(String where, String why) {
        System.out.println("FAIL " + where + " " + why);
        System.exit(1);
    }

    /*
     * Fails if the value stored for `key` is outside lo..hi. The key must
     * already be present in cfg.
     */
    static void checkRange(Map<String, Integer> cfg, String key, int lo, int hi) {
        int v = cfg.get(key);
        if (v < lo || v > hi) fail("config", key + " out of range " + lo + "-" + hi + ": " + v);
    }

    /*
     * Parses a real job ID and returns it as an int. Fails at event `where`
     * if the text is not an integer or is outside 1..jobs.
     */
    static int parseJob(String text, int where, int jobs) {
        int j = 0;
        try {
            j = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            fail(String.valueOf(where), "job_id is not an integer: " + text);
        }
        if (j < 1 || j > jobs) {
            fail(String.valueOf(where), "job_id out of range 1-" + jobs + ": " + j);
        }
        return j;
    }

    /*
     * Parses a STOP ID such as STOP3 and returns its number. Fails at event
     * `where` if the text is not STOP followed by an integer in 1..C.
     */
    static int parseStop(String text, int where, int C) {
        if (!text.startsWith("STOP")) {
            fail(String.valueOf(where), "expected a STOP id, found " + text);
        }
        int k = 0;
        try {
            k = Integer.parseInt(text.substring(4));
        } catch (NumberFormatException e) {
            fail(String.valueOf(where), "STOP number is not an integer: " + text);
        }
        if (k < 1 || k > C) {
            fail(String.valueOf(where), "STOP id out of range STOP1-STOP" + C + ": " + text);
        }
        return k;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: TraceChecker <config> <events.csv>");
            System.exit(2);
        }
        String configPath = args[0];
        String eventsPath = args[1];

        Map<String, Integer> cfg = new HashMap<>();
        List<String> keys = List.of("seed", "jobs", "producers", "consumers", "capacity", "delay_ms");

        List<String> configLines = new ArrayList<>();
        try {
            configLines = Files.readAllLines(Path.of(configPath));
        } catch (java.io.IOException e) {
            fail("config", "cannot read config file: " + configPath);
        }

        for (String raw : configLines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            int eq = line.indexOf('=');
            if (eq == -1) fail("config", "line has no '=': " + line);

            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();

            if (!keys.contains(key)) fail("config", "unknown key: " + key);
            if (cfg.containsKey(key)) fail("config", "duplicate key: " + key);

            int num = 0;
            try {
                num = Integer.parseInt(val);
            } catch (NumberFormatException e) {
                fail("config", "not an integer: " + key + "=" + val);
            }
            cfg.put(key, num);
        }

        for (String k : keys) {
            if (!cfg.containsKey(k)) fail("config", "missing key: " + k);
        }

        checkRange(cfg, "seed", 0, 9999);
        checkRange(cfg, "jobs", 0, 10000);
        checkRange(cfg, "producers", 1, 8);
        checkRange(cfg, "consumers", 1, 8);
        checkRange(cfg, "capacity", 1, 64);
        checkRange(cfg, "delay_ms", 0, 10);

        int seed = cfg.get("seed");
        int jobs = cfg.get("jobs");
        int P = cfg.get("producers");
        int C = cfg.get("consumers");
        int cap = cfg.get("capacity");
        int delay = cfg.get("delay_ms");

        List<String> lines = new ArrayList<>();
        try {
            lines = Files.readAllLines(Path.of(eventsPath));
        } catch (java.io.IOException e) {
            fail("events", "cannot read events file: " + eventsPath);
        }

        if(lines.isEmpty()){
            fail("EOF" , "Empty File");
        }

        if (!lines.get(0).equals("seq,actor,event,job_id,occupancy,result")) {
            fail("header" , "unexpected header: " + lines.get(0));
        }

        // Replayed copy of the queue, rebuilt from the events alone.
        ArrayDeque<String> model = new ArrayDeque<>();

        // One slot per real job; job j uses position j, position 0 is unused.
        boolean[] enqueued = new boolean[jobs + 1];
        boolean[] dequeued = new boolean[jobs + 1];
        boolean[] done = new boolean[jobs + 1];

        // holding[c] is the job consumer c is processing right now; 0 means none.
        int[] holding = new int[C];
        long sum = 0;
        int enqCount = 0;
        int deqCount = 0;
        int doneCount = 0;

        // Shutdown tracking. STOPk uses position k of stopEnqueued; position 0 is unused.
        boolean[] stopEnqueued = new boolean[C + 1];
        boolean[] stopped = new boolean[C];
        boolean stopSeen = false;

        // Line 0 is the header, so line i is event number i.
        for (int i = 1; i < lines.size(); i++) {
            String[] f = lines.get(i).split(",", -1);

            if(f.length != 6){
                fail(String.valueOf(i), "expected 6 fields, found " + f.length);
            }

            int seq = 0;
            try{
                seq = Integer.parseInt(f[0]);
            } catch(NumberFormatException e){
                fail(String.valueOf(i), "seq is not an integer: " + f[0]);
            }

            if (seq != i) fail(String.valueOf(i), "expected seq " + i + ", found " + seq);

            int occupancy = 0;
            try{
                occupancy = Integer.parseInt(f[4]);
            } catch(NumberFormatException e){
                fail(String.valueOf(i), "occupancy is not an integer: " + f[4]);
            }

            if (occupancy < 0 || occupancy > cap) {
                fail(String.valueOf(i), "occupancy out of range 0-" + cap + ": " + occupancy);
            }

            String actor = f[1];
            String event = f[2];
            String jobId = f[3];
            String result = f[5];

            // Work out who the actor is: "P", "C" or "MAIN", plus its number.
            String kind = "";
            int num = -1;

            if (actor.equals("MAIN")) {
                kind = "MAIN";
            } else if (actor.startsWith("P") || actor.startsWith("C")) {
                kind = actor.substring(0, 1);
                try {
                    num = Integer.parseInt(actor.substring(1));
                } catch (NumberFormatException e) {
                    fail(String.valueOf(i), "actor number is not an integer: " + actor);
                }
                int limit = kind.equals("P") ? P : C;
                if (num < 0 || num >= limit) {
                    fail(String.valueOf(i), "actor out of range " + kind + "0-" + kind + (limit - 1) + ": " + actor);
                }
            } else {
                fail(String.valueOf(i), "invalid actor: " + actor);
            }

            if (kind.equals("C") && stopped[num]) {
                fail(String.valueOf(i), actor + " has already stopped but emitted " + event);
            }

            if (event.equals("ENQ")) {
                if (!kind.equals("P")) {
                    fail(String.valueOf(i), event + " must come from a producer, found " + actor);
                }
                if (!result.equals("-")) fail(String.valueOf(i), event + " result must be -, found " + result);
                if (stopSeen) {
                    fail(String.valueOf(i), "ENQ of job " + jobId + " after the first STOP_ENQ");
                }
                int j = parseJob(jobId, i, jobs);
                if (enqueued[j]) {
                    fail(String.valueOf(i), "duplicate ENQ for job " + j);
                }
                enqueued[j] = true;
                enqCount++;
                int owner = (j - 1) % P;
                if (owner != num) {
                    fail(String.valueOf(i), "job " + j + " belongs to P" + owner + ", found " + actor);
                }
                model.addLast(jobId);
                if (model.size() > cap) {
                    fail(String.valueOf(i), event + " of " + jobId + " into a full queue");
                }
            } else if (event.equals("STOP_ENQ")) {
                if (!kind.equals("MAIN")) {
                    fail(String.valueOf(i), event + " must come from MAIN, found " + actor);
                }
                if (!result.equals("-")) fail(String.valueOf(i), event + " result must be -, found " + result);
                int k = parseStop(jobId, i, C);
                if (stopEnqueued[k]) {
                    fail(String.valueOf(i), "duplicate STOP_ENQ for " + jobId);
                }
                stopEnqueued[k] = true;
                stopSeen = true;
                model.addLast(jobId);
                if (model.size() > cap) {
                    fail(String.valueOf(i), event + " of " + jobId + " into a full queue");
                }
            } else if (event.equals("DEQ")) {
                if (!kind.equals("C")) {
                    fail(String.valueOf(i), event + " must come from a consumer, found " + actor);
                }
                if (!result.equals("-")) fail(String.valueOf(i), event + " result must be -, found " + result);
                int j = parseJob(jobId, i, jobs);
                if (dequeued[j]) {
                    fail(String.valueOf(i), "duplicate DEQ for job " + j);
                }
                dequeued[j] = true;
                deqCount++;
                if (holding[num] != 0) {
                    fail(String.valueOf(i), actor + " took job " + j + " while still holding job " + holding[num]);
                }
                holding[num] = j;
                if (model.isEmpty()) {
                    fail(String.valueOf(i), event + " of " + jobId + " from an empty queue");
                }
                if (!model.peekFirst().equals(jobId)) {
                    fail(String.valueOf(i), "not FIFO: removed " + jobId + " but head is " + model.peekFirst());
                }
                model.removeFirst();
            } else if (event.equals("STOP_GET")) {
                if (!kind.equals("C")) {
                    fail(String.valueOf(i), event + " must come from a consumer, found " + actor);
                }
                if (!result.equals("-")) fail(String.valueOf(i), event + " result must be -, found " + result);
                parseStop(jobId, i, C);
                if (holding[num] != 0) {
                    fail(String.valueOf(i), actor + " took " + jobId + " while still holding job " + holding[num]);
                }
                stopped[num] = true;
                if (model.isEmpty()) {
                    fail(String.valueOf(i), event + " of " + jobId + " from an empty queue");
                }
                if (!model.peekFirst().equals(jobId)) {
                    fail(String.valueOf(i), "not FIFO: removed " + jobId + " but head is " + model.peekFirst());
                }
                model.removeFirst();
            } else if (event.equals("DONE")) {
                if (!kind.equals("C")) {
                    fail(String.valueOf(i), event + " must come from a consumer, found " + actor);
                }
                int j = parseJob(jobId, i, jobs);
                if (done[j]) {
                    fail(String.valueOf(i), "duplicate DONE for job " + j);
                }
                done[j] = true;

                if (holding[num] != j) {
                    fail(String.valueOf(i), actor + " reported job " + j + " but is holding job " + holding[num]);
                }

                int payload = (37 * j + 11 * seed) % 1000;
                int units = 1 + (j + seed) % 5;
                long expected = (long) payload * units + j;

                long actual = 0;
                try {
                    actual = Long.parseLong(result);
                } catch (NumberFormatException e) {
                    fail(String.valueOf(i), "result is not an integer: " + result);
                }
                if (actual != expected) {
                    fail(String.valueOf(i), "expected result " + expected + " for job " + j + ", found " + actual);
                }

                holding[num] = 0;
                doneCount++;
                sum += expected;
            } else {
                fail(String.valueOf(i), "unknown event: " + event);
            }

            if (occupancy != model.size()) {
                fail(String.valueOf(i), "expected occupancy " + model.size() + ", found " + occupancy);
            }
        }

        if (!model.isEmpty()) {
            fail("EOF", model.size() + " records left in queue");
        }

        for (int j = 1; j <= jobs; j++) {
            if (!enqueued[j]) fail("EOF", "job " + j + " was never enqueued");
            if (!dequeued[j]) fail("EOF", "job " + j + " was never dequeued");
            if (!done[j]) fail("EOF", "job " + j + " was never completed");
        }

        for (int c = 0; c < C; c++) {
            if (holding[c] != 0) fail("EOF", "C" + c + " ended while still holding job " + holding[c]);
            if (!stopped[c]) fail("EOF", "C" + c + " never removed a STOP");
        }

        for (int s = 1; s <= C; s++) {
            if (!stopEnqueued[s]) fail("EOF", "STOP" + s + " was never enqueued");
        }

        System.out.println("PASS jobs=" + jobs + " enq=" + enqCount + " deq=" + deqCount
                + " done=" + doneCount + " result_sum=" + sum + " events=" + (lines.size() - 1));
    }
}
